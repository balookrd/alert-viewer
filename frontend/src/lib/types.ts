export type AlertState = 'ACTIVE' | 'SUPPRESSED' | 'RESOLVED';

export interface AlertRecord {
  id: number;
  sourceId: string;
  fingerprint: string;
  alertName: string;
  severity: string;
  env: string | null;
  alertGroup: string | null;
  state: AlertState;
  silencedBy: string[];
  inhibitedBy: string[];
  labels: Record<string, string>;
  annotations: Record<string, string>;
  generatorUrl: string | null;
  startsAt: string;
  endsAt: string | null;
  sourceUpdatedAt: string | null;
  lastSeenAt: string;
  resolvedAt: string | null;
  displayPrimary: string | null;
  displaySecondary: string | null;
}

export interface ActiveAlertsResult {
  items: AlertRecord[];
  countsBySeverity: Record<string, number>;
  countsByState: Record<string, number>;
  total: number;
}

export interface AlertPage {
  items: AlertRecord[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export interface SourceStatus {
  id: string;
  name: string;
  baseUrl: string;
  baseUrls: string[];
  enabled: boolean;
  filters: string[];
  syncState: 'PENDING' | 'OK' | 'ERROR' | 'DISABLED';
  lastSyncAt: string | null;
  lastSuccessAt: string | null;
  lastAlertCount: number | null;
  lastError: string | null;
  instanceColumnTitle: string;
}

export interface StatsResponse {
  historyEnabled: boolean;
  activeTotal: number;
  suppressedTotal: number;
  openTotal: number;
  archiveTotal: number;
  openBySeverity: Record<string, number>;
  envs: string[];
  sources: SourceStatus[];
  instanceColumnTitle: string;
}

export interface ActiveQueryParams {
  sourceId?: string;
  states?: AlertState[];
  severities?: string[];
  env?: string;
  q?: string;
  labels?: string[];
  sort?: 'severity_desc' | 'starts_at_desc' | 'starts_at_asc';
}

export interface ArchiveQueryParams {
  sourceId?: string;
  states?: AlertState[];
  severities?: string[];
  env?: string;
  from?: string;
  to?: string;
  q?: string;
  labels?: string[];
  page?: number;
  size?: number;
}
