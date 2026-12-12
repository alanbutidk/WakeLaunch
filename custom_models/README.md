# Custom wake words

Any `.onnx` classifier dropped in this folder is bundled into the APK at build time and shows up in the app as a built-in wake word.

Models must be openWakeWord classifiers (input `[1, N, 96]`). Train one with the openWakeWord Colab notebook, for example `hey_google.onnx`, and commit it here.
