# SAFLOUH AI 2.0 — Unified Architecture

## Product decision

SAFLOUH is delivered through two clients:
- Android app: native Kotlin shell, WebView UI, native microphone foreground service and Android text-to-speech.
- Web app: responsive browser client using the same backend APIs.

Both clients use the same server-side AI orchestration and conversation contract. Neither client may contain provider API keys.

## Target architecture

1. Clients — Android and web share the web UI where appropriate; Android-only capabilities remain behind a narrow native bridge.
2. API layer — validated HTTP endpoints for chat, transcription, health and later authenticated conversation history.
3. AI orchestration — provider adapters for Groq/OpenAI-compatible chat and optional Claude review, with explicit timeouts, fallback policy and safe error mapping.
4. Conversation store — durable, account-scoped history shared across clients. This requires authentication and a persistent database; browser localStorage and an in-memory server Map are not a cross-device memory system.
5. Voice layer — browser recording/Whisper transcription and Android wake-word/recognition both submit normalized text to the same chat API.
6. Operations — health checks, automated tests, build verification, logs without secrets and environment-based credentials.

## Current baseline confirmed in repository

- api/chat.js contains the current Groq/OpenAI-compatible primary selection and optional Claude reviewer.
- server.js serves the web UI and /api/chat, /api/transcribe.
- index.html stores up to 40 messages in browser localStorage and sends up to 20 to chat.
- Android WakeWordService sends one command at a time to /api/chat; it does not currently send the web conversation history.
- Android package version is maintained in Gradle independently from the npm package version.

## Important constraints and gaps

- There is no verified user authentication or persistent database in the current baseline. Do not claim cross-device synchronized memory until both exist.
- The Android background service currently uses Android SpeechRecognizer and TTS; browser recording uses MediaRecorder and Groq Whisper. These are complementary capture/output paths, not yet one shared audio engine.
- A health response may report whether a capability is configured, but must never disclose credentials.
- Claude review is optional and must degrade gracefully when unavailable.
- Provider calls need explicit request timeouts and bounded input/output sizes before public launch.
- Wake-word reliability and foreground microphone behavior must be tested on physical Android devices; emulator/build success is insufficient.

## Safe implementation sequence

1. Add a non-sensitive /api/health endpoint and automated tests.
2. Add a shared conversation request contract and stable conversation identifiers.
3. Add authentication before accepting durable user-specific history.
4. Add persistent storage and migration/versioning for conversations.
5. Refactor provider adapters and add bounded timeout/fallback behavior.
6. Make Android and web use the same authenticated conversation API.
7. Add automated server tests and Android build checks; then run device acceptance tests.
8. Merge only after CI and manual acceptance criteria pass.

## Acceptance criteria

- Android and web use the same backend API contract.
- Conversations are isolated by authenticated user and can be resumed across devices.
- No provider secret is present in client assets, APK resources or repository history.
- Health endpoint exposes only service/capability status.
- Tests cover invalid requests, provider failure, optional Claude failure and conversation isolation.
- Android wake-word service is explicitly enabled by the user and can be stopped visibly.
