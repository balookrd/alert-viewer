# Настраиваемый столбец Instance / Env

## Цель
Сделать столбец `Instance / Env` в таблицах активных и архивных алертов (а также бейдж в режиме группировки и поле `alert.env`) настраиваемым через конфигурацию — глобально в `app.instance-column` и с опциональным переопределением на уровне каждого источника в `app.sources[*].instance-column`.

## Конфигурация YAML
```yaml
app:
  instance-column:
    title: "Instance / Env"
    primary:
      - instance
      - host
      - pod
    secondary:
      - env
      - namespace
  sources:
    - id: kafka
      name: "Kafka Prod"
      base-url: http://vmalert:9093
      active: true
      silenced: true
      inhibited: true
      unprocessed: false
      filters: []
      enabled: true
      instance-column:
        title: "Broker / Cluster"
        primary: [instance, host]
        secondary: [kafka_cluster, env]
```

### Правила наследования (`per-source` → `global` → встроенные дефолты)
- Встроенные дефолты:
  - `title`: `"Instance / Env"`
  - `primary`: `["instance"]`
  - `secondary`: `["env"]`
- `title`: берётся первое непустое (non-blank) значение: `source.instanceColumn.title` → `app.instanceColumn.title` → `"Instance / Env"`.
- `primary` / `secondary`:
  - Если у источника поле равно `null` (не задано) — наследуется глобальное значение (если и оно `null` — встроенный дефолт).
  - Если явно задан пустой список `[]` — строка намеренно скрывается и не наследуется.
  - Пустые и пробельные элементы списка отбрасываются при нормализации.

## Синтаксис ключей (`InstanceColumnResolver`)
Для списка ключей возвращается первое непустое (trimmed) значение; если ничего не найдено — `null`.

- `labels.<key>` — значение из `labels.get(key)`
- `annotations.<key>` — значение из `annotations.get(key)`
- Служебные ключи алерта:
  - `sourceName` — `name` источника из конфига (fallback на `sourceId`)
  - `sourceId` — `id` источника
  - `alertGroup` — `alertGroup` (или `labels.get("alertgroup")`)
  - `severity` — `severity`
  - `alertName` — `alertName`
  - `env` — `labels.get("env")` (при вычислении на лету из `AlertRecord` — fallback на `alert.env()`)
- `<key>` без префикса — значение из `labels.get(key)`

## Поток данных
1. **Поллинг (`AlertMapper`)**: вычисляет `alert.env` с помощью `InstanceColumnResolver.resolveSecondary(...)`. Это обеспечивает работу выпадающего фильтра `Env`, `/api/stats` (`envs`) и бейджа окружения в `AlertDetailDrawer`.
2. **API (`AlertController`, `StatsController`, `SourceStatusRegistry`)**:
   - `/api/alerts/active`, `/api/alerts/archive`, `/api/alerts/{id}` возвращают API DTO (`AlertResponse` / `ActiveAlertsResponse` / `AlertPageResponse`) с вычисляемыми на лету полями `displayPrimary` и `displaySecondary`. Существующие архивные записи в PostgreSQL сразу отображаются по текущему конфигу без миграции БД.
   - `/api/stats` включает `instanceColumnTitle` (глобальный заголовок).
   - `SourceStatus` (`/api/sources` и `stats.sources`) включает `instanceColumnTitle` (эффективный заголовок источника).
3. **Frontend (`App.svelte`, `ActiveAlertsPane.svelte`, `ArchiveAlertsPane.svelte`)**:
   - Заголовок столбца `<th>` показывает `instanceColumnTitle` выбранного источника, либо глобальный `stats.instanceColumnTitle` при выборе «Все источники».
   - Ячейка таблицы рендерит `alert.displayPrimary` (верхняя строка) и `alert.displaySecondary` (нижняя строка).
   - Режим группировки в `ActiveAlertsPane` выводит `alert.displayPrimary` вместо `alert.labels.instance`.
