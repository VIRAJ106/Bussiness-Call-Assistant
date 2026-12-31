# DayClose browser calls

The browser accepts typed messages, microphone transcripts and spoken replies. Speech recognition and synthesis use browser APIs. A supported browser, microphone permission and a secure context such as localhost are required for speech. Typed input works without a microphone.

## Live inventory and owner review

Follow the [full stack instructions](../README.md) and open http://127.0.0.1:18080/ through the gateway. Sign in with the test shop account. Supply a customer phone before the first message if you want an order notification. Try “What are your opening hours?”, “Do you have Green Tea?”, “Reserve two”, then “Yes”. The owner can expand **Owner approvals** and approve or reject a pending order. Confirmations only go into the delivery queue after inventory responds.

The browser stores the access token in memory. Sign in again if it expires. The live profile saves the transcript and pending offer in PostgreSQL. An explicit yes confirms one offer. Ending a call clears its pending offer and leaves previously submitted orders intact. Calls expire after 30 minutes or 50 exchanges.

## Standalone demo

Run the following from the repository root with Java 21.

```powershell
.\gradlew.bat :services:voice-agent-service:bootRun
```

Open http://127.0.0.1:8086/ in Chrome or Edge. Try “Do you have iPhone 15 Pro?”, “Reserve two”, then “Yes”. This profile uses seeded inventory and 30-minute holds stored in data/demo-holds.json. It runs without PostgreSQL or a provider key. Use one instance per file and override the location with --dayclose.demo.holds-file if needed.

Set DAYCLOSE_MODE=ollama before starting the demo to resolve indirect stock questions using a local qwen3.5:2b model. Exact names continue to work without the model. The model can only suggest a catalog name. The Java service checks quantities and records confirmed holds.

## Browser smoke test

```powershell
.\gradlew.bat :services:voice-agent-service:bootJar
node voice-call-demo/e2e.mjs
```

The smoke test requires Node 22+ and Chrome or Edge. It launches temporary demo instances, drives the page, restarts the backend, and verifies the speech APIs with synthetic events. Set DAYCLOSE_E2E_OLLAMA=1 to include the local model. These are browser calls. No PSTN provider, physical microphone test or outbound message is involved.
