# DayClose: run the browser call

> Local development guide: the browser frontend is published, but the related backend changes are still work in progress and not all published yet.

From this folder in PowerShell with Java 21:

```powershell
.\gradlew.bat :services:voice-agent-service:bootRun
```

For local AI on this PC, run `$env:DAYCLOSE_MODE = 'ollama'` before the Gradle command. The app will use the installed `qwen3.5:2b` model to recognize indirect stock questions (e.g. “Are your wireless earbuds on the shelf?”). It queries only the local Ollama process. Stock counts and holds always come from the backend, not the model. If Ollama is unavailable, direct product requests still work.

Open [http://localhost:8086](http://localhost:8086) in Chrome or Edge. Use **Speak** and allow the microphone, or type in **Message**. Toggle **Read replies aloud** as needed. The app uses your browser's speech recognition and synthesis, which depend on browser support and microphone permission.

In local demo mode (the default), try “Do you have iPhone 15 Pro?”, “Reserve two”, then “Yes”. A hold changes the available stock, survives backend restart, and expires after 30 minutes. It is not a confirmed order. The demo uses seeded inventory and saves active holds in a local JSON file; there is no database, Docker, or API key requirement for this mode. Run only one service instance per holds file. You can override the file location with `--dayclose.demo.holds-file=...`.

## Browser/API smoke test

```powershell
.\gradlew.bat :services:voice-agent-service:bootJar
node voice-call-demo/e2e.mjs
```

Requires Node 22+ and Chrome or Edge. The addressed app is a disposable local instance with a temporary data file. The test drives the typed input and checks recognition/playback wiring with synthetic browser speech events, not a physical microphone. To test the real local model as well, set `$env:DAYCLOSE_E2E_OLLAMA = "1"` before the Node command.

## How it fits together

1. `voice-call-demo/script.js` sends each spoken or typed transcript to `POST /v1/voice/chat` and retains the returned session ID.
2. `VoiceChatController` keeps per-call state. In demo mode, `LocalCallService` reads stock and creates confirmed-by-the-customer holds. The browser displays and optionally speaks the API reply.
3. **End call** clears call context, not confirmed holds.

## Live integrations

The existing OpenAI adapter is separate from demo mode. Live mode needs a fresh `OPENAI_API_KEY`, `DAYCLOSE_MODE=openai`, and a running inventory service with its corresponding catalog data. The browser sends live-mode transcripts to the configured AI provider through the backend. Keep API keys in environment variables and rotate any credentials that may have been exposed. Never add keys to source control.

This guide covers the browser call, not a real phone call. Phone-provider integration, production deployment, and the owner approval/SMS workflow are not verified by this test.
