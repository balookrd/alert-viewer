<script lang="ts">
  import { Search, Layers, X, Flame } from '@lucide/svelte';
  import type { AlertRecord, AlertState } from '../types';
  import { formatDateTime, formatDuration } from '../format';
  import SeverityBadge from './SeverityBadge.svelte';
  import StateBadge from './StateBadge.svelte';

  interface Props {
    items: AlertRecord[];
    loading: boolean;
    error: string | null;
    envs: string[];
    instanceColumnTitle: string;
    selectedStateFilter: 'OPEN' | AlertState;
    selectedSeverity: string;
    selectedEnv: string;
    searchQuery: string;
    labelFilters: string[];
    onChangeStateFilter: (v: 'OPEN' | AlertState) => void;
    onChangeSeverity: (v: string) => void;
    onChangeEnv: (v: string) => void;
    onChangeSearch: (v: string) => void;
    onRemoveLabel: (label: string) => void;
    onAddLabel: (label: string) => void;
    onSelectAlert: (alert: AlertRecord) => void;
  }

  let {
    items,
    loading,
    error,
    envs,
    instanceColumnTitle,
    selectedStateFilter,
    selectedSeverity,
    selectedEnv,
    searchQuery,
    labelFilters,
    onChangeStateFilter,
    onChangeSeverity,
    onChangeEnv,
    onChangeSearch,
    onRemoveLabel,
    onAddLabel,
    onSelectAlert
  }: Props = $props();

  let groupByAlertGroup = $state(false);
  let labelInput = $state('');
  let nowMs = $state(Date.now());

  $effect(() => {
    const timer = setInterval(() => {
      nowMs = Date.now();
    }, 1000);
    return () => clearInterval(timer);
  });

  const groupedItems = $derived.by(() => {
    const groups = new Map<string, AlertRecord[]>();
    for (const item of items) {
      const key = item.alertGroup || item.alertName || 'Без группы';
      const list = groups.get(key) ?? [];
      list.push(item);
      groups.set(key, list);
    }
    return Array.from(groups.entries());
  });

  function submitLabelFilter(e: SubmitEvent) {
    e.preventDefault();
    const trimmed = labelInput.trim();
    if (trimmed && (trimmed.includes('=') || trimmed.includes(':'))) {
      onAddLabel(trimmed);
      labelInput = '';
    }
  }
</script>

