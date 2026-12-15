<script lang="ts">
  import { onMount } from 'svelte';
  import type { AlertPage, AlertRecord, AlertState, StatsResponse } from './lib/types';
  import { fetchActiveAlerts, fetchArchiveAlerts, fetchStats, syncSource } from './lib/api';
  import { createLiveStream } from './lib/sse.svelte';
  import HeaderBar, { type LayoutMode, type ThemeMode } from './lib/components/HeaderBar.svelte';
  import ActiveAlertsPane from './lib/components/ActiveAlertsPane.svelte';
  import ArchiveAlertsPane, { type TimePreset } from './lib/components/ArchiveAlertsPane.svelte';
  import AlertDetailDrawer from './lib/components/AlertDetailDrawer.svelte';
  import { clampSplitRatio, loadPreferences, savePreferences } from './lib/preferences';

  const THEME_STORAGE_KEY = 'alert-viewer-theme';

  function readInitialTheme(): ThemeMode {
    if (typeof document === 'undefined') return 'dark';
    return document.documentElement.classList.contains('light') ? 'light' : 'dark';
  }

  const initialPrefs = loadPreferences();

  let theme = $state<ThemeMode>(readInitialTheme());
  let layoutMode = $state<LayoutMode>(initialPrefs.layoutMode);
  let splitRatio = $state<number>(initialPrefs.splitRatio);
  let isResizing = $state(false);
  let mainEl = $state<HTMLElement | null>(null);
  let stats = $state<StatsResponse | null>(null);
  let statsLoaded = $state(false);
  const historyEnabled = $derived(stats ? stats.historyEnabled : statsLoaded);
  const effectiveLayout = $derived<LayoutMode>(historyEnabled ? layoutMode : 'active-only');
  const isSplitView = $derived(statsLoaded && historyEnabled && effectiveLayout === 'split');
  let syncing = $state(false);
  let selectedAlert = $state<AlertRecord | null>(null);
  let selectedSourceId = $state(initialPrefs.selectedSourceId);
  const instanceColumnTitle = $derived.by(() => {
    if (selectedSourceId && stats?.sources) {
      const src = stats.sources.find((s) => s.id === selectedSourceId);
      if (src?.instanceColumnTitle) return src.instanceColumnTitle;
    }
    return stats?.instanceColumnTitle || 'Instance / Env';
  });

  // Состояние верхнего блока (Активные)
  let activeItems = $state<AlertRecord[]>([]);
  let activeLoading = $state(true);
  let activeError = $state<string | null>(null);
  let activeStateFilter = $state<'OPEN' | AlertState>(initialPrefs.activeStateFilter);
  let activeSeverity = $state(initialPrefs.activeSeverity);
  let activeEnv = $state(initialPrefs.activeEnv);
  let activeSearch = $state(initialPrefs.activeSearch);
  let activeLabels = $state<string[]>(initialPrefs.activeLabels);

  // Состояние нижнего блока (История)
  let archivePageData = $state<AlertPage | null>(null);
  let archiveLoading = $state(true);
  let archiveError = $state<string | null>(null);
  let archiveSeverity = $state(initialPrefs.archiveSeverity);
  let archiveEnv = $state(initialPrefs.archiveEnv);
  let archiveTimePreset = $state<TimePreset>(initialPrefs.archiveTimePreset);
  let archiveSearch = $state(initialPrefs.archiveSearch);
  let archiveLabels = $state<string[]>(initialPrefs.archiveLabels);
  let archivePage = $state(0);

  $effect(() => {
    savePreferences({
      layoutMode,
      splitRatio,
      selectedSourceId,
      activeStateFilter,
      activeSeverity,
      activeEnv,
      activeSearch,
      activeLabels: [...activeLabels],
      archiveSeverity,
      archiveEnv,
      archiveTimePreset,
      archiveSearch,
      archiveLabels: [...archiveLabels]
    });
  });

  function updateSplitFromClientY(clientY: number) {
    if (!mainEl) return;
    const rect = mainEl.getBoundingClientRect();
    if (rect.height <= 0) return;
    splitRatio = clampSplitRatio(((clientY - rect.top) / rect.height) * 100);
  }

  function handleSeparatorPointerDown(e: PointerEvent) {
    e.preventDefault();
    isResizing = true;
    (e.currentTarget as HTMLElement).setPointerCapture(e.pointerId);
    updateSplitFromClientY(e.clientY);
  }

  function handleSeparatorPointerMove(e: PointerEvent) {
    if (!isResizing) return;
    updateSplitFromClientY(e.clientY);
  }

  function handleSeparatorPointerUp(e: PointerEvent) {
    if (!isResizing) return;
    isResizing = false;
    if ((e.currentTarget as HTMLElement).hasPointerCapture(e.pointerId)) {
      (e.currentTarget as HTMLElement).releasePointerCapture(e.pointerId);
    }
  }

  function handleSeparatorKeydown(e: KeyboardEvent) {
    if (e.key === 'ArrowUp') {
      e.preventDefault();
      splitRatio = clampSplitRatio(splitRatio - 2);
    } else if (e.key === 'ArrowDown') {
      e.preventDefault();
      splitRatio = clampSplitRatio(splitRatio + 2);
    } else if (e.key === 'Home') {
      e.preventDefault();
      splitRatio = 50;
    }
  }

  let activeDebounce: ReturnType<typeof setTimeout> | null = null;
  let archiveDebounce: ReturnType<typeof setTimeout> | null = null;
  let activeRequestSeq = 0;
  let archiveRequestSeq = 0;

  function computeFromIso(preset: TimePreset): string | undefined {
    if (preset === 'all') return undefined;
    const hoursMap: Record<Exclude<TimePreset, 'all'>, number> = {
      '1h': 1,
      '24h': 24,
      '7d': 24 * 7,
      '30d': 24 * 30
    };
    return new Date(Date.now() - hoursMap[preset] * 3600 * 1000).toISOString();
  }

  async function loadStats() {
    try {
      const nextStats = await fetchStats();
      stats = nextStats;
      statsLoaded = true;
      if (selectedSourceId && !nextStats.sources.some((s) => s.enabled && s.id === selectedSourceId)) {
        selectedSourceId = '';
      }
    } catch {
      statsLoaded = true;
    }
  }

  async function loadActive() {
    const seq = ++activeRequestSeq;
    activeLoading = true;
    activeError = null;
    try {
      const res = await fetchActiveAlerts({
        sourceId: selectedSourceId || undefined,
        states: activeStateFilter === 'OPEN' ? ['ACTIVE', 'SUPPRESSED'] : [activeStateFilter],
        severities: activeSeverity ? [activeSeverity] : undefined,
        env: activeEnv || undefined,
        q: activeSearch || undefined,
        labels: activeLabels.length > 0 ? activeLabels : undefined,
        sort: 'severity_desc'
      });
      if (seq !== activeRequestSeq) return;
      activeItems = res.items;
    } catch (e) {
      if (seq !== activeRequestSeq) return;
      activeError = e instanceof Error ? e.message : 'Неизвестная ошибка';
    } finally {
      if (seq === activeRequestSeq) {
        activeLoading = false;
      }
    }
  }

  async function loadArchive() {
    const seq = ++archiveRequestSeq;
    archiveLoading = true;
    archiveError = null;
    try {
      const res = await fetchArchiveAlerts({
        sourceId: selectedSourceId || undefined,
        states: ['RESOLVED'],
        severities: archiveSeverity ? [archiveSeverity] : undefined,
        env: archiveEnv || undefined,
        from: computeFromIso(archiveTimePreset),
        q: archiveSearch || undefined,
        labels: archiveLabels.length > 0 ? archiveLabels : undefined,
        page: archivePage,
        size: 50
      });
      if (seq !== archiveRequestSeq) return;
      archivePageData = res;
    } catch (e) {
      if (seq !== archiveRequestSeq) return;
      archiveError = e instanceof Error ? e.message : 'Неизвестная ошибка';
    } finally {
      if (seq === archiveRequestSeq) {
        archiveLoading = false;
      }
    }
  }

  function refreshAll() {
    void loadStats();
    void loadActive();
    if (historyEnabled) {
      void loadArchive();
    }
  }

  async function handleSyncAll() {
    const sources = stats?.sources ?? [];
    if (sources.length === 0) return;
    syncing = true;
    try {
      await Promise.all(sources.filter((s) => s.enabled).map((s) => syncSource(s.id)));
      refreshAll();
    } finally {
      syncing = false;
    }
  }

  function addLabelToBoth(key: string, value: string) {
    const token = `${key}=${value}`;
    if (!activeLabels.includes(token)) {
      activeLabels = [...activeLabels, token];
      void loadActive();
    }
    if (historyEnabled && !archiveLabels.includes(token)) {
      archiveLabels = [...archiveLabels, token];
      archivePage = 0;
      void loadArchive();
    }
    selectedAlert = null;
  }

  function toggleTheme() {
    const next: ThemeMode = theme === 'dark' ? 'light' : 'dark';
    theme = next;
    document.documentElement.classList.toggle('dark', next === 'dark');
    document.documentElement.classList.toggle('light', next === 'light');
    try {
      localStorage.setItem(THEME_STORAGE_KEY, next);
    } catch {
      // ignore storage errors
    }
  }

  const stream = createLiveStream(() => {
    refreshAll();
  });

  onMount(() => {
    void (async () => {
      await Promise.all([loadStats(), loadActive()]);
      if (historyEnabled) {
        void loadArchive();
      }
    })();
    return () => stream.destroy();
  });
