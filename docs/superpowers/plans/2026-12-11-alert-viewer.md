# Alert Viewer Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Построить веб-приложение `alert-viewer` (Java 21 / Spring Boot 3.4 + Svelte 5 + PostgreSQL 16), которое опрашивает `/api/v2/alerts` (Alertmanager / VictoriaMetrics), сохраняет активные и исторические алерты в PostgreSQL и отображает на едином split-экране активные алерты (сверху) и историю (снизу).

**Architecture:** Pull-поллер в Spring Boot по расписанию опрашивает настроенные источники `/api/v2/alerts`, выполняет транзакционный `UPSERT` по `(source_id, fingerprint, starts_at)` и переводит пропавшие из успешного снимка алерты в `RESOLVED`. Изменения транслируются через SSE на фронтенд (Svelte 5 + Tailwind CSS), где верхняя половина экрана отдана активным/suppressed алертам, а нижняя — поиску по архиву.

**Tech Stack:** Java 21, Spring Boot 3.4, Gradle Kotlin DSL, Flyway, PostgreSQL 16, Testcontainers, OkHttp MockWebServer, Svelte 5, TypeScript, Vite, Tailwind CSS, Docker Compose.

## Global Constraints

- Язык кода/идентификаторов — английский; UI, документация и комментарии при необходимости — русский/английский по контексту.
- Двуязычная документация: `README.md` и `README.ru.md`.
- Обязательная единая таблица `alerts` с ключом `(source_id, fingerprint, starts_at)` и полями `state` (`ACTIVE`, `SUPPRESSED`, `RESOLVED`), `severity` (из `labels.severity` или `annotations.severity`), `silenced_by`, `inhibited_by`, `labels` (`jsonb`), `annotations` (`jsonb`), `search_vector` (`tsvector`).
- При сетевой ошибке / 5xx источника алерты в БД НЕ резолвятся.
- UI строго следует `design-system/alert-viewer/MASTER.md` (OLED Dark Mode, Fira Sans + Fira Code, SVG-иконки, без emoji) и split-компоновке (сверху — активные, снизу — история).

---

### Task 1: Инициализация `backend/` (Gradle, Spring Boot 3.4, Flyway, PostgreSQL схема)

**Files:**
- Create: `backend/settings.gradle.kts`
- Create: `backend/build.gradle.kts`
- Create: `backend/gradle/wrapper/*` (через `gradle:8.11-jdk21`)
- Create: `backend/src/main/java/com/alertviewer/AlertViewerApplication.java`
- Create: `backend/src/main/java/com/alertviewer/config/AppProperties.java`
- Create: `backend/src/main/resources/application.yml`
- Create: `backend/src/main/resources/db/migration/V1__init_alerts_table.sql`
- Test: `backend/src/test/java/com/alertviewer/FlywayMigrationTest.java`

**Interfaces:**
- Produces: Spring Boot контекст, Flyway-схема `alerts`, бин `AppProperties`.

- [ ] **Step 1:** Создать `backend/settings.gradle.kts`, `backend/build.gradle.kts` (зависимости: `spring-boot-starter-web`, `spring-boot-starter-jdbc`, `spring-boot-starter-validation`, `flyway-core`, `flyway-database-postgresql`, `postgresql`, `testcontainers-postgresql`, `testcontainers-junit-jupiter`, `mockwebserver`).
- [ ] **Step 2:** Сгенерировать Gradle Wrapper (`./gradlew`).
- [ ] **Step 3:** Создать `V1__init_alerts_table.sql` со схемой таблицы `alerts`, ограничением `uq_alerts_source_fp_starts` и индексами (`idx_alerts_open`, `idx_alerts_archive_starts_at`, `idx_alerts_labels_gin`, `idx_alerts_search_gin`).
- [ ] **Step 4:** Написать `FlywayMigrationTest` (Testcontainers PostgreSQL 16), проверяющий старт контекста и наличие таблицы `alerts` и индексов.
- [ ] **Step 5:** Запустить `./gradlew test --tests com.alertviewer.FlywayMigrationTest` и убедиться, что тест проходит.
- [ ] **Step 6:** Закоммитить.

