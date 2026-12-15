<script lang="ts">
  import { Activity, RefreshCw, Columns2, PanelTop, PanelBottom, AlertTriangle, Sun, Moon } from '@lucide/svelte';
  import type { SourceStatus, StatsResponse } from '../types';
  import type { ConnectionMode } from '../sse.svelte';
  import { formatDateTime } from '../format';

  export type LayoutMode = 'split' | 'active-only' | 'archive-only';
  export type ThemeMode = 'dark' | 'light';

  interface Props {
    stats: StatsResponse | null;
    connectionMode: ConnectionMode;
    layoutMode: LayoutMode;
    theme: ThemeMode;
    selectedSourceId: string;
    syncing: boolean;
    onChangeSourceId: (sourceId: string) => void;
    onChangeLayout: (mode: LayoutMode) => void;
    onToggleTheme: () => void;
    onSyncAll: () => void;
  }

  let {
    stats,
    connectionMode,
    layoutMode,
    theme,
    selectedSourceId,
    syncing,
    onChangeSourceId,
    onChangeLayout,
    onToggleTheme,
    onSyncAll
  }: Props = $props();

  const historyEnabled = $derived(stats?.historyEnabled ?? false);
  const enabledSources = $derived(
    (stats?.sources ?? []).filter((s: SourceStatus) => s.enabled)
  );
  const errorSources = $derived(
    enabledSources.filter((s: SourceStatus) => s.syncState === 'ERROR')
  );
  const lastSync = $derived.by(() => {
    const times = enabledSources
      .map((s) => s.lastSyncAt)
      .filter((t): t is string => Boolean(t));
    if (times.length === 0) return null;
    return times.sort().at(-1) ?? null;
  });

  function formatSourceTooltip(src: SourceStatus): string {
    const urls = src.baseUrls && src.baseUrls.length > 0 ? src.baseUrls : [src.baseUrl];
    if (urls.length <= 1) {
      return src.baseUrl;
    }
    return `Активный хост: ${src.baseUrl}\nХосты (${urls.length}):\n${urls.join('\n')}`;
  }

  const selectedSourceTooltip = $derived.by(() => {
    if (!selectedSourceId) {
      return enabledSources.map((s) => `${s.name}: ${s.baseUrl}`).join('\n');
    }
    const found = enabledSources.find((s) => s.id === selectedSourceId);
    return found ? formatSourceTooltip(found) : '';
  });
</script>

<header
  class="flex flex-wrap items-center justify-between gap-3 border-b border-slate-200 bg-white px-4 py-2.5 dark:border-slate-800 dark:bg-[#0F172A]"
