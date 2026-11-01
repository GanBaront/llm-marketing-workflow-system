# Business API

Spring Boot 3.4 / Java 21 business API skeleton for the marketing workflow project.

## Run locally

```powershell
mvn spring-boot:run
```

The service listens on port `8080` by default; override with `SERVER_PORT`.

## Current endpoints

- `GET /api/v1/products?status=active&page=1&pageSize=20`
- `POST /api/v1/generation-tasks`
- `GET /api/v1/generation-tasks/{taskId}`

Current records and generation results are explicitly marked/demo-only and stored in memory. Restarting the service clears tasks. Authentication, persistence, and AI orchestration are not connected yet. See [`../../docs/api/generation-workbench.md`](../../docs/api/generation-workbench.md) for the contract.
