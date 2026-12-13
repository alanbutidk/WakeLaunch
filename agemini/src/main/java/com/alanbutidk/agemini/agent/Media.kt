package com.alanbutidk.agemini.agent

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import android.webkit.MimeTypeMap
import androidx.exifinterface.media.ExifInterface
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import kotlin.math.max

/** Loading, shrinking and encoding user media (photos, video, audio, PDFs) for Gemini. */
object Media {
    /**
     * Inline data is capped by the request size (20 MB, and base64 adds a third), so one chat
     * can carry about this much raw media in total, across all its turns.
     */
    const val MAX_TOTAL_BYTES = 14 * 1024 * 1024
    const val MAX_ITEM_BYTES = MAX_TOTAL_BYTES

    /** Photos are shrunk before this check, so allow reading big camera images. */
    private const val MAX_IMAGE_READ = 40 * 1024 * 1024

    class Attachment(val name: String, val mime: String, val data: ByteArray, val thumb: Bitmap?)

    fun supported(mime: String) =
        mime.startsWith("image/") || mime.startsWith("video/") || mime.startsWith("audio/") ||
            mime.startsWith("text/") || mime == "application/pdf"

    fun load(ctx: Context, uri: Uri): Attachment {
        val cr = ctx.contentResolver
        val name = displayName(cr, uri)
        var mime = (cr.getType(uri) ?: guessMime(name)).lowercase().substringBefore(';')
        if (!supported(mime)) throw IOException("$name: unsupported file type ($mime)")
        val isImage = mime.startsWith("image/")
        val cap = if (isImage) MAX_IMAGE_READ else MAX_ITEM_BYTES
        var data = cr.openInputStream(uri)?.use { readLimited(it, cap, name) }
            ?: throw IOException("Can't open $name")
        if (isImage && mime != "image/gif" && data.size > 1_500_000) {
            scaledJpeg(data, 2048, 85)?.let {
                data = it
                mime = "image/jpeg"
            }
        }
        if (data.size > MAX_ITEM_BYTES) {
            throw IOException("$name is too large to send (limit ${MAX_ITEM_BYTES / (1024 * 1024)} MB)")
        }
        return Attachment(name, mime, data, if (isImage) thumbnail(data) else null)
    }

    /** A photo from [uri] as a small JPEG, for streaming into a Live session. */
    fun liveJpeg(ctx: Context, uri: Uri): ByteArray? {
        val bytes = ctx.contentResolver.openInputStream(uri)?.use { readLimited(it, MAX_IMAGE_READ, "image") }
            ?: return null
        return scaledJpeg(bytes, 1024, 80)
    }

    fun inlinePart(a: Attachment): JSONObject = inlinePart(a.mime, a.data)

    fun inlinePart(mime: String, data: ByteArray): JSONObject =
        JSONObject().put(
            "inlineData",
            JSONObject().put("mimeType", mime).put("data", Base64.encodeToString(data, Base64.NO_WRAP)),
        )

    /** Decodes [bytes], applies EXIF rotation, scales the longest side to [maxSide], returns JPEG. */
    fun scaledJpeg(bytes: ByteArray, maxSide: Int, quality: Int): ByteArray? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        val oriented = runCatching {
            val exif = ExifInterface(ByteArrayInputStream(bytes))
            val m = Matrix()
            when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
                ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
                ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> {
                    m.postRotate(90f)
                    m.postScale(-1f, 1f)
                }
                ExifInterface.ORIENTATION_TRANSVERSE -> {
                    m.postRotate(270f)
                    m.postScale(-1f, 1f)
                }
                else -> return@runCatching decoded
            }
            Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, m, true)
        }.getOrDefault(decoded)
        return jpeg(oriented, maxSide, quality)
    }

    fun jpeg(bmp: Bitmap, maxSide: Int, quality: Int): ByteArray {
        val longest = max(bmp.width, bmp.height)
        val scaled = if (longest > maxSide) {
            val r = maxSide.toFloat() / longest
            Bitmap.createScaledBitmap(bmp, (bmp.width * r).toInt().coerceAtLeast(1), (bmp.height * r).toInt().coerceAtLeast(1), true)
        } else {
            bmp
        }
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
        return out.toByteArray()
    }

    private fun thumbnail(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 320) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    private fun readLimited(input: InputStream, cap: Int, name: String): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > cap) throw IOException("$name is too large to send (limit ${cap / (1024 * 1024)} MB)")
        }
        return out.toByteArray()
    }

    private fun displayName(cr: ContentResolver, uri: Uri): String {
        runCatching {
            cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.let { return it }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "file"
    }

    private fun guessMime(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    }
}
