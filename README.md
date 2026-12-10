# Alert Viewer

Web application for polling alerts from VictoriaMetrics / Alertmanager (`/api/v2/alerts`), storing deduplicated alert incidents in PostgreSQL, and inspecting both active/suppressed alerts and historical archive on a single split-view screen.

[Русская версия](README.ru.md)

## Architecture

- **Backend (`backend/`)**: Java 21, Spring Boot 3.4, Flyway, PostgreSQL 16 (`JSONB` + `GIN` + `tsvector`), scheduled pull-poller for `/api/v2/alerts`, SSE stream (`/api/alerts/stream`), archive retention job.
- **Frontend (`frontend/`)**: Svelte 5, TypeScript, Vite, Tailwind CSS. Top pane displays active/suppressed alerts with live duration; bottom pane displays searchable archive history; slide-over drawer shows full labels, annotations, `silencedBy`, and `generatorURL`.

## Quick Start (Docker Compose)

```bash
docker compose up --build
```

- UI: http://localhost:3000
- Backend API: http://localhost:8080

## Configuration (`backend/src/main/resources/application.yml`)

```yaml
app:
  poller:
    interval: PT30S
    timeout: PT10S
  retention:
    enabled: true
    archive-ttl: P90D
  sources:
    - id: radcom-prod
      name: "Radcom Prod"
      base-url: "http://vmalert.example.internal:9093"
      active: true
      silenced: true
      inhibited: true
      unprocessed: false
      filters:
        - "env=radcom-prod"
      enabled: true
```

## Development

```bash
# Start PostgreSQL
docker compose up -d postgres

# Run Backend
cd backend && ./gradlew bootRun

# Run Frontend
cd frontend && npm install && npm run dev
```

## Tests

```bash
cd backend && ./gradlew test
cd frontend && npm run check && npm run build
```
