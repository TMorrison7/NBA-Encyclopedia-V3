# local-dev

Runs everything the NBA Encyclopedia services need on your PC.

## Start

1. Start Docker Desktop.
2. `copy .env.example .env` and set your own passwords.
3. `docker compose up -d`
4. `docker compose ps` until everything says healthy.

## What runs where

| Container | Address on your PC | Why |
|---|---|---|
| mysql | localhost:3307 | One server, one database + user per service (`identity_db` / `identity_svc`, ...) |
| kafka | localhost:9092 | Single broker in KRaft mode (no ZooKeeper) |
| kafka-ui | http://localhost:8085 | Browse topics, messages and dead-letter topics |
| otel-lgtm | http://localhost:3000 | Grafana with traces (Tempo), logs (Loki) and metrics; OTLP on 4317/4318 |
| mailpit | http://localhost:8025 | Catches emails such as verification links; SMTP on 1025 |

MySQL uses 3307 because your own MySQL80 service already has 3306.

## Reset

`docker compose down -v` deletes all data. The database init script only runs on a fresh volume,
so use this after changing `mysql/init`.