---

### Task 2: Доменная модель, DTO `/api/v2/alerts` и `AlertMapper`

**Files:**
- Create: `backend/src/main/java/com/alertviewer/domain/AlertState.java`
- Create: `backend/src/main/java/com/alertviewer/domain/AlertRecord.java`
- Create: `backend/src/main/java/com/alertviewer/poller/AlertmanagerAlertDto.java`
- Create: `backend/src/main/java/com/alertviewer/poller/AlertMapper.java`
- Test: `backend/src/test/java/com/alertviewer/poller/AlertMapperTest.java`

**Interfaces:**
- Produces: `AlertState` (`ACTIVE`, `SUPPRESSED`, `RESOLVED`), `AlertRecord`, `AlertmanagerAlertDto`, `AlertMapper.toDomain(String sourceId, AlertmanagerAlertDto dto, Instant syncTime)`.

- [ ] **Step 1:** Написать `AlertMapperTest` на основе реального JSON от VictoriaMetrics/Alertmanager (`annotations.severity`, `status.state = suppressed/active`, `silencedBy`, `fingerprint`, `0001-01-01T00:00:00Z` -> `null`, fallback SHA-256 fingerprint).
- [ ] **Step 2:** Реализовать `AlertState`, `AlertRecord`, `AlertmanagerAlertDto`, `AlertMapper`.
- [ ] **Step 3:** Запустить `./gradlew test --tests com.alertviewer.poller.AlertMapperTest` -> PASS.
- [ ] **Step 4:** Закоммитить.

---

### Task 3: `AlertRepository` (UPSERT, reconcile, активные алерты, поиск по архиву, retention)

**Files:**
- Create: `backend/src/main/java/com/alertviewer/repository/AlertFilter.java`
- Create: `backend/src/main/java/com/alertviewer/repository/AlertPage.java`
- Create: `backend/src/main/java/com/alertviewer/repository/ActiveAlertsResult.java`
- Create: `backend/src/main/java/com/alertviewer/repository/AlertRepository.java`
- Test: `backend/src/test/java/com/alertviewer/repository/AlertRepositoryIntegrationTest.java`

**Interfaces:**
- Consumes: `AlertRecord`, `AlertState`.
- Produces: `AlertRepository` с методами `upsertBatch`, `resolveMissing`, `findActive`, `findArchive`, `findById`, `findStats`, `deleteResolvedOlderThan`.

- [ ] **Step 1:** Написать `AlertRepositoryIntegrationTest` (Testcontainers PostgreSQL 16):
  - идемпотентный `upsertBatch` по `(source_id, fingerprint, starts_at)`
  - `resolveMissing` переводит пропавшие алерты только указанного `sourceId` в `RESOLVED`
  - `findActive` фильтрует по `state`, `severity`, `env`, `q`, `label` и возвращает `countsBySeverity` и `countsByState`
  - `findArchive` фильтрует по датам `from`/`to`, `state`, `q`, `label` и пагинирует
  - `deleteResolvedOlderThan` удаляет только старые `RESOLVED`
- [ ] **Step 2:** Реализовать `AlertFilter`, `AlertPage`, `ActiveAlertsResult`, `AlertRepository` на `NamedParameterJdbcTemplate` + `ObjectMapper`.
- [ ] **Step 3:** Запустить `./gradlew test --tests com.alertviewer.repository.AlertRepositoryIntegrationTest` -> PASS.
- [ ] **Step 4:** Закоммитить.

---

### Task 4: Pull-поллер, транзакционная сверка, SSE-бродкастер и Retention Job

