<script lang="ts">
  import type { AlertState } from '../types';
  import { BellOff, CheckCircle2, Flame } from '@lucide/svelte';

  interface Props {
    state: AlertState;
    silencedCount?: number;
  }

  let { state, silencedCount = 0 }: Props = $props();
</script>

{#if state === 'ACTIVE'}
  <span
    class="inline-flex items-center gap-1 rounded border border-red-200 bg-red-50 px-1.5 py-0.5 font-mono text-[11px] font-medium text-red-700 dark:border-red-500/40 dark:bg-red-500/15 dark:text-red-300"
  >
    <Flame class="h-3 w-3" />
    ACTIVE
  </span>
{:else if state === 'SUPPRESSED'}
  <span
    class="inline-flex items-center gap-1 rounded border border-violet-200 bg-violet-50 px-1.5 py-0.5 font-mono text-[11px] font-medium text-violet-700 dark:border-violet-500/40 dark:bg-violet-500/15 dark:text-violet-300"
    title={silencedCount > 0 ? `Silenced (${silencedCount})` : 'Suppressed'}
  >
    <BellOff class="h-3 w-3" />
    SUPPRESSED{#if silencedCount > 0} ({silencedCount}){/if}
  </span>
{:else}
  <span
    class="inline-flex items-center gap-1 rounded border border-emerald-200 bg-emerald-50 px-1.5 py-0.5 font-mono text-[11px] font-medium text-emerald-700 dark:border-emerald-500/40 dark:bg-emerald-500/15 dark:text-emerald-300"
  >
    <CheckCircle2 class="h-3 w-3" />
    RESOLVED
  </span>
{/if}
