import { LiveTransactionEvent, ReconciliationCase } from '../types/recon';

const CASE_API_BASE = import.meta.env.VITE_CASE_API_URL ?? 'http://localhost:8085';
const MATCHING_API_BASE = import.meta.env.VITE_MATCHING_API_URL ?? 'http://localhost:8083';

export interface NlqQueryResponse {
  question: string;
  count: number;
  results: ReconciliationCase[];
}

export async function fetchCases(status?: string): Promise<ReconciliationCase[]> {
  const qs = status && status !== 'ALL' ? `?status=${encodeURIComponent(status)}` : '';
  const res = await fetch(`${CASE_API_BASE}/api/v1/cases${qs}`);
  if (!res.ok) {
    throw new Error(`Failed to fetch cases: HTTP ${res.status}`);
  }
  return res.json();
}

export async function queryCasesNaturalLanguage(question: string): Promise<NlqQueryResponse> {
  const res = await fetch(`${CASE_API_BASE}/api/v1/cases/query`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ question }),
  });
  if (!res.ok) {
    throw new Error(`Natural language query failed: HTTP ${res.status}`);
  }
  return res.json();
}

export async function resolveCaseApi(
  caseId: string,
  actorId: string,
  resolutionNote?: string
): Promise<ReconciliationCase> {
  const res = await fetch(`${CASE_API_BASE}/api/v1/cases/${encodeURIComponent(caseId)}/resolve`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ actorId, resolutionNote }),
  });
  if (!res.ok) {
    throw new Error(`Resolve case failed: HTTP ${res.status}`);
  }
  return res.json();
}

export async function approveCaseApi(
  caseId: string,
  supervisorId: string,
  resolutionNote?: string
): Promise<ReconciliationCase> {
  const res = await fetch(`${CASE_API_BASE}/api/v1/cases/${encodeURIComponent(caseId)}/approve`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ actorId: supervisorId, resolutionNote }),
  });
  if (!res.ok) {
    throw new Error(`Supervisor approval failed: HTTP ${res.status}`);
  }
  return res.json();
}

export async function fetchRecentFeed(): Promise<LiveTransactionEvent[]> {
  const res = await fetch(`${MATCHING_API_BASE}/api/v1/reconciliation/feed`);
  if (!res.ok) {
    throw new Error(`Failed to fetch live feed: HTTP ${res.status}`);
  }
  return res.json();
}

export function subscribeReconciliationStream(
  onEvent: (event: LiveTransactionEvent) => void,
  onStatusChange: (connected: boolean) => void
): () => void {
  const source = new EventSource(`${MATCHING_API_BASE}/api/v1/reconciliation/stream`);

  source.onopen = () => onStatusChange(true);
  source.onmessage = (msg) => {
    try {
      const parsed: LiveTransactionEvent = JSON.parse(msg.data);
      onEvent(parsed);
    } catch {
      // Ignore non-JSON heartbeat frames
    }
  };
  source.onerror = () => onStatusChange(false);

  return () => {
    source.close();
    onStatusChange(false);
  };
}