</script>

<div class="flex h-screen flex-col overflow-hidden bg-slate-50 text-slate-900 dark:bg-[#020617] dark:text-[#F8FAFC]">
  <HeaderBar
    {stats}
    connectionMode={stream.mode}
    layoutMode={effectiveLayout}
    {theme}
    {selectedSourceId}
    {syncing}
    onChangeSourceId={(id) => {
      selectedSourceId = id;
      archivePage = 0;
      void loadActive();
      if (historyEnabled) {
        void loadArchive();
      }
    }}
    onChangeLayout={(m) => {
      layoutMode = m;
      if (m !== 'active-only' && historyEnabled && !archivePageData) {
        void loadArchive();
      }
    }}
    onToggleTheme={toggleTheme}
    onSyncAll={handleSyncAll}
  />

  <main bind:this={mainEl} class="flex min-h-0 flex-1 flex-col {isResizing ? 'select-none' : ''}">
    {#if !historyEnabled || effectiveLayout !== 'archive-only'}
      <div
        class={isSplitView ? 'flex min-h-0 shrink-0 flex-col' : 'flex min-h-0 flex-1 flex-col'}
        style={isSplitView ? `height: ${splitRatio}%` : undefined}
      >
        <ActiveAlertsPane
          items={activeItems}
          loading={activeLoading}
          error={activeError}
          envs={stats?.envs ?? []}
          {instanceColumnTitle}
          selectedStateFilter={activeStateFilter}
          selectedSeverity={activeSeverity}
          selectedEnv={activeEnv}
          searchQuery={activeSearch}
          labelFilters={activeLabels}
          onChangeStateFilter={(v) => {
            activeStateFilter = v;
            void loadActive();
          }}
          onChangeSeverity={(v) => {
            activeSeverity = v;
            void loadActive();
          }}
          onChangeEnv={(v) => {
            activeEnv = v;
            void loadActive();
          }}
          onChangeSearch={(v) => {
            activeSearch = v;
            if (activeDebounce) clearTimeout(activeDebounce);
            activeDebounce = setTimeout(() => void loadActive(), 250);
          }}
          onAddLabel={(lbl) => {
            if (!activeLabels.includes(lbl)) {
              activeLabels = [...activeLabels, lbl];
              void loadActive();
            }
          }}
          onRemoveLabel={(lbl) => {
            activeLabels = activeLabels.filter((x) => x !== lbl);
            void loadActive();
          }}
          onSelectAlert={(a) => (selectedAlert = a)}
        />
      </div>
    {/if}

    {#if isSplitView}
      <!-- svelte-ignore a11y_no_noninteractive_tabindex -->
      <!-- svelte-ignore a11y_no_noninteractive_element_interactions -->
      <div
        role="separator"
        tabindex="0"
        aria-orientation="horizontal"
        aria-label="Изменить высоту панелей Активные и История"
        aria-valuemin={15}
        aria-valuemax={85}
        aria-valuenow={Math.round(splitRatio)}
        title="Потяните, чтобы изменить размер (двойной клик — сброс 50/50)"
        onpointerdown={handleSeparatorPointerDown}
        onpointermove={handleSeparatorPointerMove}
        onpointerup={handleSeparatorPointerUp}
        onpointercancel={handleSeparatorPointerUp}
        onkeydown={handleSeparatorKeydown}
        ondblclick={() => (splitRatio = 50)}
        class="group relative z-10 flex h-2 shrink-0 cursor-row-resize touch-none items-center justify-center border-y border-slate-200 bg-slate-100 transition-colors hover:bg-emerald-500/10 focus:outline-none focus-visible:ring-2 focus-visible:ring-emerald-500 dark:border-slate-800 dark:bg-[#0B1220] dark:hover:bg-emerald-500/15"
      >
        <span class="h-0.5 w-12 rounded-full bg-slate-300 transition-colors group-hover:bg-emerald-500 dark:bg-slate-600 dark:group-hover:bg-emerald-400"></span>
      </div>
    {/if}

    {#if statsLoaded && historyEnabled && effectiveLayout !== 'active-only'}
      <ArchiveAlertsPane
        pageData={archivePageData}
        loading={archiveLoading}
        error={archiveError}
        envs={stats?.envs ?? []}
        {instanceColumnTitle}
        selectedSeverity={archiveSeverity}
        selectedEnv={archiveEnv}
        timePreset={archiveTimePreset}
        searchQuery={archiveSearch}
        labelFilters={archiveLabels}
        onChangeSeverity={(v) => {
          archiveSeverity = v;
          archivePage = 0;
          void loadArchive();
        }}
        onChangeEnv={(v) => {
          archiveEnv = v;
          archivePage = 0;
          void loadArchive();
        }}
        onChangeTimePreset={(v) => {
          archiveTimePreset = v;
          archivePage = 0;
          void loadArchive();
        }}
        onChangeSearch={(v) => {
          archiveSearch = v;
          archivePage = 0;
          if (archiveDebounce) clearTimeout(archiveDebounce);
          archiveDebounce = setTimeout(() => void loadArchive(), 250);
        }}
        onAddLabel={(lbl) => {
          if (!archiveLabels.includes(lbl)) {
            archiveLabels = [...archiveLabels, lbl];
            archivePage = 0;
            void loadArchive();
          }
        }}
        onRemoveLabel={(lbl) => {
          archiveLabels = archiveLabels.filter((x) => x !== lbl);
          archivePage = 0;
          void loadArchive();
        }}
        onChangePage={(p) => {
          archivePage = p;
          void loadArchive();
        }}
        onSelectAlert={(a) => (selectedAlert = a)}
      />
    {/if}
  </main>

  <AlertDetailDrawer
    alert={selectedAlert}
    onClose={() => (selectedAlert = null)}
    onFilterLabel={addLabelToBoth}
  />
</div>
