# Order workflow and recovery

Each decision originates in the commitment database. The gateway verifies the token and passes the identity to internal services. Manual decisions use the owner's identity. Automatic decisions record the matching policy ID. The request body cannot set the audit actor.

| Event | Queue | Transaction |
| --- | --- | --- |
| `commitment.approved`, `commitment.rejected` | `dayclose.inventory.decisions` | Lock the complete set of reservations for the tenant and commitment. Commit valid approved holds or release the remaining holds. Write the result to inventory's outbox. |
| `inventory.order.resolved` | `dayclose.commitment.results` | Record the final result and enqueue a customer outcome. A rejected order stays rejected. |
| `commitment.committed`, `commitment.declined`, `commitment.failed` | `dayclose.notification.outcomes` | Record the event in the inbox. Queue one template rendering when a recipient is available. |

All routes use the durable topic exchange `dayclose.events`. Version 1 payloads are in [Workflow.java](libs/dayclose-events/src/main/java/com/dayclose/events/Workflow.java). The correlation ID identifies the order throughout. The causation ID identifies the triggering event. Individual reservation facts are optional broadcasts.

## What can be retried

- Reuse the same commitment UUID for reservation and order creation. A matching retry returns the existing record. A changed line, type or customer conflicts. The service can obtain the ID from the first hold for older clients.
- Owner decisions lock the commitment. Repeating the same decision is safe. A conflicting decision returns HTTP 409. Once the stock result arrives, the database rejects transitions out of a terminal state.
- The relay locks a batch with `SKIP LOCKED`, publishes persistent messages, and waits for broker confirmation. An unconfirmed or unroutable workflow event remains unpublished for retry. A crash between publish and database commit can cause redelivery. Consumer inbox insertion and business writes share one transaction.
- The listener retries transient failures up to five attempts. Inspect the corresponding queue with suffix `.dead` in RabbitMQ after exhaustion. Fix the cause and replay the original envelope with its original event ID and routing key. Never manufacture a new approval to recover a delivery.
- A hold must still be current, held, active, correctly priced in INR and match the entire supplied order. Any mismatch prevents sale of every line. Existing holds are released together. An order awaiting review can outlive its holds. Approval after expiry fails and the customer must make a new request.
- Notification workers use five-minute leases and bounded retries with backoff. Provider acceptance and a database status update cannot be committed together. Review the provider log after an ambiguous timeout.

## Operational checks

Inspect the service's own database. For a stuck order, first check the unpublished outbox and dead-letter queues, then inspect the consumer inbox by event ID.

```sql
SELECT event_id, event_type, correlation_id, retry_count, occurred_at
FROM outbox WHERE NOT published ORDER BY id LIMIT 50;

SELECT event_id, event_type, processed_at
FROM inbox ORDER BY processed_at DESC LIMIT 50;
```

The notification V1 migration in older source used `now()` inside a partial index predicate. PostgreSQL rejects that predicate during initial installation. The corrected index filters only by status. The worker checks the timestamp at claim time. Environments that previously patched V1 manually should compare their migration history and index definition before upgrading.
