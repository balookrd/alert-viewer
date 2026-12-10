# Дизайн-спецификация: Alert Viewer для vmalert

**Дата:** 2026-12-10
**Статус:** На согласовании

## 1. Назначение и границы системы

`alert-viewer` — внутренний веб-сервис для приёма алертов от `vmalert` (напрямую по Alertmanager API или через Alertmanager Webhook), их дедуплицированного хранения в PostgreSQL, мониторинга активных инцидентов в реальном времени и поиска по историческому архиву.

В первую версию (MVP) **не входят**: аутентификация/RBAC, правила маршрутизации/нотификаций (Slack/Telegram), управление silence-правилами и дашборды метрик.

## 2. Технологический стек и структура репозитория

Монорепозиторий с раздельной разработкой и контейнеризацией:

- **`backend/`** — Java 21, Spring Boot 3.4 (Gradle Kotlin DSL), Spring Web, Spring Data JPA, `NamedParameterJdbcTemplate` (для динамических фильтров по `JSONB` и полнотекстовому поиску), Flyway, PostgreSQL 16, Testcontainers.
- **`frontend/`** — Svelte 5, TypeScript, Vite, Tailwind CSS.
- **`docker-compose.yml`** — сервисы `postgres` (PostgreSQL 16), `backend` (Spring Boot JAR), `frontend` (Nginx, раздающий собранную статику Svelte и проксирующий `/api/**` на `backend`). В dev-режиме Vite dev-server проксирует `/api/**` на локальный `backend`.

## 3. Модель данных и миграции (PostgreSQL + Flyway)

Используется единая таблица `alerts`, где одна строка соответствует одному инциденту — конкретному набору `labels` с определённым временем начала `starts_at`.

### Таблица `alerts`

| Поле | Тип | Описание |
| --- | --- | --- |
| `id` | `BIGSERIAL PRIMARY KEY` | Суррогатный идентификатор инцидента |
| `fingerprint` | `VARCHAR(64) NOT NULL` | SHA-256 hex от канонически отсортированных пар `key=value` из `labels` |
| `alert_name` | `TEXT NOT NULL` | Значение `labels->>'alertname'` (или `'unknown'`, если отсутствует) |
| `severity` | `TEXT NOT NULL DEFAULT 'unknown'` | Нормализованное в lower-case значение `labels->>'severity'` (или `'unknown'`) |
| `status` | `VARCHAR(16) NOT NULL` | `FIRING` или `RESOLVED` |
| `source_type` | `VARCHAR(16) NOT NULL` | `VMALERT_API` или `WEBHOOK` |
| `labels` | `JSONB NOT NULL` | Полный набор меток алерта |
| `annotations` | `JSONB NOT NULL DEFAULT '{}'::jsonb` | Аннотации алерта (`summary`, `description` и др.) |
| `generator_url` | `TEXT` | Ссылка на выражение/источник в `vmalert` |
| `starts_at` | `TIMESTAMPTZ NOT NULL` | Время начала инцидента |
| `ends_at` | `TIMESTAMPTZ` | Ожидаемое/фактическое время окончания из входящего payload |
| `last_seen_at` | `TIMESTAMPTZ NOT NULL` | Время последнего получения события по инциденту от источника |
| `resolved_at` | `TIMESTAMPTZ` | Время перехода инцидента в статус `RESOLVED` |
| `received_count` | `INTEGER NOT NULL DEFAULT 1` | Количество полученных обновлений/повторов инцидента |
| `search_vector` | `TSVECTOR GENERATED ALWAYS AS (...) STORED` | Полнотекстовый вектор по `alert_name`, `labels::text` и `annotations::text` |

**Ограничения и индексы:**
- `CONSTRAINT uq_alerts_fingerprint_starts_at UNIQUE (fingerprint, starts_at)`
- `idx_alerts_active` — partial B-tree индекс `(severity, starts_at DESC) WHERE status = 'FIRING'`
- `idx_alerts_archive_starts_at` — B-tree индекс `(starts_at DESC, id DESC)`
- `idx_alerts_labels_gin` — `GIN (labels jsonb_path_ops)` для фильтрации `@>` по лейблам
- `idx_alerts_search_gin` — `GIN (search_vector)` для полнотекстового поиска

## 4. Приём алертов, идемпотентность и жизненный цикл

### 4.1. Эндпоинты приёма
1. **`POST /api/v1/alerts` и `POST /api/v2/alerts`** (прямая интеграция с `vmalert`, формат Alertmanager API):
   - Тело запроса: JSON-массив объектов `{ labels, annotations, startsAt, endsAt, generatorURL }`.
   - Ответ: `200 OK` (или `202 Accepted` / `200` с `{"status":"success"}` для совместимости с `vmalert` и `v1`/`v2` клиентами — возвращаем `200 OK` с `{"status":"success"}`).
   - Правило определения статуса:
     - Если `endsAt` отсутствует, является нулевой датой (`0001-01-01T00:00:00Z` / год <= 1) или `endsAt > now`: статус **`FIRING`**.
     - Если `endsAt <= now`: статус **`RESOLVED`**, `resolved_at = endsAt`.
2. **`POST /api/v1/webhook`** (интеграция через Alertmanager Webhook):
   - Тело запроса: `{ status, alerts: [{ status, labels, annotations, startsAt, endsAt, generatorURL, fingerprint }] }`.
   - Для каждого элемента `alerts` используется явный `alert.status` (`firing` -> `FIRING`, `resolved` -> `RESOLVED`; при отсутствии берётся корневой `status`).
   - При `RESOLVED` `resolved_at = endsAt` (если валиден и задан) иначе `now`.

