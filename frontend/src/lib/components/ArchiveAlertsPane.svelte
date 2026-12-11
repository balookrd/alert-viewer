<script lang="ts">
  import { History, Search, ChevronLeft, ChevronRight, X } from '@lucide/svelte';
  import type { AlertPage, AlertRecord, AlertState } from '../types';
  import { formatDateTime, formatDuration } from '../format';
  import SeverityBadge from './SeverityBadge.svelte';
  import StateBadge from './StateBadge.svelte';

  export type TimePreset = '1h' | '24h' | '7d' | '30d' | 'all';

  interface Props {
    pageData: AlertPage | null;
    loading: boolean;
    error: string | null;
    envs: string[];
    selectedState: '' | AlertState;
    selectedSeverity: string;
    selectedEnv: string;
    timePreset: TimePreset;
    searchQuery: string;
    labelFilters: string[];
    onChangeState: (v: '' | AlertState) => void;
    onChangeSeverity: (v: string) => void;
    onChangeEnv: (v: string) => void;
    onChangeTimePreset: (v: TimePreset) => void;
    onChangeSearch: (v: string) => void;
    onRemoveLabel: (label: string) => void;
    onAddLabel: (label: string) => void;
    onChangePage: (page: number) => void;
    onSelectAlert: (alert: AlertRecord) => void;
  }

  let {
    pageData,
    loading,
    error,
    envs,
    selectedState,
    selectedSeverity,
    selectedEnv,
    timePreset,
    searchQuery,
    labelFilters,
    onChangeState,
    onChangeSeverity,
    onChangeEnv,
    onChangeTimePreset,
    onChangeSearch,
    onRemoveLabel,
    onAddLabel,
    onChangePage,
    onSelectAlert
  }: Props = $props();

  let labelInput = $state('');

  function submitLabelFilter(e: SubmitEvent) {
    e.preventDefault();
    const trimmed = labelInput.trim();
    if (trimmed && (trimmed.includes('=') || trimmed.includes(':'))) {
      onAddLabel(trimmed);
      labelInput = '';
    }
  }
</script>

