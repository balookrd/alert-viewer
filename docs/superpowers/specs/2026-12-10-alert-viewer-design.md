# Дизайн-спецификация: Alert Viewer (Pull-модель для vmalert / Alertmanager API)

**Дата:** 2026-12-10
**Статус:** На согласовании

## 1. Назначение и границы системы

`alert-viewer` — внутренний веб-сервис, который периодически опрашивает `GET /api/v2/alerts` (Alertmanager / VictoriaMetrics Alertmanager API), сохраняет текущее состояние и историю инцидентов в PostgreSQL, отображает активные и засайленсенные (`suppressed`) алерты в реальном времени и предоставляет полнотекстовый/лейбловый поиск по архиву.

Преимущество pull-модели: не требуется изменять конфигурацию `vmalert` или Alertmanager и настраивать обратные webhook-маршруты.

В первую версию (MVP) **не входят**: аутентификация/RBAC, создание/удаление silence-правил в Alertmanager, маршрутизация уведомлений.

## 2. Технологический стек и структура репозитория

Монорепозиторий:

- **`backend/`** — Java 21, Spring Boot 3.4 (Gradle Kotlin DSL), Spring Web, `RestClient` (для опроса `/api/v2/alerts`), Spring Data JPA + `NamedParameterJdbcTemplate` (для `UPSERT` и динамических JSONB/FTS-запросов), Flyway, PostgreSQL 16, Testcontainers + MockWebServer.
- **`frontend/`** — Svelte 5, TypeScript, Vite, Tailwind CSS.
- **`docker-compose.yml`** — сервисы `postgres` (PostgreSQL 16), `backend` (Spring Boot JAR), `frontend` (Nginx, раздающий статику Svelte и проксирующий `/api/**` на `backend`). В dev-режиме Vite проксирует `/api/**` на локальный `backend`.

## 3. Конфигурация источников (`application.yml`)