>
  <div class="flex items-center gap-4">
    <div class="flex items-center gap-2">
      <div class="flex h-8 w-8 items-center justify-center rounded-lg border border-emerald-500/30 bg-emerald-500/10 text-emerald-600 dark:text-emerald-400">
        <Activity class="h-4 w-4" />
      </div>
      <div>
        <h1 class="text-sm font-semibold tracking-tight text-slate-900 dark:text-slate-100">Alert Viewer</h1>
        <p class="font-mono text-[11px] text-slate-500 dark:text-slate-400">vmalert / Alertmanager v2</p>
      </div>
    </div>

    <div class="hidden h-6 w-px bg-slate-200 sm:block dark:bg-slate-800"></div>

    {#if stats}
      <div class="flex flex-wrap items-center gap-2 text-xs" aria-live="polite">
        <span class="inline-flex items-center gap-1.5 rounded-md border border-red-200 bg-red-50 px-2 py-1 font-mono text-red-700 dark:border-red-500/30 dark:bg-red-500/10 dark:text-red-300">
          <span class="h-1.5 w-1.5 rounded-full bg-red-500 dark:bg-red-400"></span>
          Active: <strong>{stats.activeTotal}</strong>
        </span>
        <span class="inline-flex items-center gap-1.5 rounded-md border border-violet-200 bg-violet-50 px-2 py-1 font-mono text-violet-700 dark:border-violet-500/30 dark:bg-violet-500/10 dark:text-violet-300">
          Suppressed: <strong>{stats.suppressedTotal}</strong>
        </span>
        {#if stats.historyEnabled}
          <span class="inline-flex items-center gap-1.5 rounded-md border border-slate-200 bg-slate-100 px-2 py-1 font-mono text-slate-700 dark:border-slate-700 dark:bg-slate-800/70 dark:text-slate-300">
            Архив: <strong>{stats.archiveTotal}</strong>
          </span>
        {:else}
          <span
            class="inline-flex items-center gap-1.5 rounded-md border border-emerald-200 bg-emerald-50 px-2 py-1 font-mono text-emerald-700 dark:border-emerald-500/30 dark:bg-emerald-500/10 dark:text-emerald-300"
            title="Режим без базы данных: хранение только в памяти"
          >
            Без БД
          </span>
        {/if}
      </div>
    {/if}
  </div>

  <div class="flex flex-wrap items-center gap-2">
    {#if enabledSources.length > 1}
      <select
        value={selectedSourceId}
        onchange={(e) => onChangeSourceId(e.currentTarget.value)}
        aria-label="Выбор кластера / источника"
        title={selectedSourceTooltip}
        class="cursor-pointer rounded-md border border-slate-300 bg-slate-50 px-2.5 py-1 font-mono text-xs text-slate-800 focus:border-emerald-500 focus:outline-none dark:border-slate-700 dark:bg-[#020617] dark:text-slate-200"
      >
        <option value="">Кластер: все ({enabledSources.length})</option>
        {#each enabledSources as src}
          <option value={src.id} title={formatSourceTooltip(src)}>
            {src.name} [{src.syncState}]
          </option>
        {/each}
      </select>
    {:else if enabledSources.length === 1}
      <span
        class="inline-flex items-center gap-1.5 rounded-md border border-slate-200 bg-slate-50 px-2.5 py-1 font-mono text-xs text-slate-700 dark:border-slate-700 dark:bg-[#020617] dark:text-slate-300"
        title={formatSourceTooltip(enabledSources[0])}
      >
        {enabledSources[0].name}
        <span class="text-slate-400 dark:text-slate-500">[{enabledSources[0].syncState}]</span>
      </span>
    {/if}

    {#if errorSources.length > 0}
      <span
        class="inline-flex items-center gap-1 rounded-md border border-red-200 bg-red-50 px-2 py-1 text-xs text-red-700 dark:border-red-500/40 dark:bg-red-500/15 dark:text-red-300"
        title={errorSources.map((s) => `${s.name}: ${s.lastError}`).join('\n')}
      >
        <AlertTriangle class="h-3.5 w-3.5" />
        Ошибка опроса ({errorSources.length})
      </span>
    {/if}

    <div class="flex items-center gap-1.5 rounded-md border border-slate-200 bg-slate-50 px-2.5 py-1 font-mono text-[11px] text-slate-600 dark:border-slate-800 dark:bg-[#020617] dark:text-slate-400">
      <span
        class="h-2 w-2 rounded-full {connectionMode === 'sse'
          ? 'bg-emerald-500 dark:bg-emerald-400'
          : connectionMode === 'polling'
            ? 'bg-amber-500 dark:bg-amber-400'
            : 'bg-slate-400 dark:bg-slate-500'}"
      ></span>
      <span>{connectionMode === 'sse' ? 'SSE Live' : connectionMode === 'polling' ? 'Polling' : 'Подключение...'}</span>
      {#if lastSync}
        <span class="text-slate-300 dark:text-slate-600">•</span>
        <span title="Время последнего опроса">{formatDateTime(lastSync)}</span>
      {/if}
    </div>

    <button
      type="button"
      onclick={onSyncAll}
      disabled={syncing}
      class="inline-flex cursor-pointer items-center gap-1.5 rounded-md border border-slate-300 bg-slate-100 px-2.5 py-1 text-xs font-medium text-slate-800 transition-colors hover:border-emerald-500/50 hover:bg-slate-200 disabled:cursor-not-allowed disabled:opacity-50 dark:border-slate-700 dark:bg-slate-800 dark:text-slate-200 dark:hover:bg-slate-700"
      aria-label="Синхронизировать источники сейчас"
    >
      <RefreshCw class="h-3.5 w-3.5 {syncing ? 'animate-spin text-emerald-500 dark:text-emerald-400' : ''}" />
      Sync now
    </button>

    {#if historyEnabled}
      <div class="flex items-center rounded-md border border-slate-200 bg-slate-100 p-0.5 dark:border-slate-800 dark:bg-[#020617]" role="group" aria-label="Режим отображения">
        <button
          type="button"
          onclick={() => onChangeLayout('split')}
          class="inline-flex cursor-pointer items-center gap-1 rounded px-2 py-1 text-xs transition-colors {layoutMode === 'split'
            ? 'bg-white text-emerald-600 shadow-xs dark:bg-slate-800 dark:text-emerald-400'
            : 'text-slate-600 hover:text-slate-900 dark:text-slate-400 dark:hover:text-slate-200'}"
          title="Разделить экран (50/50)"
        >
          <Columns2 class="h-3.5 w-3.5 rotate-90" />
          Split
        </button>
        <button
          type="button"
          onclick={() => onChangeLayout('active-only')}
          class="inline-flex cursor-pointer items-center gap-1 rounded px-2 py-1 text-xs transition-colors {layoutMode === 'active-only'
            ? 'bg-white text-emerald-600 shadow-xs dark:bg-slate-800 dark:text-emerald-400'
            : 'text-slate-600 hover:text-slate-900 dark:text-slate-400 dark:hover:text-slate-200'}"
          title="Только активные алерты"
        >
          <PanelTop class="h-3.5 w-3.5" />
          Активные
        </button>
        <button
          type="button"
          onclick={() => onChangeLayout('archive-only')}
          class="inline-flex cursor-pointer items-center gap-1 rounded px-2 py-1 text-xs transition-colors {layoutMode === 'archive-only'
            ? 'bg-white text-emerald-600 shadow-xs dark:bg-slate-800 dark:text-emerald-400'
            : 'text-slate-600 hover:text-slate-900 dark:text-slate-400 dark:hover:text-slate-200'}"
          title="Только история"
        >
          <PanelBottom class="h-3.5 w-3.5" />
          История
        </button>
      </div>
    {/if}

    <button
      type="button"
      onclick={onToggleTheme}
      class="inline-flex cursor-pointer items-center justify-center rounded-md border border-slate-300 bg-slate-100 p-1.5 text-slate-700 transition-colors hover:border-emerald-500/50 hover:bg-slate-200 dark:border-slate-700 dark:bg-slate-800 dark:text-slate-200 dark:hover:bg-slate-700"
      aria-label={theme === 'dark' ? 'Включить светлую тему' : 'Включить тёмную тему'}
      title={theme === 'dark' ? 'Светлая тема' : 'Тёмная тема'}
    >
      {#if theme === 'dark'}
        <Sun class="h-3.5 w-3.5 text-amber-300" />
      {:else}
        <Moon class="h-3.5 w-3.5 text-slate-700" />
      {/if}
    </button>
  </div>
</header>