<section class="flex min-h-0 flex-1 flex-col bg-slate-50 dark:bg-[#020617]" aria-label="История алертов">
  <div class="flex flex-wrap items-center justify-between gap-2 border-b border-slate-200 bg-white/80 px-4 py-2 dark:border-slate-800/80 dark:bg-[#0F172A]/70">
    <div class="flex items-center gap-2">
      <History class="h-4 w-4 text-emerald-600 dark:text-emerald-400" />
      <h2 class="text-xs font-semibold uppercase tracking-wider text-slate-800 dark:text-slate-200">
        История ({pageData?.totalElements ?? 0})
      </h2>
    </div>

    <div class="flex flex-wrap items-center gap-2">
      <div class="relative">
        <Search class="pointer-events-none absolute top-1/2 left-2.5 h-3.5 w-3.5 -translate-y-1/2 text-slate-400 dark:text-slate-500" />
        <input
          type="text"
          value={searchQuery}
          oninput={(e) => onChangeSearch(e.currentTarget.value)}
          placeholder="Поиск по архиву..."
          class="w-48 rounded-md border border-slate-300 bg-white py-1 pr-2.5 pl-8 text-xs text-slate-900 placeholder:text-slate-400 focus:border-emerald-500 focus:outline-none sm:w-56 dark:border-slate-700 dark:bg-[#020617] dark:text-slate-100 dark:placeholder:text-slate-500"
        />
      </div>

      <div class="flex items-center rounded-md border border-slate-300 bg-slate-100 p-0.5 text-[11px] dark:border-slate-700 dark:bg-[#020617]" role="group" aria-label="Период истории">
        {#each [
          { id: '1h', label: '1ч' },
          { id: '24h', label: '24ч' },
          { id: '7d', label: '7д' },
          { id: '30d', label: '30д' },
          { id: 'all', label: 'Всё' }
        ] as preset}
          <button
            type="button"
            onclick={() => onChangeTimePreset(preset.id as TimePreset)}
            class="cursor-pointer rounded px-2 py-0.5 font-mono transition-colors {timePreset === preset.id
              ? 'bg-white text-emerald-600 shadow-xs dark:bg-slate-800 dark:text-emerald-400'
              : 'text-slate-600 hover:text-slate-900 dark:text-slate-400 dark:hover:text-slate-200'}"
          >
            {preset.label}
          </button>
        {/each}
      </div>

      <select
        value={selectedState}
        onchange={(e) => onChangeState(e.currentTarget.value as '' | AlertState)}
        aria-label="Статус в архиве"
        class="cursor-pointer rounded-md border border-slate-300 bg-white px-2 py-1 text-xs text-slate-800 focus:border-emerald-500 focus:outline-none dark:border-slate-700 dark:bg-[#020617] dark:text-slate-200"
      >
        <option value="">Статус: все</option>
        <option value="RESOLVED">RESOLVED</option>
        <option value="ACTIVE">ACTIVE</option>
        <option value="SUPPRESSED">SUPPRESSED</option>
      </select>

      <select
        value={selectedSeverity}
        onchange={(e) => onChangeSeverity(e.currentTarget.value)}
        aria-label="Severity в архиве"
        class="cursor-pointer rounded-md border border-slate-300 bg-white px-2 py-1 text-xs text-slate-800 focus:border-emerald-500 focus:outline-none dark:border-slate-700 dark:bg-[#020617] dark:text-slate-200"
      >
        <option value="">Severity: все</option>
        <option value="critical">critical</option>
        <option value="warning">warning</option>
        <option value="info">info</option>
      </select>

      {#if envs.length > 0}
        <select
          value={selectedEnv}
          onchange={(e) => onChangeEnv(e.currentTarget.value)}
          aria-label="Env в архиве"
          class="cursor-pointer rounded-md border border-slate-300 bg-white px-2 py-1 text-xs text-slate-800 focus:border-emerald-500 focus:outline-none dark:border-slate-700 dark:bg-[#020617] dark:text-slate-200"
        >
          <option value="">Env: все</option>
          {#each envs as env}
            <option value={env}>{env}</option>
          {/each}
        </select>
      {/if}

      <form onsubmit={submitLabelFilter} class="flex items-center">
        <input
          type="text"
          bind:value={labelInput}
          placeholder="label: key=value"
          class="w-32 rounded-md border border-slate-300 bg-white px-2 py-1 font-mono text-[11px] text-slate-800 placeholder:text-slate-400 focus:border-emerald-500 focus:outline-none dark:border-slate-700 dark:bg-[#020617] dark:text-slate-200 dark:placeholder:text-slate-500"
        />
      </form>
    </div>
  </div>

  {#if labelFilters.length > 0}
    <div class="flex flex-wrap items-center gap-1.5 border-b border-slate-200 bg-slate-100/70 px-4 py-1.5 dark:border-slate-800/60 dark:bg-[#0F172A]/40">
      <span class="text-[11px] text-slate-500 dark:text-slate-400">Метки:</span>
      {#each labelFilters as lbl}
        <button
          type="button"
          onclick={() => onRemoveLabel(lbl)}
          class="inline-flex cursor-pointer items-center gap-1 rounded border border-emerald-500/30 bg-emerald-500/10 px-2 py-0.5 font-mono text-[11px] text-emerald-700 hover:bg-emerald-500/20 dark:text-emerald-300"
        >
          {lbl}
          <X class="h-3 w-3" />
        </button>
      {/each}
    </div>
  {/if}

  <div class="min-h-0 flex-1 overflow-auto">
    {#if error}
      <div class="m-4 rounded-lg border border-red-200 bg-red-50 px-4 py-3 text-xs text-red-700 dark:border-red-500/40 dark:bg-red-500/10 dark:text-red-300">
        Ошибка загрузки истории: {error}
      </div>
    {:else if loading && (!pageData || pageData.items.length === 0)}
      <div class="flex h-full items-center justify-center text-xs text-slate-500 dark:text-slate-400">Загрузка истории...</div>
    {:else if !pageData || pageData.items.length === 0}
      <div class="flex h-full items-center justify-center text-xs text-slate-500">
        Записи в архиве не найдены
      </div>
    {:else}
      <table class="w-full border-collapse text-left text-xs">
        <thead class="sticky top-0 z-10 border-b border-slate-200 bg-slate-100 text-[11px] uppercase tracking-wider text-slate-500 dark:border-slate-800 dark:bg-[#0F172A] dark:text-slate-400">
          <tr>
            <th class="px-3 py-2 font-medium">Severity</th>
            <th class="px-3 py-2 font-medium">Статус</th>
            <th class="px-3 py-2 font-medium">Алерт / Summary</th>
            <th class="px-3 py-2 font-medium">Instance / Env</th>
            <th class="px-3 py-2 text-right font-medium">Начало</th>
            <th class="px-3 py-2 text-right font-medium">Резолв</th>
            <th class="px-3 py-2 text-right font-medium">Длительность</th>
          </tr>
        </thead>
        <tbody class="divide-y divide-slate-200/80 dark:divide-slate-800/60">
          {#each pageData.items as alert (alert.id)}
            <tr
              onclick={() => onSelectAlert(alert)}
              class="cursor-pointer transition-colors hover:bg-slate-100 dark:hover:bg-slate-800/50"
            >
              <td class="whitespace-nowrap px-3 py-2 align-top">
                <SeverityBadge severity={alert.severity} />
              </td>
              <td class="whitespace-nowrap px-3 py-2 align-top">
                <StateBadge state={alert.state} silencedCount={alert.silencedBy.length} />
              </td>
              <td class="max-w-md px-3 py-2 align-top">
                <div class="font-medium text-slate-900 dark:text-slate-100">{alert.alertName}</div>
                {#if alert.annotations.summary}
                  <div class="mt-0.5 line-clamp-1 text-slate-600 dark:text-slate-400">{alert.annotations.summary}</div>
                {/if}
              </td>
              <td class="whitespace-nowrap px-3 py-2 align-top font-mono text-[11px]">
                {#if alert.labels.instance}
                  <div class="text-slate-800 dark:text-slate-200">{alert.labels.instance}</div>
                {/if}
                {#if alert.env}
                  <div class="text-slate-500">{alert.env}</div>
                {/if}
              </td>
              <td class="whitespace-nowrap px-3 py-2 text-right align-top font-mono text-[11px] text-slate-500 dark:text-slate-400">
                {formatDateTime(alert.startsAt)}
              </td>
              <td class="whitespace-nowrap px-3 py-2 text-right align-top font-mono text-[11px] text-slate-500 dark:text-slate-400">
                {formatDateTime(alert.resolvedAt)}
              </td>
              <td class="whitespace-nowrap px-3 py-2 text-right align-top font-mono text-[11px] text-slate-700 dark:text-slate-300">
                {formatDuration(alert.startsAt, alert.resolvedAt)}
              </td>
            </tr>
          {/each}
        </tbody>
      </table>
    {/if}
  </div>

  {#if pageData && pageData.totalPages > 1}
    <div class="flex items-center justify-between border-t border-slate-200 bg-white/80 px-4 py-1.5 text-xs text-slate-500 dark:border-slate-800 dark:bg-[#0F172A]/80 dark:text-slate-400">
      <span class="font-mono text-[11px]">
        Страница {pageData.page + 1} из {pageData.totalPages} (всего {pageData.totalElements})
      </span>
      <div class="flex items-center gap-1.5">
        <button
          type="button"
          disabled={pageData.page <= 0}
          onclick={() => onChangePage(pageData.page - 1)}
          class="inline-flex cursor-pointer items-center gap-1 rounded border border-slate-300 bg-white px-2 py-1 text-[11px] text-slate-700 hover:bg-slate-100 disabled:cursor-not-allowed disabled:opacity-40 dark:border-slate-700 dark:bg-[#020617] dark:text-slate-200 dark:hover:bg-slate-800"
        >
          <ChevronLeft class="h-3.5 w-3.5" />
          Назад
        </button>
        <button
          type="button"
          disabled={pageData.page + 1 >= pageData.totalPages}
          onclick={() => onChangePage(pageData.page + 1)}
          class="inline-flex cursor-pointer items-center gap-1 rounded border border-slate-300 bg-white px-2 py-1 text-[11px] text-slate-700 hover:bg-slate-100 disabled:cursor-not-allowed disabled:opacity-40 dark:border-slate-700 dark:bg-[#020617] dark:text-slate-200 dark:hover:bg-slate-800"
        >
          Вперёд
          <ChevronRight class="h-3.5 w-3.5" />
        </button>
      </div>
    </div>
  {/if}
</section>
