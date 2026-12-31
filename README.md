# DayClose

DayClose answers shop questions, checks inventory and takes stock requests by voice or text. Customers confirm a temporary hold before it enters review. An explicit shop policy can approve an order automatically. Otherwise the owner decides. The shop sends an order confirmation only after inventory commits the whole order.

## Run the project

Use Java 21, Node 22 or newer, and Docker Compose v2. From the repository root, start the infrastructure and build all seven services. On Windows use `.\gradlew.bat` in place of `./gradlew`.

```sh
docker compose -f deploy/compose/docker-compose.yml up -d --wait postgres rabbitmq
./gradlew clean build
node tools/run-workflow.mjs --serve
```

Open [the shop assistant](http://127.0.0.1:18080/) after the services report ready. This launcher uses six PostgreSQL databases, local RabbitMQ and **mock SMS and WhatsApp delivery**. It binds to loopback and runs the integrated voice profile. Ctrl+C stops the Java processes. Run the [setup example](END_TO_END_GUIDE.md) once to register a shop, add stock and load an FAQ.

For a browser-only trial without infrastructure, run `./gradlew :services:voice-agent-service:bootRun` and open [the standalone demo](http://127.0.0.1:8086/). See [browser call instructions](voice-call-demo/README.md) for the differences between the two profiles.

## What happens to an order

1. The voice service answers questions from the shop's documents, or looks up a product by name or SKU. It requests confirmation before submitting a hold.
2. The commitment service matches the tenant's enabled rules by descending priority. Manual review wins ties. Missing, disabled or invalid rules cannot grant approval.
3. The decision and its outgoing event share a database transaction. RabbitMQ delivers the decision to inventory, which locks and verifies every line. A rejected or invalid order releases its remaining holds.
4. The inventory result moves the approved commitment to `COMMITTED` or `FAILED`. The notification service queues a customer update when a recipient is available. Each consumer deduplicates by event ID within its transaction.

See [event contracts and recovery](SAGA_IMPLEMENTATION_COMPLETE.md) and [the API guide](END_TO_END_GUIDE.md).

| Service | Local launcher | Responsibility |
| --- | ---: | --- |
| API gateway | 18080 | Browser assets, JWT verification and routing |
| Auth | 18081 | Shop registration, sessions and signing keys |
| Inventory | 18082 | Products, locations, balances, reservations and stock decisions |
| Commitment | 18083 | Owner inbox, policy rules and order state |
| Knowledge | 18084 | Tenant documents, ranked passages and grounded answers |
| Notification | 18085 | Scheduled SMS and WhatsApp templates, retries and delivery history |
| Voice agent | 18086 | Browser calls, saved transcripts and confirmation handling |

Use the gateway for all client requests. Individually launched services default to ports 8080–8086. The internal services trust gateway identity headers and must remain on a private network. Keep the local development credentials and ephemeral auth signing keys out of production.

## Verify

Run the following with the local infrastructure running and the `--serve` launcher stopped. The workflow creates disposable test shops in the local databases. It starts and stops its own JVMs and forces mock delivery.

```sh
./gradlew clean build
node tools/run-workflow.mjs
node voice-call-demo/e2e.mjs
```

The tests exercise tenant isolation, policy limits and priority, simultaneous approval requests, stock commit, compensation, expiry, scheduled reminders and the voice flow. The browser smoke test uses Chrome or Edge with synthetic speech events. CI repeats both flows on pull requests.

## Integration boundaries

- Knowledge retrieval uses PostgreSQL full-text search. Without a model, the service returns the best matching passage with sources. To enable generated answers, run Ollama locally with a downloaded chat model and set `KNOWLEDGE_MODEL` to its name before starting the launcher.
- The browser performs speech recognition and speech synthesis. PSTN routing and microphone hardware testing are outside the browser flow.
- Real delivery requires a separately configured Twilio sender and credentials. See [provider configuration](END_TO_END_GUIDE.md#notification-delivery). The local launcher always simulates delivery.

## License

Internal project. All rights reserved.