**Files:**
- Create: `backend/src/main/java/com/alertviewer/poller/SourceStatus.java`
- Create: `backend/src/main/java/com/alertviewer/poller/SourceStatusRegistry.java`
- Create: `backend/src/main/java/com/alertviewer/poller/AlertReconciliationService.java`
- Create: `backend/src/main/java/com/alertviewer/poller/AlertPollerService.java`
- Create: `backend/src/main/java/com/alertviewer/sse/AlertSseBroadcaster.java`
- Create: `backend/src/main/java/com/alertviewer/retention/ArchiveRetentionJob.java`
- Test: `backend/src/test/java/com/alertviewer/poller/AlertPollerIntegrationTest.java`

**Interfaces:**
- Consumes: `AppProperties`, `AlertMapper`, `AlertRepository`.
- Produces: `AlertPollerService.syncAll()`, `AlertPollerService.syncSource(String sourceId)`, `SourceStatusRegistry`, `AlertSseBroadcaster`.

- [ ] **Step 1:** Написать `AlertPollerIntegrationTest` (`MockWebServer` + Testcontainers):
  - успешный опрос `/api/v2/alerts` с `filter=...` сохраняет алерты и обновляет статус источника `OK`
  - при исчезновении алерта во втором ответе он переходит в `RESOLVED`
  - при HTTP 500 от источника статус источника становится `ERROR`, а открытые алерты НЕ резолвятся
- [ ] **Step 2:** Реализовать `SourceStatus`, `SourceStatusRegistry`, `AlertSseBroadcaster`, `AlertReconciliationService`, `AlertPollerService`, `ArchiveRetentionJob`.
- [ ] **Step 3:** Запустить `./gradlew test --tests com.alertviewer.poller.AlertPollerIntegrationTest` -> PASS.
- [ ] **Step 4:** Закоммитить.

---

### Task 5: REST & SSE API контроллеры и обработка ошибок

**Files:**
- Create: `backend/src/main/java/com/alertviewer/api/AlertController.java`
- Create: `backend/src/main/java/com/alertviewer/api/SourceController.java`
- Create: `backend/src/main/java/com/alertviewer/api/StatsController.java`
- Create: `backend/src/main/java/com/alertviewer/api/GlobalExceptionHandler.java`
- Test: `backend/src/test/java/com/alertviewer/api/AlertApiIntegrationTest.java`

**Interfaces:**
- Produces:
  - `GET /api/alerts/active`
  - `GET /api/alerts/archive`
  - `GET /api/alerts/{id}`
  - `GET /api/alerts/stream`
  - `GET /api/sources`, `POST /api/sources/{id}/sync`
  - `GET /api/stats`

- [ ] **Step 1:** Написать `AlertApiIntegrationTest` (`MockMvc` + Testcontainers): проверка всех эндпоинтов, `404` для несуществующего ID, `400` для невалидного `label` или дат, ручной `POST /api/sources/{id}/sync`.
- [ ] **Step 2:** Реализовать контроллеры и `GlobalExceptionHandler` (`ProblemDetail`).
- [ ] **Step 3:** Запустить полный прогон `./gradlew test` -> все тесты PASS.
- [ ] **Step 4:** Закоммитить.

---

### Task 6: Инициализация `frontend/` (Svelte 5, TypeScript, Vite, Tailwind CSS) и API/SSE слой

**Files:**
- Create: `frontend/package.json`
- Create: `frontend/tsconfig.json`
- Create: `frontend/vite.config.ts`
- Create: `frontend/index.html`
- Create: `frontend/src/app.css`
- Create: `frontend/src/lib/types.ts`
- Create: `frontend/src/lib/api.ts`
- Create: `frontend/src/lib/sse.svelte.ts`
- Create: `frontend/src/lib/format.ts`

**Interfaces:**
- Consumes: REST & SSE API из Task 5.
- Produces: типизированный клиент `api.ts`, реактивный `LiveStream` (`sse.svelte.ts`), форматирование длительностей и ссылок.

