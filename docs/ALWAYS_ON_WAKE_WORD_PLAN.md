# SAFLOUH AI — Always-on Wake Word Technical Plan

**Status:** Approved direction / implementation plan only. No wake-word engine has been integrated or validated yet.  
**Product decision:** SAFLOUH should listen for the spoken wake phrase **"يا سفلوح"** while its user-enabled listening service is active.

## 1. Repository baseline inspected

Repository: `dalihoussem6-ship-it/Saflouh-ai`  
Android module: `android/app`  
Package namespace: `com.saflouh.ai`  
Current Android application ID: `com.saflouh.ai.v16`  
Current Android target SDK: 35; compile SDK: 35; min SDK: 23.

Existing relevant files:

- `android/app/src/main/AndroidManifest.xml` already declares `RECORD_AUDIO`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MICROPHONE`, `POST_NOTIFICATIONS`, and a non-exported microphone foreground service.
- `android/app/src/main/java/com/saflouh/ai/WakeWordService.kt` currently loops Android `SpeechRecognizer` sessions and searches the returned transcript for the assistant name.
- `android/app/src/main/java/com/saflouh/ai/MainActivity.kt` already exposes `SaflouhVoice.startWake(name)` / `stopWake()`, starts the service, receives command/status broadcasts, and forwards commands to the WebView.
- The WebView currently loads the hosted SAFLOUH web app. The existing one-shot microphone and speech features must remain available.

### Baseline finding

The current `WakeWordService` is a useful integration prototype, but it is **not yet a robust offline wake-word detector**. It continuously starts general-purpose speech recognition and checks the recognized transcript for "سفلوح". This can depend on the device's speech-recognition provider/network, may stop or behave inconsistently across devices, can consume more power, and can expose more speech to the recognition provider than a local keyword detector. Do not market the current loop as reliable always-on wake-word detection.

## 2. Target user experience

1. User explicitly enables "الاستماع لعبارة يا سفلوح" from the app while the activity is visible.
2. Android explains microphone use and requests runtime permissions.
3. A persistent, low-importance notification says that SAFLOUH is listening and provides a clear stop action.
4. A lightweight **on-device** keyword spotter monitors microphone frames for "يا سفلوح".
5. Before the wake phrase, audio frames stay on device and are not uploaded or transcribed by a cloud service.
6. On detection, pause keyword spotting, play a short acknowledgement cue (optional), and capture the following command.
7. Convert the command to text using the existing Android speech-recognition path where available, with the existing `POST /api/transcribe` Groq Whisper route as a deliberate fallback after recording.
8. Deliver the command to the existing native command router / WebView conversation flow. Resume keyword spotting after command capture and any spoken response finish.
9. User can pause or stop listening at any time; service state is reflected in the UI and notification.

## 3. Proposed architecture

### A. Local wake-word engine

Create a small abstraction such as `WakeWordEngine` with operations to initialize, accept PCM audio frames, report a detection, and release resources. Keep the engine independent from the Android service so it can be tested and replaced.

**First candidate to evaluate:** sherpa-onnx keyword-spotting / streaming runtime, provided a compatible model can reliably detect the Arabic phrase "يا سفلوح" and its licensing / Android packaging are acceptable.

Do not assume an English or unrelated keyword model can detect this Arabic phrase. Before committing to a runtime or model:
- verify that a real Arabic wake-word model exists or train/prepare a suitable model;
- test Tunisian Arabic pronunciation variants and realistic room noise;
- check model/runtime licenses, redistribution rights, APK size, CPU use, and ABI support;
- benchmark on low- and mid-range Android devices.

If no acceptable local Arabic model is available, compare a custom-trained local model with a commercial wake-word SDK (for example, a custom keyword model from a vendor). Document pricing, offline behavior, data handling, and licensing before selecting it. Do not silently substitute cloud speech recognition and call it offline wake-word detection.

### B. Microphone capture

Use one microphone owner at a time. The service should capture mono PCM at the sample rate required by the selected model, with bounded buffers and no unbounded queue growth. Handle microphone errors, audio route changes, headset/Bluetooth transitions, and microphone contention.

Do not run the wake-word audio loop at the same time as WebView `MediaRecorder` or a separate `SpeechRecognizer` session. Explicitly transition between:
- `IDLE`
- `LISTENING_FOR_WAKE_WORD`
- `CAPTURING_COMMAND`
- `PROCESSING_COMMAND`
- `SPEAKING`
- `PAUSED`
- `ERROR`

### C. Android foreground service and lifecycle

Keep `WakeWordService` as the lifecycle owner, but replace its continuous general-purpose `SpeechRecognizer` loop with the local engine and microphone capture.

- Start the microphone foreground service only from a user-visible activity after the user enables the feature and grants `RECORD_AUDIO`.
- Keep `android:foregroundServiceType="microphone"` and the matching permissions; verify requirements against the app's target SDK and each supported Android release.
- Show a persistent notification with clear listening status and a Stop action. Add a Pause/Resume action if it can be implemented without confusing service state.
- Handle notification permission denial gracefully; do not pretend listening is active if startup failed.
- Stop and release the microphone/engine in `onDestroy`, on explicit stop, permission revocation, and unrecoverable errors.
- Persist only the user's on/off preference, not audio. Do not silently restart microphone capture after force-stop, permission revocation, or reboot. Re-enabling should require an explicit user action.
- Android 14+ restricts starting microphone foreground services from the background. Do not promise automatic start from a cold background state or after reboot. Explain that the user may need to open SAFLOUH and enable listening again.
- Battery-optimization guidance may be offered as optional device-specific help, never as a way to bypass Android permission or foreground-service rules.

### D. Command capture and assistant handoff

After wake-word detection:
1. Pause/release the wake-word capture session cleanly.
2. Start a bounded command-capture window and indicate visibly/audibly that SAFLOUH is listening for the command.
3. Prefer the existing native Arabic/Tunisian speech-recognition path when supported.
4. If using `/api/transcribe`, record only the post-wake command, show recording/processing status, enforce size/time limits, and upload only after the user has invoked the wake phrase.
5. Route recognized text through the existing `receiveNativeVoiceCommand` / `sendText()` path without creating a second chat pipeline.
6. Resume local wake-word detection after processing/TTS ends, subject to service state and microphone availability.

The wake phrase itself should be configurable in the future, but the first implementation should ship with "يا سفلوح" and a small, tested set of pronunciation/normalization variants.

## 4. Privacy, safety, and user controls

- Clear opt-in; listening is never enabled by default on first install.
- Persistent notification while microphone monitoring is active.
- A visible in-app status and an immediate Stop control.
- Local-only processing before wake detection; no pre-wake audio upload or retention.
- No raw audio logging. Diagnostics should contain state/error codes only.
- Explain microphone use in Arabic in the onboarding/settings UI.
- Respect Android microphone privacy toggle, permission revocation, app force-stop, and system restrictions.
- Never launch calls, send messages, or perform sensitive actions solely from an ambiguous wake transcript. Ask for confirmation before consequential actions.

## 5. Implementation phases

### Phase 0 — Baseline and compatibility audit
- Preserve current app behavior and package/application ID.
- Inspect the actual Android service, manifest, permission callback, WebView bridge, and current CI workflow.
- Add unit-testable state transitions and document supported Android versions/devices.

### Phase 1 — Wake-word engine spike
- Build a small Android proof of concept for the selected local engine.
- Validate a real Arabic "يا سفلوح" model or train/obtain a properly licensed model.
- Measure false accepts, missed detections, CPU, memory, battery drain, and APK/AAB size.
- Do not merge a model/runtime until it passes the agreed test set.

### Phase 2 — Native service integration
- Replace the current SpeechRecognizer polling loop with the local engine.
- Add robust audio-thread lifecycle, state machine, notification actions, and error recovery.
- Ensure only one microphone capture pipeline is active at a time.

### Phase 3 — Command capture and handoff
- On wake detection, capture the following command and use the existing native speech route.
- Add the existing Whisper endpoint only as a post-wake fallback.
- Preserve current chat, app-launch allowlist, and Android TTS behavior.

### Phase 4 — UI, onboarding, and settings
- Add Arabic opt-in explanation, listening status, Pause/Stop controls, and failure messages.
- Show when the OS has stopped or denied the service; never display a false "listening" state.

### Phase 5 — Device validation and release
- Test on the actual target phone and at least one additional Android 13/14/15+ device where available.
- Verify screen off, app backgrounding, notification stop, permission revocation, battery saver, incoming calls, Bluetooth/headset, and microphone privacy toggle.
- Run GitHub Actions build and inspect the generated APK before issuing a test build.
- Release only after the acceptance criteria below pass.

## 6. Acceptance criteria

- Wake phrase "يا سفلوح" is detected locally with the screen on and off while the user-enabled foreground service remains active.
- No audio is uploaded before wake detection.
- False activations and missed detections are measured on a documented Arabic/Tunisian test set, not judged from one successful demo.
- After detection, SAFLOUH reliably captures the following command and forwards it once (no duplicate chat submission).
- The microphone is not simultaneously owned by wake spotting, WebView recording, and SpeechRecognizer.
- Notification Stop releases the microphone promptly; restarting requires a clear user action.
- Permission denial, unsupported model/device, microphone contention, and service termination produce truthful UI status.
- Existing typing, one-shot microphone, chat replies, TTS, and app-opening behavior continue to work.
- CI build passes; real-device tests are recorded separately. A successful APK build alone does not prove microphone reliability.

## 7. Explicit non-goals for the first release

- Always-on capture after force-stop or guaranteed auto-start after reboot.
- Hidden/background recording without a persistent notification.
- Cloud transcription of ambient audio before the wake phrase.
- Full Siri-level system privileges. Android only permits actions exposed through public APIs, permissions, intents, and user confirmation.
- Executing sensitive operations without confirmation.

## 8. Immediate next engineering task

Implement **Phase 1 only** as an isolated spike: select and validate a local Arabic wake-word model/runtime for "يا سفلوح" on Android. Once the model, license, resource cost, and measured accuracy are known, proceed to replace the current SpeechRecognizer-based wake loop. Keep the production service unchanged until that spike passes.
