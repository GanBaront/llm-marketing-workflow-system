# Business API

Spring Boot 3.4 / Java 21 business API for the marketing workflow project.

## Run locally

```powershell
$env:DB_URL = "jdbc:mysql://localhost:3306/marketing_content_platform?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai"
$env:DB_USERNAME = "<your MySQL username>"
$env:DB_PASSWORD = "<your MySQL password>"
mvn spring-boot:run
```

The service listens on port 8080 by default; override with SERVER_PORT. Do not commit connection credentials or put passwords in source files.

The database has no product rows by default. To exercise the workbench with clearly marked demo products, optionally run [`../../database/seeds/demo_products.sql`](../../database/seeds/demo_products.sql) once in Navicat. The service never inserts seed data automatically.

## Current endpoints

- `GET /api/v1/products?status=active&page=1&pageSize=20`
- `POST /api/v1/generation-tasks`
- `GET /api/v1/generation-tasks/{taskId}`

Products, generation task requests, candidates, and quality-check records are stored in MySQL. The database starts empty; product rows must be added before a task can be created. The current generated copy and quality check remain explicitly demo-only; real AI orchestration and authentication are not connected. See ../../docs/api/generation-workbench.md for the API contract.