- [ ] **Step 1:** Инициализировать Vite + Svelte 5 + TypeScript + Tailwind CSS v4 + `lucide-svelte`.
- [ ] **Step 2:** Настроить `index.html` (Fira Sans & Fira Code, dark background `#020617`) и `app.css` по `design-system/alert-viewer/MASTER.md`.
- [ ] **Step 3:** Реализовать `types.ts`, `api.ts`, `sse.svelte.ts` (автореконнект + fallback polling), `format.ts`.
- [ ] **Step 4:** Проверить `npm run check` и `npm run build` -> PASS.
- [ ] **Step 5:** Закоммитить.

---

### Task 7: Split-UI на Svelte 5 (верх: Активные, низ: История, Drawer деталей)

**Files:**
- Create: `frontend/src/lib/components/HeaderBar.svelte`
- Create: `frontend/src/lib/components/ActiveAlertsPane.svelte`
- Create: `frontend/src/lib/components/ArchiveAlertsPane.svelte`
- Create: `frontend/src/lib/components/AlertDetailDrawer.svelte`
- Create: `frontend/src/lib/components/SeverityBadge.svelte`
- Create: `frontend/src/lib/components/StateBadge.svelte`
- Modify: `frontend/src/App.svelte`
- Create: `frontend/src/main.ts`

**Interfaces:**
- Consumes: `api.ts`, `sse.svelte.ts`, `format.ts`.

- [ ] **Step 1:** Реализовать `SeverityBadge`, `StateBadge`, `HeaderBar` (сводка по severity/state, статус источников + кнопка `Sync now`, индикатор SSE/Polling, кнопки выбора layout: Split 50/50 | Развернуть активные | Развернуть историю).
- [ ] **Step 2:** Реализовать `ActiveAlertsPane` (верхняя половина): фильтры `Active`/`Suppressed`/Все, `severity`, `env`, `sourceId`, `q`, `label=k:v`, группировка по `alertgroup`/`alertname`, живой счётчик длительности.
- [ ] **Step 3:** Реализовать `ArchiveAlertsPane` (нижняя половина): поиск `q`, пресеты времени (`1h`, `24h`, `7d`, `30d`) + `from`/`to`, `state`, `severity`, `env`, `label=k:v`, таблица с пагинацией.
- [ ] **Step 4:** Реализовать `AlertDetailDrawer` (кликабельные ссылки в `annotations`, `generatorURL`, `mailto`, `labels`, `silencedBy`, `fingerprint`, таймстемпы).
- [ ] **Step 5:** Собрать всё в `App.svelte` и прогнать `npm run check && npm run build` -> PASS.
- [ ] **Step 6:** Закоммитить.

---

### Task 8: Docker Compose, Nginx, документация (`README.md`, `README.ru.md`) и сквозная проверка

**Files:**
- Create: `backend/Dockerfile`
- Create: `frontend/Dockerfile`
- Create: `frontend/nginx.conf`
- Create: `docker-compose.yml`
- Create: `.gitignore`
- Create: `README.md`
- Create: `README.ru.md`

- [ ] **Step 1:** Написать `.gitignore`, `backend/Dockerfile` (multi-stage Gradle -> JRE 21 Alpine), `frontend/Dockerfile` (Node -> Nginx Alpine), `frontend/nginx.conf` (прокси `/api/` с отключённым буферингом для SSE), `docker-compose.yml`.
- [ ] **Step 2:** Написать `README.md` и `README.ru.md` с описанием конфигурации источников (`app.sources`), запуска в dev и Docker Compose.
- [ ] **Step 3:** Проверить `docker compose config` и сборку образов (`docker compose build`).
- [ ] **Step 4:** Прогнать финально `./gradlew test` и `npm run check && npm run build`, прибраться в `backend/build` / `target` если нужно.
- [ ] **Step 5:** Закоммитить.
