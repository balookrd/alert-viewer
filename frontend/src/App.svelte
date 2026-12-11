<script lang="ts">
  import { onMount } from 'svelte';
  import type { AlertPage, AlertRecord, AlertState, StatsResponse } from './lib/types';
  import { fetchActiveAlerts, fetchArchiveAlerts, fetchStats, syncSource } from './lib/api';
  import { createLiveStream } from './lib/sse.svelte';
  import HeaderBar, { type LayoutMode, type ThemeMode } from './lib/components/HeaderBar.svelte';
  import ActiveAlertsPane from './lib/components/ActiveAlertsPane.svelte';
  import ArchiveAlertsPane, { type TimePreset } from './lib/components/ArchiveAlertsPane.svelte';
  import AlertDetailDrawer from './lib/components/AlertDetailDrawer.svelte';

  const THEME_STORAGE_KEY = 'alert-viewer-theme';

  function readInitialTheme(): ThemeMode {
    if (typeof document === 'undefined') return 'dark';
    return document.documentElement.classList.contains('light') ? 'light' : 'dark';
  }

  let theme = $state<ThemeMode>(readInitialTheme());
  let layoutMode = $state<LayoutMode>('split');
  let stats = $state<StatsResponse | null>(null);
  let statsLoaded = $state(false);
  const historyEnabled = $derived(stats ? stats.historyEnabled : statsLoaded);
  let syncing = $state(false);
  let selectedAlert = $state<AlertRecord | null>(null);
  let selectedSourceId = $state('');

  // Состояние верхнего блока (Активные)
  let activeItems = $state<AlertRecord[]>([]);
  let activeLoading = $state(true);
  let activeError = $state<string | null>(null);
  let activeStateFilter = $state<'OPEN' | AlertState>('OPEN');
  let activeSeverity = $state('');
  let activeEnv = $state('');
  let activeSearch = $state('');
  let activeLabels = $state<string[]>([]);

  // Состояние нижнего блока (История)
  let archivePageData = $state<AlertPage | null>(null);
  let archiveLoading = $state(true);
  let archiveError = $state<string | null>(null);
  let archiveState = $state<'' | AlertState>('');
  let archiveSeverity = $state('');
  let archiveEnv = $state('');
  let archiveTimePreset = $state<TimePreset>('24h');
  let archiveSearch = $state('');
  let archiveLabels = $state<string[]>([]);
  let archivePage = $state(0);

  let activeDebounce: ReturnType<typeof setTimeout> | null = null;
  let archiveDebounce: ReturnType<typeof setTimeout> | null = null;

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
      if (!nextStats.historyEnabled && layoutMode !== 'active-only') {
        layoutMode = 'active-only';
      }
      if (selectedSourceId && !nextStats.sources.some((s) => s.enabled && s.id === selectedSourceId)) {
        selectedSourceId = '';
      }
    } catch {
      statsLoaded = true;
    }
  }

  async function loadActive() {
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
      activeItems = res.items;
    } catch (e) {
      activeError = e instanceof Error ? e.message : 'Неизвестная ошибка';
    } finally {
      activeLoading = false;
    }
  }

  async function loadArchive() {
    archiveLoading = true;
    archiveError = null;
    try {
      archivePageData = await fetchArchiveAlerts({
        sourceId: selectedSourceId || undefined,
        states: archiveState ? [archiveState] : undefined,
        severities: archiveSeverity ? [archiveSeverity] : undefined,
        env: archiveEnv || undefined,
        from: computeFromIso(archiveTimePreset),
        q: archiveSearch || undefined,
        labels: archiveLabels.length > 0 ? archiveLabels : undefined,
        page: archivePage,
        size: 50
      });
    } catch (e) {
      archiveError = e instanceof Error ? e.message : 'Неизвестная ошибка';
    } finally {
      archiveLoading = false;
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
    {layoutMode}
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

  <main class="flex min-h-0 flex-1 flex-col">
    {#if !historyEnabled || layoutMode !== 'archive-only'}
      <ActiveAlertsPane
        items={activeItems}
        loading={activeLoading}
        error={activeError}
        envs={stats?.envs ?? []}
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
    {/if}

    {#if statsLoaded && historyEnabled && layoutMode !== 'active-only'}
      <ArchiveAlertsPane
        pageData={archivePageData}
        loading={archiveLoading}
        error={archiveError}
        envs={stats?.envs ?? []}
        selectedState={archiveState}
        selectedSeverity={archiveSeverity}
        selectedEnv={archiveEnv}
        timePreset={archiveTimePreset}
        searchQuery={archiveSearch}
        labelFilters={archiveLabels}
        onChangeState={(v) => {
          archiveState = v;
          archivePage = 0;
          void loadArchive();
        }}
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