<section class="flex min-h-0 flex-1 flex-col border-b border-slate-200 bg-slate-50 dark:border-slate-800 dark:bg-[#020617]" aria-label="Активные алерты">
  <div class="flex flex-wrap items-center justify-between gap-2 border-b border-slate-200 bg-white/80 px-4 py-2 dark:border-slate-800/80 dark:bg-[#0F172A]/70">
    <div class="flex items-center gap-2">
      <Flame class="h-4 w-4 text-red-500 dark:text-red-400" />
      <h2 class="text-xs font-semibold uppercase tracking-wider text-slate-800 dark:text-slate-200">
        Активные алерты ({items.length})
      </h2>
    </div>

    <div class="flex flex-wrap items-center gap-2">
      <div class="relative">
        <Search class="pointer-events-none absolute top-1/2 left-2.5 h-3.5 w-3.5 -translate-y-1/2 text-slate-400 dark:text-slate-500" />
        <input
          type="text"
          value={searchQuery}
          oninput={(e) => onChangeSearch(e.currentTarget.value)}
          placeholder="Поиск / host:..."
          title="Поиск по имени, summary, env и хосту. Для фильтра только по хосту используйте host:... или instance:..."
          class="w-48 rounded-md border border-slate-300 bg-white py-1 pr-2.5 pl-8 text-xs text-slate-900 placeholder:text-slate-400 focus:border-emerald-500 focus:outline-none sm:w-56 dark:border-slate-700 dark:bg-[#020617] dark:text-slate-100 dark:placeholder:text-slate-500"
        />
      </div>

      <div class="flex items-center rounded-md border border-slate-300 bg-slate-100 p-0.5 text-[11px] dark:border-slate-700 dark:bg-[#020617]">
        {#each [
          { id: 'OPEN', label: 'Все' },
          { id: 'ACTIVE', label: 'Active' },
          { id: 'SUPPRESSED', label: 'Suppressed' }
        ] as opt}
          <button
            type="button"
            onclick={() => onChangeStateFilter(opt.id as 'OPEN' | AlertState)}
            class="cursor-pointer rounded px-2 py-0.5 transition-colors {selectedStateFilter === opt.id
              ? 'bg-white text-emerald-600 shadow-xs dark:bg-slate-800 dark:text-emerald-400'
              : 'text-slate-600 hover:text-slate-900 dark:text-slate-400 dark:hover:text-slate-200'}"
          >
            {opt.label}
          </button>
        {/each}
      </div>

      <select
        value={selectedSeverity}
        onchange={(e) => onChangeSeverity(e.currentTarget.value)}
        aria-label="Фильтр по severity"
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
          aria-label="Фильтр по env"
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

      <button
        type="button"
        onclick={() => (groupByAlertGroup = !groupByAlertGroup)}
        class="inline-flex cursor-pointer items-center gap-1 rounded-md border px-2 py-1 text-xs transition-colors {groupByAlertGroup
          ? 'border-emerald-500/50 bg-emerald-500/10 text-emerald-700 dark:text-emerald-300'
          : 'border-slate-300 bg-white text-slate-600 hover:text-slate-900 dark:border-slate-700 dark:bg-[#020617] dark:text-slate-400 dark:hover:text-slate-200'}"
        title="Группировать по alertgroup"
      >
        <Layers class="h-3.5 w-3.5" />
        Группы
      </button>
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
        Ошибка загрузки активных алертов: {error}
      </div>
    {:else if loading && items.length === 0}
      <div class="flex h-full items-center justify-center text-xs text-slate-500 dark:text-slate-400">Загрузка активных алертов...</div>
    {:else if items.length === 0}
      <div class="flex h-full items-center justify-center text-xs text-slate-500">
        Нет открытых алертов по текущим фильтрам
      </div>
    {:else if groupByAlertGroup}
      <div class="divide-y divide-slate-200 dark:divide-slate-800">
        {#each groupedItems as [groupName, groupAlerts]}
          <div class="bg-white/60 dark:bg-[#0F172A]/30">
            <div class="sticky top-0 z-10 flex items-center justify-between border-b border-slate-200 bg-slate-100 px-4 py-1.5 dark:border-slate-800 dark:bg-[#0F172A]">
              <span class="font-mono text-xs font-semibold text-slate-800 dark:text-slate-200">{groupName}</span>
              <span class="rounded bg-slate-200 px-1.5 py-0.5 font-mono text-[11px] text-slate-600 dark:bg-slate-800 dark:text-slate-400">
                {groupAlerts.length}
              </span>
            </div>
            <div class="divide-y divide-slate-200/80 dark:divide-slate-800/60">
              {#each groupAlerts as alert (alert.id)}
                <button
                  type="button"
                  onclick={() => onSelectAlert(alert)}
                  class="flex w-full cursor-pointer items-center justify-between gap-3 px-4 py-2 text-left transition-colors hover:bg-slate-100 dark:hover:bg-slate-800/50"
                >
                  <div class="min-w-0 flex-1">
                    <div class="flex flex-wrap items-center gap-2">
                      <SeverityBadge severity={alert.severity} />
                      <StateBadge state={alert.state} silencedCount={alert.silencedBy.length} />
                      <span class="truncate text-xs font-medium text-slate-900 dark:text-slate-100">{alert.alertName}</span>
                      {#if alert.displayPrimary}
                        <span class="rounded bg-slate-200 px-1.5 py-0.5 font-mono text-[11px] text-slate-700 dark:bg-slate-800 dark:text-slate-300">
                          {alert.displayPrimary}
                        </span>
                      {/if}
                    </div>
                    {#if alert.annotations.summary}
                      <p class="mt-0.5 truncate text-xs text-slate-600 dark:text-slate-400">{alert.annotations.summary}</p>
                    {/if}
                  </div>
                  <div class="shrink-0 text-right font-mono text-[11px] text-slate-500 dark:text-slate-400">
                    <div class="text-slate-800 dark:text-slate-200">{formatDuration(alert.startsAt, null, nowMs)}</div>
                    <div>{formatDateTime(alert.startsAt)}</div>
                  </div>
                </button>
              {/each}
            </div>
          </div>
        {/each}
      </div>
    {:else}
      <table class="w-full border-collapse text-left text-xs">
        <thead class="sticky top-0 z-10 border-b border-slate-200 bg-slate-100 text-[11px] uppercase tracking-wider text-slate-500 dark:border-slate-800 dark:bg-[#0F172A] dark:text-slate-400">
          <tr>
            <th class="px-3 py-2 font-medium">Severity</th>
            <th class="px-3 py-2 font-medium">Статус</th>
            <th class="px-3 py-2 font-medium">Алерт / Summary</th>
            <th class="px-3 py-2 font-medium">{instanceColumnTitle}</th>
            <th class="px-3 py-2 text-right font-medium">Начало</th>
            <th class="px-3 py-2 text-right font-medium">Длительность</th>
          </tr>
        </thead>
        <tbody class="divide-y divide-slate-200/80 dark:divide-slate-800/60">
          {#each items as alert (alert.id)}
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
                {#if alert.displayPrimary}
                  <div class="text-slate-800 dark:text-slate-200">{alert.displayPrimary}</div>
                {/if}
                {#if alert.displaySecondary}
                  <div class="text-slate-500">{alert.displaySecondary}</div>
                {/if}
              </td>
              <td class="whitespace-nowrap px-3 py-2 text-right align-top font-mono text-[11px] text-slate-500 dark:text-slate-400">
                {formatDateTime(alert.startsAt)}
              </td>
              <td class="whitespace-nowrap px-3 py-2 text-right align-top font-mono text-[11px] font-medium text-slate-800 dark:text-slate-200">
                {formatDuration(alert.startsAt, null, nowMs)}
              </td>
            </tr>
          {/each}
        </tbody>
      </table>
    {/if}
  </div>
</section>
