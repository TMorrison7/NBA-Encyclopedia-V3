# NBA Encyclopedia

A community NBA encyclopedia built as Spring Boot microservices that talk through Kafka.

This is a monorepo: every service is still its own app with its own database, its own
Kafka topic and its own container. They only share this folder, not code.

| Folder | What it is |
|---|---|
| `contracts/` | JSON Schemas for every Kafka event, plus the AsyncAPI map of topics |
| `local-dev/` | Docker Compose for MySQL, Kafka, Grafana and Mailpit |
| `services/` | One folder per Spring Boot service, each a Maven module |

Stack: Java 25, Spring Boot 4.2, Spring Cloud 2026.0, MySQL 8.4, Kafka (KRaft), Flyway, Testcontainers.

## Quick start

1. Start Docker Desktop.
2. In `local-dev/`: copy `.env.example` to `.env`, then `docker compose up -d`.
3. Run a service from IntelliJ, or `./mvnw -pl services/identity-service spring-boot:run`.
