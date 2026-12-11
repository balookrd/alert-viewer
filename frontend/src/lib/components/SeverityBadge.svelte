<script lang="ts">
  interface Props {
    severity: string;
  }

  let { severity }: Props = $props();

  const normalized = $derived((severity || 'unknown').toLowerCase());

  const badgeClass = $derived.by(() => {
    switch (normalized) {
      case 'critical':
        return 'bg-red-50 text-red-700 border-red-200 dark:bg-red-500/15 dark:text-red-400 dark:border-red-500/40';
      case 'warning':
        return 'bg-amber-50 text-amber-800 border-amber-200 dark:bg-amber-500/15 dark:text-amber-300 dark:border-amber-500/40';
      case 'info':
        return 'bg-sky-50 text-sky-700 border-sky-200 dark:bg-sky-500/15 dark:text-sky-300 dark:border-sky-500/40';
      default:
        return 'bg-slate-100 text-slate-700 border-slate-300 dark:bg-slate-700/40 dark:text-slate-300 dark:border-slate-600/50';
    }
  });
</script>

<span
  class="inline-flex items-center rounded border px-1.5 py-0.5 font-mono text-[11px] font-semibold uppercase tracking-wide {badgeClass}"
>
  {normalized}
</span>
