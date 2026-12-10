<script lang="ts">
  import { Activity, RefreshCw, Columns2, PanelTop, PanelBottom, AlertTriangle } from '@lucide/svelte';
  import type { SourceStatus, StatsResponse } from '../types';
  import type { ConnectionMode } from '../sse.svelte';
  import { formatDateTime } from '../format';

  export type LayoutMode = 'split' | 'active-only' | 'archive-only';

  interface Props {
    stats: StatsResponse | null;
    connectionMode: ConnectionMode;
    layoutMode: LayoutMode;
    selectedSourceId: string;
    syncing: boolean;
    onChangeSourceId: (sourceId: string) => void;
    onChangeLayout: (mode: LayoutMode) => void;
    onSyncAll: () => void;
  }

  let {
    stats,
    connectionMode,
    layoutMode,
    selectedSourceId,
    syncing,
    onChangeSourceId,
    onChangeLayout,
    onSyncAll
  }: Props = $props();

  const errorSources = $derived(
    (stats?.sources ?? []).filter((s: SourceStatus) => s.syncState === 'ERROR')
  );
  const lastSync = $derived.by(() => {
    const times = (stats?.sources ?? [])
      .map((s) => s.lastSyncAt)
      .filter((t): t is string => Boolean(t));
    if (times.length === 0) return null;
    return times.sort().at(-1) ?? null;
  });
</script>

<header
  class="flex flex-wrap items-center justify-between gap-3 border-b border-slate-800 bg-[#0F172A] px-4 py-2.5"
>
  <div class="flex items-center gap-4">
    <div class="flex items-center gap-2">
      <div class="flex h-8 w-8 items-center justify-center rounded-lg border border-emerald-500/30 bg-emerald-500/10 text-emerald-400">
        <Activity class="h-4 w-4" />
      </div>
      <div>
        <h1 class="text-sm font-semibold tracking-tight text-slate-100">Alert Viewer</h1>
        <p class="font-mono text-[11px] text-slate-400">vmalert / Alertmanager v2</p>
      </div>
    </div>

    <div class="hidden h-6 w-px bg-slate-800 sm:block"></div>

    {#if stats}
      <div class="flex flex-wrap items-center gap-2 text-xs" aria-live="polite">
        <span class="inline-flex items-center gap-1.5 rounded-md border border-red-500/30 bg-red-500/10 px-2 py-1 font-mono text-red-300">
          <span class="h-1.5 w-1.5 rounded-full bg-red-400"></span>
          Active: <strong>{stats.activeTotal}</strong>
        </span>
        <span class="inline-flex items-center gap-1.5 rounded-md border border-violet-500/30 bg-violet-500/10 px-2 py-1 font-mono text-violet-300">
          Suppressed: <strong>{stats.suppressedTotal}</strong>
        </span>
        <span class="inline-flex items-center gap-1.5 rounded-md border border-slate-700 bg-slate-800/70 px-2 py-1 font-mono text-slate-300">
          Архив: <strong>{stats.archiveTotal}</strong>
        </span>
      </div>
    {/if}
  </div>

  <div class="flex flex-wrap items-center gap-2">
    {#if stats && stats.sources.length > 0}
      <select
        value={selectedSourceId}
        onchange={(e) => onChangeSourceId(e.currentTarget.value)}
        aria-label="Выбор кластера / источника"
        class="cursor-pointer rounded-md border border-slate-700 bg-[#020617] px-2.5 py-1 font-mono text-xs text-slate-200 focus:border-emerald-500 focus:outline-none"
      >
        <option value="">Кластер: все ({stats.sources.filter((s) => s.enabled).length})</option>
        {#each stats.sources as src}
          <option value={src.id}>
            {src.name} [{src.syncState}]
          </option>
        {/each}
      </select>
    {/if}

    {#if errorSources.length > 0}
      <span
        class="inline-flex items-center gap-1 rounded-md border border-red-500/40 bg-red-500/15 px-2 py-1 text-xs text-red-300"
        title={errorSources.map((s) => `${s.name}: ${s.lastError}`).join('\n')}
      >
        <AlertTriangle class="h-3.5 w-3.5" />
        Ошибка опроса ({errorSources.length})
      </span>
    {/if}

    <div class="flex items-center gap-1.5 rounded-md border border-slate-800 bg-[#020617] px-2.5 py-1 font-mono text-[11px] text-slate-400">
      <span
        class="h-2 w-2 rounded-full {connectionMode === 'sse'
          ? 'bg-emerald-400'
          : connectionMode === 'polling'
            ? 'bg-amber-400'
            : 'bg-slate-500'}"
      ></span>
      <span>{connectionMode === 'sse' ? 'SSE Live' : connectionMode === 'polling' ? 'Polling' : 'Подключение...'}</span>
      {#if lastSync}
        <span class="text-slate-600">•</span>
        <span title="Время последнего опроса">{formatDateTime(lastSync)}</span>
      {/if}
    </div>

    <button
      type="button"
      onclick={onSyncAll}
      disabled={syncing}
      class="inline-flex cursor-pointer items-center gap-1.5 rounded-md border border-slate-700 bg-slate-800 px-2.5 py-1 text-xs font-medium text-slate-200 transition-colors hover:border-emerald-500/50 hover:bg-slate-700 disabled:cursor-not-allowed disabled:opacity-50"
      aria-label="Синхронизировать источники сейчас"
    >
      <RefreshCw class="h-3.5 w-3.5 {syncing ? 'animate-spin text-emerald-400' : ''}" />
      Sync now
    </button>

    <div class="flex items-center rounded-md border border-slate-800 bg-[#020617] p-0.5" role="group" aria-label="Режим отображения">
      <button
        type="button"
        onclick={() => onChangeLayout('split')}
        class="inline-flex cursor-pointer items-center gap-1 rounded px-2 py-1 text-xs transition-colors {layoutMode === 'split'
          ? 'bg-slate-800 text-emerald-400'
          : 'text-slate-400 hover:text-slate-200'}"
        title="Разделить экран (50/50)"
      >
        <Columns2 class="h-3.5 w-3.5 rotate-90" />
        Split
      </button>
      <button
        type="button"
        onclick={() => onChangeLayout('active-only')}
        class="inline-flex cursor-pointer items-center gap-1 rounded px-2 py-1 text-xs transition-colors {layoutMode === 'active-only'
          ? 'bg-slate-800 text-emerald-400'
          : 'text-slate-400 hover:text-slate-200'}"
        title="Только активные алерты"
      >
        <PanelTop class="h-3.5 w-3.5" />
        Активные
      </button>
      <button
        type="button"
        onclick={() => onChangeLayout('archive-only')}
        class="inline-flex cursor-pointer items-center gap-1 rounded px-2 py-1 text-xs transition-colors {layoutMode === 'archive-only'
          ? 'bg-slate-800 text-emerald-400'
          : 'text-slate-400 hover:text-slate-200'}"
        title="Только история"
      >
        <PanelBottom class="h-3.5 w-3.5" />
        История
      </button>
    </div>
  </div>
</header>
