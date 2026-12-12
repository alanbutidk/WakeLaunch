# WakeLaunch

Say a wake word, open an app. Each wake word is bound to one installed app and a foreground service listens for them in the background.

- Detection: [openWakeWord](https://github.com/dscripka/openWakeWord) pipeline (mel spectrogram, embedding, classifier) on ONNX Runtime, fully on device
- UI: Jetpack Compose, Material 3, dynamic color (Material You), themed icon
- Custom wake words: train an openWakeWord model, then either import the `.onnx` from the app or commit it to `custom_models/` to bundle it
- Per wake word launch settings: target app, intent action and data URI

## Build

CI builds a debug APK on every push to `main` (Actions tab, artifact `WakeLaunch-debug`).

Locally:

```
bash scripts/fetch_models.sh
gradle assembleDebug
```

The pretrained openWakeWord models are fetched at build time and are not committed. They are licensed CC BY-NC-SA 4.0, so non-commercial use only.

## Permissions

- Microphone: hear the wake word
- Notifications: foreground service status
- Display over other apps: lets the service start an activity while another app is in front
