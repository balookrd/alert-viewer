import type {
  ActiveAlertsResult,
  ActiveQueryParams,
  AlertPage,
  AlertRecord,
  ArchiveQueryParams,
  SourceStatus,
  StatsResponse
} from './types';

function buildQuery(params: Record<string, string | string[] | number | undefined>): string {
  const sp = new URLSearchParams();
  for (const [key, value] of Object.entries(params)) {
    if (value === undefined || value === '') continue;
    if (Array.isArray(value)) {
      for (const item of value) {
        if (item) sp.append(key, item);
      }
    } else {
      sp.set(key, String(value));
    }
  }
  const qs = sp.toString();
  return qs ? `?${qs}` : '';
}

async function fetchJson<T>(url: string, init?: RequestInit): Promise<T> {
  const response = await fetch(url, init);
  if (!response.ok) {
    let message = `HTTP ${response.status}`;
    try {
      const problem = await response.json();
      if (problem?.detail) message = problem.detail;
    } catch {
      // ignore non-json error body
    }
    throw new Error(message);
  }
  return response.json() as Promise<T>;
}

export function fetchActiveAlerts(params: ActiveQueryParams): Promise<ActiveAlertsResult> {
  const qs = buildQuery({
    sourceId: params.sourceId,
    state: params.states,
    severity: params.severities,
    env: params.env,
    q: params.q,
    label: params.labels,
    sort: params.sort
  });
  return fetchJson<ActiveAlertsResult>(`/api/alerts/active${qs}`);
}

export function fetchArchiveAlerts(params: ArchiveQueryParams): Promise<AlertPage> {
  const qs = buildQuery({
    sourceId: params.sourceId,
    state: params.states,
    severity: params.severities,
    env: params.env,
    from: params.from,
    to: params.to,
    q: params.q,
    label: params.labels,
    page: params.page ?? 0,
    size: params.size ?? 50
  });
  return fetchJson<AlertPage>(`/api/alerts/archive${qs}`);
}

export function fetchAlertById(id: number): Promise<AlertRecord> {
  return fetchJson<AlertRecord>(`/api/alerts/${id}`);
}

export function fetchStats(): Promise<StatsResponse> {
  return fetchJson<StatsResponse>('/api/stats');
}

export function syncSource(sourceId: string): Promise<SourceStatus> {
  return fetchJson<SourceStatus>(`/api/sources/${encodeURIComponent(sourceId)}/sync`, {
    method: 'POST'
  });
}
