import type { AlertState } from './types';
import type { LayoutMode } from './components/HeaderBar.svelte';
import type { TimePreset } from './components/ArchiveAlertsPane.svelte';

export interface UserPreferences {
  layoutMode: LayoutMode;
  splitRatio: number;
  selectedSourceId: string;
  activeStateFilter: 'OPEN' | AlertState;
  activeSeverity: string;
  activeEnv: string;
  activeSearch: string;
  activeLabels: string[];
  archiveSeverity: string;
  archiveEnv: string;
  archiveTimePreset: TimePreset;
  archiveSearch: string;
  archiveLabels: string[];
}

const PREFS_STORAGE_KEY = 'alert-viewer-preferences-v1';

const DEFAULT_PREFERENCES: UserPreferences = {
  layoutMode: 'split',
  splitRatio: 50,
  selectedSourceId: '',
  activeStateFilter: 'OPEN',
  activeSeverity: '',
  activeEnv: '',
  activeSearch: '',
  activeLabels: [],
  archiveSeverity: '',
  archiveEnv: '',
  archiveTimePreset: '24h',
  archiveSearch: '',
  archiveLabels: []
};

const VALID_LAYOUTS: readonly LayoutMode[] = ['split', 'active-only', 'archive-only'];
const VALID_ACTIVE_STATES: readonly ('OPEN' | AlertState)[] = ['OPEN', 'ACTIVE', 'SUPPRESSED', 'RESOLVED'];
const VALID_TIME_PRESETS: readonly TimePreset[] = ['1h', '24h', '7d', '30d', 'all'];

export function clampSplitRatio(value: number): number {
  if (!Number.isFinite(value)) return DEFAULT_PREFERENCES.splitRatio;
  return Math.min(85, Math.max(15, value));
}

function asString(value: unknown, fallback: string): string {
  return typeof value === 'string' ? value : fallback;
}

function asStringArray(value: unknown): string[] {
  if (!Array.isArray(value)) return [];
  return value.filter((item): item is string => typeof item === 'string');
}

function asOneOf<T extends string>(value: unknown, allowed: readonly T[], fallback: T): T {
  return typeof value === 'string' && (allowed as readonly string[]).includes(value)
    ? (value as T)
    : fallback;
}

export function loadPreferences(): UserPreferences {
  if (typeof localStorage === 'undefined') {
    return { ...DEFAULT_PREFERENCES };
  }
  try {
    const raw = localStorage.getItem(PREFS_STORAGE_KEY);
    if (!raw) return { ...DEFAULT_PREFERENCES };
    const parsed = JSON.parse(raw) as Record<string, unknown>;
    if (!parsed || typeof parsed !== 'object') {
      return { ...DEFAULT_PREFERENCES };
    }
    return {
      layoutMode: asOneOf(parsed.layoutMode, VALID_LAYOUTS, DEFAULT_PREFERENCES.layoutMode),
      splitRatio: clampSplitRatio(Number(parsed.splitRatio)),
      selectedSourceId: asString(parsed.selectedSourceId, DEFAULT_PREFERENCES.selectedSourceId),
      activeStateFilter: asOneOf(parsed.activeStateFilter, VALID_ACTIVE_STATES, DEFAULT_PREFERENCES.activeStateFilter),
      activeSeverity: asString(parsed.activeSeverity, DEFAULT_PREFERENCES.activeSeverity),
      activeEnv: asString(parsed.activeEnv, DEFAULT_PREFERENCES.activeEnv),
      activeSearch: asString(parsed.activeSearch, DEFAULT_PREFERENCES.activeSearch),
      activeLabels: asStringArray(parsed.activeLabels),
      archiveSeverity: asString(parsed.archiveSeverity, DEFAULT_PREFERENCES.archiveSeverity),
      archiveEnv: asString(parsed.archiveEnv, DEFAULT_PREFERENCES.archiveEnv),
      archiveTimePreset: asOneOf(parsed.archiveTimePreset, VALID_TIME_PRESETS, DEFAULT_PREFERENCES.archiveTimePreset),
      archiveSearch: asString(parsed.archiveSearch, DEFAULT_PREFERENCES.archiveSearch),
      archiveLabels: asStringArray(parsed.archiveLabels)
    };
  } catch {
    return { ...DEFAULT_PREFERENCES };
  }
}

export function savePreferences(prefs: UserPreferences): void {
  if (typeof localStorage === 'undefined') return;
  try {
    localStorage.setItem(PREFS_STORAGE_KEY, JSON.stringify(prefs));
  } catch {
    // ignore storage quota / privacy mode errors
  }
}
