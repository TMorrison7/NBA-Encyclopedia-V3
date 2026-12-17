# contracts

The shared language of the NBA Encyclopedia services: what every Kafka event looks like.

Services never share Java classes. Each service reads these schemas and writes its own
small record classes, so every service can be built and deployed on its own.

## Layout

```
schemas/common/envelope.v1.schema.json   the wrapper every event uses
schemas/common/UserDataPurged.v1...      events several services publish
schemas/<service>/<Event>.v<N>.schema.json
examples/<service>/<Event>.v<N>.example.json   one valid message per event, for contract tests
asyncapi.yaml                             topics, producers and consumers
```

## The envelope

```json
{
  "eventId": "uuid (v7)",          // consumers dedupe on this
  "eventType": "UserRegistered",
  "eventVersion": 1,
  "occurredAt": "2026-12-17T18:04:11.532Z",
  "producer": "identity-service",
  "aggregateType": "User",
  "aggregateId": "uuid",           // also the Kafka key, so one user's events stay in order
  "correlationId": "uuid",         // same for every event in one saga
  "causationId": "uuid",           // eventId that caused this one (optional)
  "payload": { }
}
```

## Topics

One topic per producing service, `<service>.events.v1`, plus `<topic>.DLT` for messages a
consumer could not handle after retries.

## Versioning rules

- Adding an optional payload field is compatible: keep the same version.
  Consumers must ignore fields they don't know (payloads allow extra properties for this reason).
- Renaming, removing or changing the meaning of a field is breaking: add `<Event>.v2`,
  publish v1 and v2 side by side until every consumer has moved, then retire v1.
- The envelope itself is versioned the same way (`envelope.v1`).

## Adding an event

1. Add `schemas/<service>/<Event>.v1.schema.json` (copy an existing one).
2. Add a matching example under `examples/`.
3. List it in `asyncapi.yaml` with its consumers.
4. Run `npm install` once, then `npm test`: every example must pass its schema.
