# WakeLaunch

Say a wake word, open an app. Each wake word is bound to one installed app and a foreground service listens for them in the background.

- Detection: [openWakeWord](https://github.com/dscripka/openWakeWord) pipeline (mel spectrogram, embedding, classifier) on ONNX Runtime, fully on device
- UI: Jetpack Compose, Material 3, dynamic color (Material You), themed icon
- Custom wake words: train an openWakeWord model, then either import the `.onnx` from the app or commit it to `custom_models/` to bundle it
- Per wake word launch settings: target app, intent action, data URI and optional activity class
- Built-in actions: Gemini assistant, Gemini app and the system default assistant. Each tries a list of intents and uses the first one an installed app can handle, so it keeps working when an app changes. Gemini Live has no public intent; if you find its activity (`adb shell dumpsys package com.google.android.apps.bard`), set it in the Activity class field.

## Start at boot

Android does not let an app start microphone capture from the background at boot. WakeLaunch gets around this with [Shizuku](https://shizuku.rikka.app/) or [Shizuku Next](https://github.com/rushiranpise/Shizuku-Next), which starts the service from the shell user.

1. In Shizuku, turn on start on boot and check that it survives a reboot.
2. In WakeLaunch, grant the microphone permission, turn on **Start at boot with Shizuku** and allow the request.

After a reboot a "Waiting for Shizuku" notification shows until Shizuku is up, then listening starts. If your ROM restricts autostart or battery use, exempt WakeLaunch and Shizuku.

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

## AGemini

`agemini/` is a second app in this repo: a Material 3 Gemini client with streaming chat and Gemini Live voice (API key or Google account sign-in). WakeLaunch has built-in actions **AGemini Live** and **AGemini chat** for it. See [agemini/README.md](agemini/README.md).

CI builds both apps and uploads two artifacts: `WakeLaunch-debug` and `AGemini-debug`.
