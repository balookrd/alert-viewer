# Alert Viewer

Веб-приложение для периодического опроса алертов из VictoriaMetrics / Alertmanager (`/api/v2/alerts`), хранения инцидентов в PostgreSQL и просмотра активных алертов (сверху) и истории/архива (снизу) на одном split-экране.

[English version](README.md)

## Архитектура

- **Backend (`backend/`)**: Java 21, Spring Boot 3.4, Flyway, PostgreSQL 16 (`JSONB` + `GIN` + `tsvector`), pull-поллер `/api/v2/alerts`, SSE-поток (`/api/alerts/stream`), фоновая очистка архива (retention).
- **Frontend (`frontend/`)**: Svelte 5, TypeScript, Vite, Tailwind CSS. Верхняя половина экрана — активные и `suppressed` алерты с живой длительностью; нижняя половина — поиск по архиву; боковая панель деталей — `labels`, `annotations`, `silencedBy` и ссылка `generatorURL`.

## Быстрый запуск (Docker Compose)

```bash
docker compose up --build
```

- UI: http://localhost:3000
- Backend API: http://localhost:8080

## Конфигурация источников (`backend/src/main/resources/application.yml`)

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

## Локальная разработка

```bash
# Запуск PostgreSQL
docker compose up -d postgres

# Запуск бэкенда
cd backend && ./gradlew bootRun

# Запуск фронтенда
cd frontend && npm install && npm run dev
```

## Тесты

```bash
cd backend && ./gradlew test
cd frontend && npm run check && npm run build
```
