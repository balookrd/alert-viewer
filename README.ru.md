# Alert Viewer

Веб-приложение для периодического опроса алертов из VictoriaMetrics / Alertmanager (`/api/v2/alerts`), хранения инцидентов в PostgreSQL (или работы в stateless-режиме в памяти) и просмотра активных алертов и архива.

[English version](README.md)

## Архитектура

- **Backend (`backend/`)**: Java 21, Spring Boot 3.5, Flyway, PostgreSQL 19 (`JSONB` + `GIN` + `tsvector`), pull-поллер `/api/v2/alerts`, SSE-поток (`/api/alerts/stream`), фоновая очистка архива (retention). Поддерживает режим без базы данных (`STORAGE_MODE=memory`), в котором отключаются автоконфигурации JDBC/Flyway, а в памяти хранится только текущий снимок активных алертов.
- **Frontend (`frontend/`)**: Svelte 5, TypeScript, Vite, Tailwind CSS. Верхняя половина экрана — активные и `suppressed` алерты с живой длительностью; нижняя половина — поиск по архиву; боковая панель деталей — `labels`, `annotations`, `silencedBy` и ссылка `generatorURL`. При `historyEnabled = false` (режим `memory`) панель истории и переключатель раскладки скрываются, а активные алерты занимают весь экран.

## Быстрый запуск (Docker Compose)

### С PostgreSQL (по умолчанию, с историей)

```bash
docker compose up --build
```

### Без базы данных (stateless, только активные алерты)

```bash
docker compose -f docker-compose.stateless.yml up --build
```

### Из готового релизного JAR (без локальной сборки Gradle/Node)

```bash
./scripts/download-release.sh          # последний релиз (либо nightly, если стабильных ещё нет)
# или: ./scripts/download-release.sh nightly

# Без БД (в памяти, только активные алерты):
docker compose -f docker-compose.release.yml up -d

# С PostgreSQL (полный режим с историей и архивом):
docker compose -f docker-compose.release.yml -f docker-compose.release.pg.yml up -d
```

- UI и API: http://localhost:8080

## Деплой в Kubernetes (Helm Chart)

Готовый Helm-чарт находится в каталоге [`charts/alert-viewer`](charts/alert-viewer/Chart.yaml) (создаёт `ConfigMap`, `Deployment`, `Service`, `Ingress` и опциональный `Secret` в режиме `postgres`):

```bash
# Без БД (режим memory по умолчанию)
helm upgrade --install alert-viewer ./charts/alert-viewer \
  -n spnp-kafka--prod-monitoring --create-namespace \
  -f my-values.yaml

# С внешним PostgreSQL
helm upgrade --install alert-viewer ./charts/alert-viewer \
  -n spnp-kafka--prod-monitoring \
  --set app.storageMode=postgres \
  --set app.retention.enabled=true \
  --set app.postgres.url=jdbc:postgresql://postgres:5432/alert_viewer \
  --set app.postgres.existingSecret=alert-viewer-db
```

Все параметры описаны в [`charts/alert-viewer/values.yaml`](charts/alert-viewer/values.yaml) (`image`, `imagePullSecrets`, `ingress`, `config.sources`, `app.storageMode`, `resources`, `probes`).

## Внешняя конфигурация источников (`config/sources.yml`)

Источники алертов вынесены из образа бэкенда во внешний файл [`config/sources.yml`](config/sources.yml) и монтируются в контейнер через `SPRING_CONFIG_ADDITIONAL_LOCATION=optional:file:/config/sources.yml`. Можно подставить любой свой файл через `SOURCES_CONFIG`:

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

Для каждого источника можно указать как одиночный `base-url`, так и список HA-реплик через `base-urls`. При нескольких хостах поллер работает в режиме sticky failover: остаётся на последнем ответившем хосте и переключается на следующую реплику только при отказе текущей. Источники с одинаковым списком хостов разделяют sticky-состояние, чтобы не ловить повторные таймауты.

После редактирования `config/sources.yml` достаточно перезапустить контейнер (`docker compose restart backend`) без пересборки образа.

Для локального деплоя без попадания реальных адресов в git используйте `config/sources.local.yml` и `.env` (`SOURCES_CONFIG=./config/sources.local.yml`) — оба файла добавлены в `.gitignore`.

### Настройка столбца `Instance / Env`

Заголовок столбца и источники данных для верхней (`primary`) и нижней (`secondary`) строк настраиваются глобально в `app.instance-column` и/или индивидуально для каждого источника в `app.sources[*].instance-column`:

```yaml
app:
  instance-column:
    title: "Instance / Env"        # по умолчанию: "Instance / Env"
    primary: [instance, host, pod] # по умолчанию: [instance]
    secondary: [env, namespace]    # по умолчанию: [env]
  sources:
    - id: kafka
      name: "Kafka Prod"
      base-url: http://vmalert-1.example.internal:9093
      active: true
      enabled: true
      instance-column:
        title: "Broker / Cluster"  # переопределяет только указанные поля
        secondary: [kafka_cluster, env]
```

- **Порядок fallback:** ключи в `primary` и `secondary` проверяются по порядку — берётся первое непустое значение.
- **Поддерживаемые ключи:** `<label>` или `labels.<key>` (из лейблов алерта), `annotations.<key>` (из аннотаций), а также служебные поля `sourceName`, `sourceId`, `alertGroup`, `severity`, `alertName`, `env`.
- **Наследование:** неуказанные поля у источника наследуются от `app.instance-column` (а далее — от встроенных дефолтов). Явно заданный пустой список `[]` скрывает строку, не наследуя глобальный список.
- **Область действия:** `primary` используется и для бейджа в режиме группировки; `secondary` также подтягивается в поле `alert.env` при поллинге (влияет на выпадающий фильтр `Env` и бейдж в панели деталей). При старте в режиме PostgreSQL сохранённые значения `env` у существующих активных и архивных записей автоматически пересчитываются по текущему `secondary`, а значения столбца в таблицах вычисляются на лету.

## Локальная разработка

```bash
# 1a. Полный режим с PostgreSQL
docker compose up -d postgres
cd backend && SPRING_CONFIG_ADDITIONAL_LOCATION=optional:file:../config/sources.yml ./gradlew bootRun

# 1b. Режим без БД (только в памяти)
cd backend && STORAGE_MODE=memory SPRING_CONFIG_ADDITIONAL_LOCATION=optional:file:../config/sources.yml ./gradlew bootRun

# 2. Запуск фронтенда
cd frontend && npm install && npm run dev
```

## Тесты

```bash
cd backend && ./gradlew test
cd frontend && npm run check && npm run build
```