### 4.2. Идемпотентный `UPSERT`
- Для каждого алерта вычисляется `fingerprint = SHA-256` по отсортированным ключам `labels`.
- Выполняется `INSERT ... ON CONFLICT (fingerprint, starts_at) DO UPDATE`:
  - Обновляются `annotations`, `generator_url`, `ends_at`, `last_seen_at = now`, `received_count = alerts.received_count + 1`.
  - Статус обновляется на `RESOLVED`, если пришло событие резолва; если инцидент уже `RESOLVED`, а приходит повторное `FIRING` с тем же `starts_at`, статус возвращается в `FIRING` и `resolved_at` очищается (`NULL`).
- После фиксации транзакции публикуются доменные события в SSE-бродкастер (`alert-upsert` / `alert-resolved`).

### 4.3. Фоновые планировщики
- **Auto-Resolve Job (`@Scheduled`, по умолчанию каждые `30s`):**
  - Переводит в `RESOLVED` все инциденты со статусом `FIRING`, у которых `last_seen_at < now - app.alerts.auto-resolve-timeout` (по умолчанию `PT5M`).
  - Проставляет `resolved_at = now`, `ends_at = COALESCE(ends_at, now)` и публикует события `alert-resolved` в SSE.
- **Archive Retention Job (`@Scheduled`, по умолчанию раз в час):**
  - Удаляет инциденты со статусом `RESOLVED`, у которых `COALESCE(resolved_at, starts_at) < now - app.alerts.archive-retention` (по умолчанию `P90D`). При значении `PT0S` или отключении флага `app.alerts.retention-enabled=false` очистка не выполняется.

## 5. REST & SSE API для фронтенда

- **`GET /api/alerts/active`**
  - Параметры: `severity` (опц., список через запятую), `q` (полнотекстовый поиск), `label` (повторяемый параметр `key:value` или `key=value`), `sort` (`severity_desc` | `starts_at_desc` | `starts_at_asc`).
  - Ответ: список активных инцидентов и сводные счётчики по `severity` (`countsBySeverity`, `total`).
- **`GET /api/alerts/archive`**
  - Параметры: `status` (`FIRING` | `RESOLVED` | все), `severity`, `from` (ISO-8601), `to` (ISO-8601), `q`, `label` (повторяемый `key:value`), `page` (default `0`), `size` (default `50`, max `200`).
  - Ответ: `items`, `page`, `size`, `totalElements`, `totalPages`.
- **`GET /api/alerts/{id}`**
  - Ответ: полная карточка инцидента (404, если не найден).
- **`GET /api/alerts/stream`**
  - `Content-Type: text/event-stream`.
  - События: `connected`, `alert-upsert` (JSON инцидента), `alert-resolved` (JSON инцидента), `heartbeat` (каждые `15s` для удержания соединения за прокси).
- **`GET /api/stats`**
  - Ответ: `activeTotal`, `activeBySeverity`, `archiveTotal`, `topLabelKeys` (для подсказок фильтрации в UI).

## 6. Фронтенд (Svelte 5)

- **Навигация и шапка:**
  - Индикатор состояния live-соединения (`Live SSE` / `Polling fallback`).
  - Бейджи активных алертов по `severity` (`critical`, `warning`, `info`) с быстрым переходом/фильтрацией.
  - Переключатель вкладок **Активные** и **Архив**.
- **Вкладка «Активные»:**
  - Панель фильтров: поиск `q`, мультивыбор `severity`, добавление фильтров по лейблам (`key=value`), переключатель группировки по `alertname`.
  - Таблица/список активных алертов: severity-бейдж, `alertname`, краткий `summary`/`description`, ключевые лейблы, время начала и живой счётчик длительности (`duration`).
  - Боковая панель (drawer) или раскрываемая карточка с полным списком `labels`, `annotations`, `received_count`, `last_seen_at` и ссылкой `generatorURL`.
  - Live-обновление через `EventSource('/api/alerts/stream')`; при разрыве — автоматический reconnect с экспоненциальной задержкой и временным fallback-polling раз в `10s`.
- **Вкладка «Архив»:**
  - Фильтры: полнотекстовый поиск, диапазон дат (`from` / `to` + быстрые пресеты: `1h`, `24h`, `7d`, `30d`), статус (`ALL` / `FIRING` / `RESOLVED`), `severity`, лейблы `key=value`.
  - Таблица результатов с пагинацией, отображением статуса, начала, окончания, длительности инцидента и просмотром деталей в боковой панели.

## 7. Обработка ошибок и тестирование

- Единый `@RestControllerAdvice` с форматом `ProblemDetail` (RFC 7807) для невалидных запросов (`400`), отсутствующих записей (`404`) и внутренних ошибок (`500`).
- Некорректные временные метки (`0001-01-01T00:00:00Z` от Go `time.Time` zero value) безопасно нормализуются в `NULL` при парсинге.
- **Тестирование:**
  - Unit-тесты: вычисление `fingerprint`, парсинг форматов `vmalert` и `webhook`, правила статуса `FIRING`/`RESOLVED`.
  - Интеграционные тесты (Spring Boot + Testcontainers PostgreSQL): миграция Flyway, идемпотентный `UPSERT`, поиск по `JSONB` и `tsvector`, `Auto-Resolve` и `Retention` джобы, SSE-поток.
  - Frontend: проверка сборки TypeScript / Svelte (`npm run check`, `npm run build`).
