<script lang="ts">
  import { X, ExternalLink, Copy, Check } from '@lucide/svelte';
  import type { AlertRecord } from '../types';
  import { extractUrls, formatDateTime, formatDuration } from '../format';
  import SeverityBadge from './SeverityBadge.svelte';
  import StateBadge from './StateBadge.svelte';

  interface Props {
    alert: AlertRecord | null;
    onClose: () => void;
    onFilterLabel: (key: string, value: string) => void;
  }

  let { alert, onClose, onFilterLabel }: Props = $props();
  let copiedFp = $state(false);

  async function copyFingerprint(fp: string) {
    try {
      await navigator.clipboard.writeText(fp);
      copiedFp = true;
      setTimeout(() => (copiedFp = false), 1500);
    } catch {
      // clipboard unsupported
    }
  }

  function handleKeydown(e: KeyboardEvent) {
    if (e.key === 'Escape' && alert) {
      onClose();
    }
  }
</script>

<svelte:window onkeydown={handleKeydown} />

{#if alert}
  <div
    class="fixed inset-0 z-40 bg-slate-900/40 backdrop-blur-[1px] dark:bg-black/60"
    onclick={onClose}
    role="presentation"
  ></div>

  <aside
    class="fixed inset-y-0 right-0 z-50 flex w-full max-w-xl flex-col border-l border-slate-200 bg-white shadow-2xl dark:border-slate-800 dark:bg-[#0F172A]"
    aria-label="Детали алерта"
  >
    <div class="flex items-start justify-between gap-3 border-b border-slate-200 px-5 py-4 dark:border-slate-800">
      <div class="min-w-0 space-y-2">
        <div class="flex flex-wrap items-center gap-2">
          <SeverityBadge severity={alert.severity} />
          <StateBadge state={alert.state} silencedCount={alert.silencedBy.length} />
          {#if alert.env}
            <span class="rounded border border-slate-300 bg-slate-100 px-1.5 py-0.5 font-mono text-[11px] text-slate-700 dark:border-slate-700 dark:bg-slate-800 dark:text-slate-300">
              {alert.env}
            </span>
          {/if}
        </div>
        <h2 class="break-words text-base font-semibold text-slate-900 dark:text-slate-100">{alert.alertName}</h2>
      </div>

      <button
        type="button"
        onclick={onClose}
        class="cursor-pointer rounded-md border border-slate-200 p-1.5 text-slate-500 transition-colors hover:border-slate-300 hover:bg-slate-100 hover:text-slate-900 dark:border-slate-800 dark:text-slate-400 dark:hover:border-slate-700 dark:hover:bg-slate-800 dark:hover:text-slate-100"
        aria-label="Закрыть панель деталей"
      >
        <X class="h-4 w-4" />
      </button>
    </div>

    <div class="flex-1 space-y-5 overflow-y-auto px-5 py-4 text-sm">
      <section class="grid grid-cols-2 gap-3 rounded-lg border border-slate-200 bg-slate-50 p-3 font-mono text-xs dark:border-slate-800 dark:bg-[#020617]">
        <div>
          <div class="text-[11px] text-slate-500">Начало</div>
          <div class="text-slate-800 dark:text-slate-200">{formatDateTime(alert.startsAt)}</div>
        </div>
        <div>
          <div class="text-[11px] text-slate-500">Длительность</div>
          <div class="text-slate-800 dark:text-slate-200">{formatDuration(alert.startsAt, alert.resolvedAt)}</div>
        </div>
        <div>
          <div class="text-[11px] text-slate-500">Последний опрос</div>
          <div class="text-slate-800 dark:text-slate-200">{formatDateTime(alert.lastSeenAt)}</div>
        </div>
        <div>
          <div class="text-[11px] text-slate-500">{alert.resolvedAt ? 'Резолвнут' : 'Ожидаемый endsAt'}</div>
          <div class="text-slate-800 dark:text-slate-200">{formatDateTime(alert.resolvedAt ?? alert.endsAt)}</div>
        </div>
        <div class="col-span-2 flex items-center justify-between border-t border-slate-200 pt-2 dark:border-slate-800">
          <div>
            <span class="text-slate-500">Fingerprint:</span>
            <span class="ml-1 text-slate-800 dark:text-slate-200">{alert.fingerprint}</span>
          </div>
          <button
            type="button"
            onclick={() => copyFingerprint(alert.fingerprint)}
            class="inline-flex cursor-pointer items-center gap-1 rounded border border-slate-300 bg-white px-2 py-0.5 text-[11px] text-slate-700 hover:bg-slate-100 dark:border-slate-700 dark:bg-transparent dark:text-slate-300 dark:hover:bg-slate-800"
          >
            {#if copiedFp}
              <Check class="h-3 w-3 text-emerald-600 dark:text-emerald-400" />
              Скопировано
            {:else}
              <Copy class="h-3 w-3" />
              Копировать
            {/if}
          </button>
        </div>
      </section>

      {#if alert.generatorUrl}
        <div>
          <a
            href={alert.generatorUrl}
            target="_blank"
            rel="noopener noreferrer"
            class="inline-flex items-center gap-1.5 rounded-md border border-emerald-500/30 bg-emerald-500/10 px-3 py-1.5 text-xs font-medium text-emerald-700 transition-colors hover:bg-emerald-500/20 dark:text-emerald-300"
          >
            <ExternalLink class="h-3.5 w-3.5" />
            Открыть правило в vmalert
          </a>
        </div>
      {/if}

      {#if alert.silencedBy.length > 0}
        <section class="space-y-1.5">
          <h3 class="text-xs font-semibold uppercase tracking-wider text-slate-500 dark:text-slate-400">Silenced By</h3>
          <div class="flex flex-wrap gap-1.5">
            {#each alert.silencedBy as silenceId}
              <span class="rounded border border-violet-200 bg-violet-50 px-2 py-0.5 font-mono text-xs text-violet-700 dark:border-violet-500/30 dark:bg-violet-500/10 dark:text-violet-300">
                {silenceId}
              </span>
            {/each}
          </div>
        </section>
      {/if}

      <section class="space-y-2">
        <h3 class="text-xs font-semibold uppercase tracking-wider text-slate-500 dark:text-slate-400">Annotations</h3>
        {#if Object.keys(alert.annotations).length === 0}
          <p class="text-xs text-slate-500">Нет аннотаций</p>
        {:else}
          <div class="divide-y divide-slate-200 rounded-lg border border-slate-200 bg-slate-50 dark:divide-slate-800 dark:border-slate-800 dark:bg-[#020617]">
            {#each Object.entries(alert.annotations) as [key, value]}
              <div class="px-3 py-2">
                <div class="font-mono text-[11px] text-slate-500 dark:text-slate-400">{key}</div>
                <div class="mt-0.5 break-words text-xs text-slate-800 dark:text-slate-200">
                  {#each extractUrls(value) as part}
                    {#if part.isUrl}
                      <a
                        href={part.text}
                        target="_blank"
                        rel="noopener noreferrer"
                        class="text-emerald-600 underline decoration-emerald-500/40 hover:text-emerald-500 dark:text-emerald-400 dark:hover:text-emerald-300"
                      >
                        {part.text}
                      </a>
                    {:else}
                      {part.text}
                    {/if}
                  {/each}
                </div>
              </div>
            {/each}
          </div>
        {/if}
      </section>

      <section class="space-y-2">
        <div class="flex items-center justify-between">
          <h3 class="text-xs font-semibold uppercase tracking-wider text-slate-500 dark:text-slate-400">Labels</h3>
          <span class="text-[11px] text-slate-500">Клик по метке добавит фильтр</span>
        </div>
        <div class="flex flex-wrap gap-1.5">
          {#each Object.entries(alert.labels) as [key, value]}
            <button
              type="button"
              onclick={() => onFilterLabel(key, value)}
              class="inline-flex max-w-full cursor-pointer items-center gap-1 rounded border border-slate-300 bg-slate-50 px-2 py-1 text-left font-mono text-[11px] transition-colors hover:border-emerald-500/50 hover:bg-slate-100 dark:border-slate-700 dark:bg-[#020617] dark:hover:bg-slate-800"
            >
              <span class="text-slate-500 dark:text-slate-400">{key}=</span>
              <span class="truncate text-slate-800 dark:text-slate-200">{value}</span>
            </button>
          {/each}
        </div>
      </section>
    </div>
  </aside>
{/if}
