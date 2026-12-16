# Alert Viewer

Web application for polling alerts from VictoriaMetrics / Alertmanager (`/api/v2/alerts`), storing deduplicated alert incidents in PostgreSQL (or running statelessly in memory), and inspecting active/suppressed alerts alongside historical archive.

[Русская версия](README.ru.md)

## Architecture

- **Backend (`backend/`)**: Java 21, Spring Boot 3.5, Flyway, PostgreSQL 19 (`JSONB` + `GIN` + `tsvector`), scheduled pull-poller for `/api/v2/alerts`, SSE stream (`/api/alerts/stream`), archive retention job. Supports a database-free `memory` storage mode (`STORAGE_MODE=memory`) that disables JDBC/Flyway auto-configuration and keeps only the latest snapshot in memory.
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

## Kubernetes (Helm Chart)

A ready-to-use Helm chart is located in [`charts/alert-viewer`](charts/alert-viewer/Chart.yaml) (deploys `ConfigMap`, `Deployment`, `Service`, `Ingress`, and an optional `Secret` in `postgres` mode):

```bash
# Stateless mode (default, in-memory)
helm upgrade --install alert-viewer ./charts/alert-viewer \
  -n spnp-kafka--prod-monitoring --create-namespace \
  -f my-values.yaml

# With external PostgreSQL
helm upgrade --install alert-viewer ./charts/alert-viewer \
  -n spnp-kafka--prod-monitoring \
  --set app.storageMode=postgres \
  --set app.retention.enabled=true \
  --set app.postgres.url=jdbc:postgresql://postgres:5432/alert_viewer \
  --set app.postgres.existingSecret=alert-viewer-db
```

Key parameters live in [`charts/alert-viewer/values.yaml`](charts/alert-viewer/values.yaml) (`image`, `imagePullSecrets`, `ingress`, `config.sources`, `app.storageMode`, `resources`, `probes`).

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

### Configuring the `Instance / Env` Column

You can customize the column title and where the primary (top line) and secondary (bottom line) values are extracted from — globally under `app.instance-column` and/or per source under `app.sources[*].instance-column`:

```yaml
app:
  instance-column:
    title: "Instance / Env"      # default: "Instance / Env"
    primary: [instance, host, pod] # default: [instance]
    secondary: [env, namespace]    # default: [env]
  sources:
    - id: kafka
      name: "Kafka Prod"
      base-url: http://vmalert-1.example.internal:9093
      active: true
      enabled: true
      instance-column:
        title: "Broker / Cluster"  # overrides only the specified fields
        secondary: [kafka_cluster, env]
```

- **Fallback order:** keys in `primary` and `secondary` are evaluated in order; the first non-blank value is used.
- **Supported keys:** `<label>` or `labels.<key>` (from alert labels), `annotations.<key>` (from alert annotations), and metadata fields `sourceName`, `sourceId`, `alertGroup`, `severity`, `alertName`, `env`.
- **Inheritance:** omitted fields in a source's `instance-column` inherit from `app.instance-column` (and then from built-in defaults). Setting an explicit empty list (`[]`) hides that line instead of inheriting.
- **Scope:** `primary` is also used for the badge in grouped view; `secondary` is also resolved into `alert.env` during polling (driving the `Env` dropdown filter and detail drawer badge). On startup in PostgreSQL mode, stored `env` values for existing active and archived alerts are automatically synchronized with the current `secondary` config, and table display values are computed on the fly.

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