```yaml
app:
  poller:
    interval: PT30S
    timeout: PT10S
  retention:
    enabled: true
    archive-ttl: P90D
    cleanup-cron: "0 0 * * * *"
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

Поддерживается любое количество источников в `app.sources` (с разными `base-url` и/или `filters`).

## 4. Модель данных и миграции (PostgreSQL + Flyway)

Используется единая таблица `alerts`, где одна строка соответствует одному инциденту в рамках конкретного источника — `(source_id, fingerprint, starts_at)`.

### Таблица `alerts`

| Поле | Тип | Описание |
| --- | --- | --- |
| `id` | `BIGSERIAL PRIMARY KEY` | Суррогатный идентификатор инцидента |
| `source_id` | `VARCHAR(64) NOT NULL` | Идентификатор источника из `app.sources` |
| `fingerprint` | `VARCHAR(64) NOT NULL` | Значение `fingerprint` из `/api/v2/alerts` (fallback: SHA-256 от отсортированных `labels`) |
| `alert_name` | `TEXT NOT NULL` | `labels->>'alertname'` (или `'unknown'`) |
| `severity` | `TEXT NOT NULL DEFAULT 'unknown'` | Lower-case значение из `labels->>'severity'` или `annotations->>'severity'` (иначе `'unknown'`) |
| `env` | `TEXT` | `labels->>'env'` (для быстрой фильтрации) |
| `alert_group` | `TEXT` | `labels->>'alertgroup'` (для группировки и фильтрации) |
| `state` | `VARCHAR(16) NOT NULL` | `ACTIVE` (из `active`), `SUPPRESSED` (из `suppressed`), `RESOLVED` (пропал из снимка) |
| `silenced_by` | `JSONB NOT NULL DEFAULT '[]'::jsonb` | Массив ID из `status.silencedBy` |
| `inhibited_by` | `JSONB NOT NULL DEFAULT '[]'::jsonb` | Массив ID из `status.inhibitedBy` |
| `labels` | `JSONB NOT NULL` | Полный набор меток алерта |
| `annotations` | `JSONB NOT NULL DEFAULT '{}'::jsonb` | Аннотации (`summary`, `description`, `severity`, `mailto`, `notifType` и др.) |
| `generator_url` | `TEXT` | Ссылка на правило в `vmalert` |
| `starts_at` | `TIMESTAMPTZ NOT NULL` | Время начала инцидента |
| `ends_at` | `TIMESTAMPTZ` | Время окончания из Alertmanager |
| `source_updated_at` | `TIMESTAMPTZ` | Значение `updatedAt` из Alertmanager |
| `last_seen_at` | `TIMESTAMPTZ NOT NULL` | Время последнего успешного опроса, в котором присутствовал алерт |
| `resolved_at` | `TIMESTAMPTZ` | Время перевода инцидента в статус `RESOLVED` |
| `search_vector` | `TSVECTOR GENERATED ALWAYS AS (...) STORED` | Полнотекстовый вектор по `alert_name`, `labels::text` и `annotations::text` |

**Ограничения и индексы:**
- `CONSTRAINT uq_alerts_source_fp_starts UNIQUE (source_id, fingerprint, starts_at)`
- `idx_alerts_open` — partial B-tree индекс `(state, severity, starts_at DESC) WHERE state IN ('ACTIVE', 'SUPPRESSED')`
- `idx_alerts_archive_starts_at` — B-tree индекс `(starts_at DESC, id DESC)`
- `idx_alerts_labels_gin` — `GIN (labels jsonb_path_ops)`
- `idx_alerts_search_gin` — `GIN (search_vector)`

## 5. Механизм опроса (Pull-поллер) и жизненный цикл

1. **Периодический опрос (`@Scheduled` по `app.poller.interval`)** и ручной триггер `POST /api/sources/{id}/sync`:
   - Для каждого включённого источника формируется запрос `GET {base-url}/api/v2/alerts` с query-параметрами `active`, `silenced`, `inhibited`, `unprocessed` и повторяемыми `filter`.
   - **Защита от сетевых сбоев:** если запрос завершился ошибкой (таймаут, 5xx, ошибка сети/парсинга), состояние алертов этого источника в БД **не изменяется** (ложный резолв исключён), фиксируется статус источника `ERROR` с текстом ошибки.
2. **Сверка снимка (Reconciliation) в одной транзакции:**
   - Для открытых инцидентов (`state IN ('ACTIVE', 'SUPPRESSED')`) действует частичный уникальный индекс по `(source_id, fingerprint)` (стабилизирует HA-реплики Alertmanager с расходящимся `startsAt`). Если открытая запись уже существует, она обновляется по `id` с сохранением исходного `starts_at`; иначе выполняется `INSERT ... ON CONFLICT (source_id, fingerprint, starts_at) DO UPDATE`.
   - Все открытые алерты этого `source_id` в БД (`state IN ('ACTIVE', 'SUPPRESSED')`), чей `fingerprint` **не пришёл** в текущем успешном снимке, переводятся в `state = 'RESOLVED'`, `resolved_at = syncTime`.
   - После коммита транзакции изменения (новые, обновлённые и резолвнутые алерты, а также статус источника) публикуются в SSE-поток.
3. **Archive Retention Job (`@Scheduled` по `app.retention.cleanup-cron`):**
   - Удаляет записи со статусом `RESOLVED`, у которых `COALESCE(resolved_at, starts_at) < now - app.retention.archive-ttl`.

## 6. REST & SSE API для фронтенда

- **`GET /api/alerts/active`**
  - Параметры: `sourceId`, `state` (`ACTIVE` | `SUPPRESSED` | оба по умолчанию), `severity`, `env`, `q` (полнотекстовый поиск), `label` (повторяемый `key:value` или `key=value`), `sort` (`severity_desc` | `starts_at_desc` | `starts_at_asc`).
  - Ответ: `items`, `countsBySeverity`, `countsByState` (`active`, `suppressed`), `total`.
- **`GET /api/alerts/archive`**
  - Параметры: `sourceId`, `state` (по умолчанию `RESOLVED`; опционально `ACTIVE` | `SUPPRESSED` | `RESOLVED`), `severity`, `env`, `from` (проверяет `COALESCE(resolved_at, last_seen_at, starts_at) >= from`), `to` (ISO-8601), `q`, `label` (повторяемый `key:value`), `page` (default `0`), `size` (default `50`, max `200`).
  - Ответ: `items`, `page`, `size`, `totalElements`, `totalPages`.
- **`GET /api/alerts/{id}`**
  - Полная карточка инцидента (`404`, если не найден).
- **`GET /api/sources` и `POST /api/sources/{id}/sync`**
  - Список настроенных источников со статусом последнего опроса (`OK` / `ERROR`, `lastSyncAt`, `lastError`, `lastAlertCount`) и ручной запуск опроса.
- **`GET /api/alerts/stream`**
  - SSE-поток: `connected`, `sync-completed` (сводка обновления + статус источника), `heartbeat` (каждые `15s`). При событии `sync-completed` UI мягко обновляет активный список или применяет дельту.
- **`GET /api/stats`**
  - Сводка по открытым алертам, архиву, доступным `env` и популярным ключам `labels` для автодополнения фильтров.

## 7. Фронтенд (Svelte 5)

- **Единый экран со split-компоновкой (сверху — активные, снизу — история):**
  - Оба раздела отображаются одновременно на одном экране: верхняя часть (~50% высоты) — **Активные алерты**, нижняя часть (~50% высоты) — **История (Архив)**, с возможностью независимой прокрутки и фильтрации каждого блока (а также с кнопкой быстрого разворачивания нужного блока на всю высоту при необходимости).
- **Шапка:**
  - Сводка открытых алертов по `severity` (`critical`, `warning`, `info`) и состоянию (`Active` / `Suppressed`).
  - Индикатор статуса опроса источников (`OK` / `Error`, время последнего синка) + кнопка **Sync now**.
  - Индикатор live-соединения (`SSE` / `Polling fallback`).
- **Верхний раздел «Активные алерты»:**
  - Быстрые фильтры: `Active` / `Suppressed` / Все открытые, `severity`, `env`, источник, полнотекстовый поиск `q`, фильтры по лейблам (`key=value`), переключатель группировки по `alertgroup` / `alertname`.
  - Таблица/список: `severity`-бейдж, статус (`ACTIVE` или `SUPPRESSED` с количеством silence), `alertname`, `instance`, `summary`, время начала и длительность.
- **Нижний раздел «История (Архив)»:**
  - Полнотекстовый поиск, диапазон дат (`from` / `to` + пресеты `1h`, `24h`, `7d`, `30d`), `state`, `severity`, `env`, `label=key:value`.
  - Таблица с пагинацией, статусом, временем начала/окончания и длительностью каждого инцидента.
- **Боковая панель деталей (drawer):**
  - Открывается при клике на любой алерт (как из активных, так и из истории): полные `labels`, `annotations` (с кликабельными ссылками на Dashboard / `generatorURL` и `mailto`), `silencedBy`, `fingerprint`, `startsAt`, `endsAt`, `lastSeenAt`.

## 8. Обработка ошибок и тестирование

- Единый `@RestControllerAdvice` с `ProblemDetail` (RFC 7807).
- Безопасный парсинг дат (`0001-01-01T00:00:00Z` -> `NULL`).
- **Тестирование:**
  - Unit-тесты: маппинг `/api/v2/alerts` DTO, извлечение `severity` из `labels`/`annotations`, расчёт fallback `fingerprint`.
  - Интеграционные тесты (Spring Boot + Testcontainers PostgreSQL + MockWebServer): опрос `/api/v2/alerts`, появление `ACTIVE`/`SUPPRESSED`, авто-резолв при исчезновении из снимка, защита от ложного резолва при ошибке источника, поиск по `JSONB` и `tsvector`, `Retention` джоба.
  - Frontend: `npm run check`, `npm run build`.
