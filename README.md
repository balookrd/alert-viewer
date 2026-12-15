# Alert Viewer

Web application for polling alerts from VictoriaMetrics / Alertmanager (`/api/v2/alerts`), storing deduplicated alert incidents in PostgreSQL (or running statelessly in memory), and inspecting active/suppressed alerts alongside historical archive.

[Русская версия](README.ru.md)

## Architecture

- **Backend (`backend/`)**: Java 21, Spring Boot 3.4, Flyway, PostgreSQL 16 (`JSONB` + `GIN` + `tsvector`), scheduled pull-poller for `/api/v2/alerts`, SSE stream (`/api/alerts/stream`), archive retention job. Supports a database-free `memory` storage mode (`STORAGE_MODE=memory`) that disables JDBC/Flyway auto-configuration and keeps only the latest snapshot in memory.
- **Frontend (`frontend/`)**: Svelte 5, TypeScript, Vite, Tailwind CSS. Top pane displays active/suppressed alerts with live duration; bottom pane displays searchable archive history; slide-over drawer shows full labels, annotations, `silencedBy`, and `generatorURL`. When `historyEnabled` is `false` (`memory` mode), the archive pane and layout switcher are hidden and active alerts occupy the full viewport.

## Quick Start (Docker Compose)

### With PostgreSQL (default, full history)

```bash
docker compose up --build
```

### Without Database (stateless, active alerts only)

```bash
docker compose -f docker-compose.stateless.yml up --build
```

### From Prebuilt Release Binary (no local Gradle/Node build)

```bash
./scripts/download-release.sh          # latest release (or falls back to nightly)
# or: ./scripts/download-release.sh nightly

# Stateless (in-memory, no DB):
docker compose -f docker-compose.release.yml up -d

# With PostgreSQL (full history/archive):
docker compose -f docker-compose.release.yml -f docker-compose.release.pg.yml up -d
```

- UI & API: http://localhost:8080

## External Sources Configuration (`config/sources.yml`)

Alert sources are configured outside the backend image in [`config/sources.yml`](config/sources.yml) and mounted into the container via `SPRING_CONFIG_ADDITIONAL_LOCATION=optional:file:/config/sources.yml`. To use another file without rebuilding images:

```bash
SOURCES_CONFIG=/path/to/sources.yml docker compose -f docker-compose.stateless.yml up -d
```

```yaml
app:
  sources:
    - id: cluster-alpha
      name: "Cluster Alpha"
      base-url: https://alertmanager.example.com
      active: true
      silenced: true
      inhibited: true
      unprocessed: false
      filters: []
      enabled: true
    - id: staging-eu
      name: "Staging EU"
      base-urls:
        - http://vmalert-1.example.internal:9093
        - http://vmalert-2.example.internal:9093
      active: true
      silenced: true
      inhibited: true
      unprocessed: false
      filters:
        - "env=staging-eu"
      enabled: false
```

Each source supports either a single `base-url` or a list of HA replicas via `base-urls`. When multiple hosts are configured, the poller performs sticky failover: it sticks to the last responsive host and switches to the next replica in the list only if the active host fails. Sources sharing the same host list also share sticky failover state to avoid repeated timeouts.

After editing `config/sources.yml`, apply changes with `docker compose restart backend` (no rebuild required).

For local deployments without committing real endpoints to git, create `config/sources.local.yml` and `.env` (`SOURCES_CONFIG=./config/sources.local.yml`) — both are ignored by `.gitignore`.

## Development

```bash
# 1a. Full mode with PostgreSQL
docker compose up -d postgres
cd backend && SPRING_CONFIG_ADDITIONAL_LOCATION=optional:file:../config/sources.yml ./gradlew bootRun

# 1b. Stateless mode without PostgreSQL
cd backend && STORAGE_MODE=memory SPRING_CONFIG_ADDITIONAL_LOCATION=optional:file:../config/sources.yml ./gradlew bootRun

# 2. Run Frontend
cd frontend && npm install && npm run dev
```

## Tests

```bash
cd backend && ./gradlew test
cd frontend && npm run check && npm run build
```
