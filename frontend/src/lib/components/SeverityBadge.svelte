<script lang="ts">
  interface Props {
    severity: string;
  }

  let { severity }: Props = $props();

  const normalized = $derived((severity || 'unknown').toLowerCase());

  const badgeClass = $derived.by(() => {
    switch (normalized) {
      case 'critical':
        return 'bg-red-500/15 text-red-400 border-red-500/40';
      case 'warning':
        return 'bg-amber-500/15 text-amber-300 border-amber-500/40';
      case 'info':
        return 'bg-sky-500/15 text-sky-300 border-sky-500/40';
      default:
        return 'bg-slate-700/40 text-slate-300 border-slate-600/50';
    }
  });
</script>

<span
  class="inline-flex items-center rounded border px-1.5 py-0.5 font-mono text-[11px] font-semibold uppercase tracking-wide {badgeClass}"
>
  {normalized}
</span>
