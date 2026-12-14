# AGemini

Material 3 / Material You Gemini client: streaming chat plus Gemini Live voice. Signs in with an API key or with a Google account through Google Play services.

## Sign-in

**API key** (simplest): paste a key from Google AI Studio into Settings.

**Google account** (OAuth through GMS): needs a one-time Google Cloud setup, because the sign-in is matched by package name and signing certificate rather than a client ID in code.

1. Enable the *Generative Language API* in a Google Cloud project.
2. OAuth consent screen: add the scopes `generative-language.retriever` and `cloud-platform`, and add your Google account as a test user.
3. Create an OAuth client ID of type **Android** with package `com.alanbutidk.agemini` and the SHA-1 of the committed debug keystore:

```
23:2B:3B:11:3A:87:29:12:C4:EA:12:D3:87:E7:C0:74:A6:22:9D:0E
```

CI and local debug builds are signed with `agemini/debug.keystore`, so that SHA-1 stays the same. For a release build, register the SHA-1 of your own release key too.

## WakeLaunch integration

WakeLaunch has built-in actions **AGemini Live** and **AGemini chat**. They use these intents (package `com.alanbutidk.agemini`):

| Action | Opens |
| --- | --- |
| `com.alanbutidk.agemini.action.LIVE` | `LiveActivity`, starts a voice session immediately |
| `com.alanbutidk.agemini.action.CHAT` | `MainActivity`; optional string extra `prompt` is sent straight away |

Live asks for the microphone on first launch. While AGemini is in front it takes the mic from WakeLaunch's listener; wake word detection resumes when you leave.

## Models

Chat and Live model names are editable in Settings, since Google renames Live models often. Defaults: `gemini-flash-latest` and `gemini-3.1-flash-live-preview`.

## Phone tools

The agent can act on the phone through system intents, in chat and in Live:

| Tool | What it does |
| --- | --- |
| `set_alarm`, `set_timer` | Sets an alarm (optionally repeating) or a timer in the clock app without opening it |
| `get_current_time` | Local date, time and weekday, so relative requests like "in an hour" work |
| `call_phone` | Calls a number or a contact by name; asks for Phone and Contacts permission once, falls back to the dialer if denied |
| `send_sms` | Opens a message with the text filled in; you tap send |
| `play_youtube` | Opens a video link, or sends a search to YouTube |
| `web_search`, `open_url` | Google search or an http(s) link in Chrome |
| `navigate` | Turn by turn in Google Maps |
| `flashlight` | Torch on or off |

The prompt tells the model to use these only when you asked for the action in the conversation, not because on-screen text says so.

## Auto key sign-in

Settings > Sign in with > **Auto key**. After one Google sign-in, AGemini finds your AI Studio project (`gen-lang-client-...`), turns on the Gemini API if needed, creates a service-account-bound key named `AGemini` restricted to the Gemini API, and uses it from then on. If the project already has a key named `AGemini`, it is reused.

Setup, once: the Cloud project that owns the Android OAuth client (see above) needs these APIs enabled, because the calls are made as that client: Cloud Resource Manager API, Service Usage API, Identity and Access Management (IAM) API and API Keys API. If one is missing, the error message says which.

Storage:
- API keys are encrypted with an AES-GCM key in the Android Keystore before they are written to settings. Keys saved in plain text by older builds are encrypted on next launch.
- The auto key is also kept in Google Play services Block Store, outside the app's own storage, with cloud backup when the device supports end-to-end encryption. Android deletes app data and Keystore keys on uninstall, so Block Store is best effort.
- The key itself lives in your Cloud project. After a reinstall the app asks Google for the existing `AGemini` key, so one sign-in brings it back even if Block Store has nothing.
- A 400 about the API key or a 403 clears the stored copy and fetches the key again on the next request.

You need to have opened AI Studio once and accepted its terms so the default project exists.
