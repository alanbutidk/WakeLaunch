package com.alanbutidk.agemini.auth

import android.content.Context
import com.google.android.gms.auth.blockstore.Blockstore
import com.google.android.gms.auth.blockstore.DeleteBytesRequest
import com.google.android.gms.auth.blockstore.RetrieveBytesRequest
import com.google.android.gms.auth.blockstore.StoreBytesData
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await

/** Copy of the Gemini key in Google Play services Block Store, kept outside the app's own storage. */
object KeyVault {
    private const val KEY = "com.alanbutidk.agemini.gemini_key"

    suspend fun load(context: Context): String? = try {
        val response = Blockstore.getClient(context)
            .retrieveBytes(RetrieveBytesRequest.Builder().setKeys(listOf(KEY)).build())
            .await()
        response.blockstoreDataMap[KEY]?.bytes
            ?.let { String(it, Charsets.UTF_8) }
            ?.takeIf { it.isNotBlank() }
    } catch (c: CancellationException) {
        throw c
    } catch (t: Throwable) {
        null
    }

    suspend fun save(context: Context, key: String) {
        try {
            val client = Blockstore.getClient(context)
            val e2ee = try {
                client.isEndToEndEncryptionAvailable().await()
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                false
            }
            val request = StoreBytesData.Builder()
                .setBytes(key.toByteArray(Charsets.UTF_8))
                .setKeys(listOf(KEY))
                .setShouldBackupToCloud(e2ee)
                .build()
            client.storeBytes(request).await()
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
        }
    }

    suspend fun clear(context: Context) {
        try {
            Blockstore.getClient(context)
                .deleteBytes(DeleteBytesRequest.Builder().setKeys(listOf(KEY)).build())
                .await()
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
        }
    }
}
