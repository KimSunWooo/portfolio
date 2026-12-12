import { api, ApiRequestError, authorizedFetch, getAccessTokenPayload, isAdminFromToken } from "./api";

export type AxSource = "DEMO" | "LIVE";
export type AxStatus = "READY" | "RUNNING" | "BACKOFF" | "SUCCEEDED" | "FAILED" | "CANCELLED" | "EXPIRED";
export type AxControl = "RUN" | "PAUSING" | "PAUSED" | "CANCELLING" | "CANCELLED";
export type AxAction = "PAUSE" | "RESUME" | "CANCEL";

export interface SalesReportParameters {
  from: string;
  to: string;
  source: AxSource;
}

interface AxGoalReceipt {
  goalId: string;
  rootTaskId: string;
  status: AxStatus;
  version: number;
}

export interface AxGoal extends AxGoalReceipt {
  template: "SALES_REPORT_V1";
  parameters: SalesReportParameters;
  taskStatus: AxStatus;
  control: AxControl;
  graphVersion: number;
  activeRevision: number;
  createdAt: string;
  deadline: string;
  epoch: number;
  totals: { spent: number; held: number; debt: number; unknown: number };
  errorCode: string | null;
}

export interface AxTask {
  taskId: string;
  parentId: string | null;
  type: string;
  status: AxStatus;
  depth: number;
  activeRevision: number;
  attemptCount: number;
  errorCode: string | null;
}

export interface AxInvocation {
  invocationId: string;
  attemptNo: number;
  kind: string;
  toolVersion: string;
  status: string;
  argsHash: string;
  startedAt: string;
  endedAt: string | null;
}

export interface AxEvent {
  seq: number;
  type: string;
  fromStatus: AxStatus | null;
  toStatus: AxStatus | null;
  reason: string | null;
  at: string;
}

export interface SalesSnapshot extends SalesReportParameters {
  rangeEndExclusive: string;
  timezone: string;
  asOf: string;
  currency: "KRW";
  minorUnit: 0;
  empty: boolean;
  summary: {
    orderCount: number;
    quantity: number;
    salesAmount: string;
    cancelledQuantity: number;
    cancelledAmount: string;
    refundedQuantity: number;
    refundedAmount: string;
  };
}

interface SalesReport extends SalesSnapshot {
  evidence: { artifactId: string; hash: string; sourceType: "PURCHASE_ANALYTICS" };
}

interface AxArtifactMetadata {
  artifactId: string;
  taskId: string;
  schemaVersion: number;
  hash: string;
  createdAt: string;
}

export type AxReport = AxArtifactMetadata & { type: "SALES_REPORT"; payload: SalesReport };
export type AxSnapshot = AxArtifactMetadata & { type: "SALES_SNAPSHOT"; payload: SalesSnapshot };

interface AxPage<T> {
  items: T[];
  nextCursor: string | null;
}

const basePath = "/api/admin/ax";

function goalPath(goalId: string) {
  return `${basePath}/goals/${encodeURIComponent(goalId)}`;
}

export function getAxActor() {
  return isAdminFromToken() ? getAccessTokenPayload()?.sub ?? null : null;
}

export function subscribeAxActor(listener: () => void) {
  window.addEventListener("authStateChanged", listener);
  return () => window.removeEventListener("authStateChanged", listener);
}

async function axRequest<T>(path: string, options?: RequestInit, params?: Record<string, string | number>) {
  const actor = getAxActor();
  const actorChange = new AbortController();
  const unsubscribe = subscribeAxActor(() => {
    if (getAxActor() !== actor) actorChange.abort();
  });
  const signal = options?.signal ? AbortSignal.any([options.signal, actorChange.signal]) : actorChange.signal;
  try {
    const response = await authorizedFetch(api.getUri({ url: path, params }), { ...options, signal });
    if (!response.ok) {
      const body = await response.json().catch(() => null) as { message?: unknown } | null;
      const code = typeof body?.message === "string" && /^[A-Z][A-Z0-9_]*$/.test(body.message)
        ? body.message : "";
      throw new ApiRequestError(code, "failed", response.status);
    }
    return await response.json() as T;
  } finally {
    unsubscribe();
  }
}

export function createSalesReport(parameters: SalesReportParameters, key: string, signal: AbortSignal) {
  return axRequest<AxGoalReceipt>(`${basePath}/goals`, {
    method: "POST",
    headers: { "Idempotency-Key": key },
    body: JSON.stringify({ template: "SALES_REPORT_V1", parameters }),
    signal,
  });
}

export function listAxGoals(signal: AbortSignal, cursor?: string) {
  return axRequest<AxPage<AxGoal>>(`${basePath}/goals`, { signal }, cursor ? { cursor } : undefined);
}

export function getAxGoal(goalId: string, signal: AbortSignal) {
  return axRequest<AxGoal>(goalPath(goalId), { signal });
}

export function listAxTasks(goalId: string, graphVersion: number, signal: AbortSignal) {
  return axRequest<AxPage<AxTask> & { graphVersion: number }>(
    `${goalPath(goalId)}/tasks`, { signal }, { graphVersion },
  );
}

export function listAxInvocations(goalId: string, taskId: string, signal: AbortSignal) {
  return axRequest<AxPage<AxInvocation>>(
    `${goalPath(goalId)}/tasks/${encodeURIComponent(taskId)}/invocations`, { signal },
  );
}

export async function listAxEvents(goalId: string, after: number, signal: AbortSignal) {
  const limit = 50;
  const page = await axRequest<{ items: AxEvent[]; nextAfter: number }>(
    `${goalPath(goalId)}/events`, { signal }, { after, limit },
  );
  return { items: page.items, nextAfter: page.items.length === limit ? page.nextAfter : null };
}

export function listAxReports(goalId: string, signal: AbortSignal) {
  return axRequest<AxPage<AxReport>>(`${goalPath(goalId)}/results`, { signal });
}

export function getAxSnapshot(goalId: string, artifactId: string, signal: AbortSignal) {
  return axRequest<AxSnapshot>(
    `${goalPath(goalId)}/artifacts/${encodeURIComponent(artifactId)}`, { signal },
  );
}

export function sendAxCommand(goalId: string, action: AxAction, expectedVersion: number, key: string, signal: AbortSignal) {
  return axRequest<{ commandId: string; control: AxControl }>(`${goalPath(goalId)}/commands`, {
    method: "POST",
    headers: { "Idempotency-Key": key },
    body: JSON.stringify({ action, expectedVersion }),
    signal,
  });
}
