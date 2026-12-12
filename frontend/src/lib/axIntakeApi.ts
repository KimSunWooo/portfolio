import { api, ApiRequestError, authorizedFetch } from "./api";
import { getAxActor, subscribeAxActor, type AxSource, type AxStatus } from "./axApi";

export type AxIntakeField = "from" | "to" | "source";
export type AxIntakeFields = { from?: string; to?: string; source?: AxSource };

export interface AxIntake {
  intakeId: string;
  state: "CLARIFY" | "CONFIRMABLE" | "CONFIRMED" | "REJECTED" | "EXPIRED";
  version: number;
  missing: AxIntakeField[];
  typedCandidate: {
    template: "SALES_REPORT_V1";
    from: string | null;
    to: string | null;
    source: AxSource | null;
  } | null;
  candidateHash: string | null;
  expiresAt: string;
  serverAnchorDate: string;
  clarificationCount: number;
  goalId: string | null;
  errorCode: string | null;
}

interface IntakeReceipt {
  goalId: string;
  rootTaskId: string;
  status: AxStatus;
  version: number;
}

export type AxIntakeCommand = { key: string } & (
  | { kind: "create"; text: string }
  | { kind: "clarify"; intakeId: string; version: number; fields: AxIntakeFields }
  | { kind: "confirm"; intakeId: string; version: number; candidateHash: string }
);

const base = "/api/admin/ax/goal-intakes";

function intakePath(intakeId: string) {
  return `${base}/${encodeURIComponent(intakeId)}`;
}

async function request<T>(path: string, signal: AbortSignal, command?: { key: string; body: unknown }) {
  const actor = getAxActor();
  const actorChange = new AbortController();
  const unsubscribe = subscribeAxActor(() => {
    if (getAxActor() !== actor) actorChange.abort();
  });
  const requestSignal = AbortSignal.any([signal, actorChange.signal]);
  try {
    const response = await authorizedFetch(api.getUri({ url: path }), {
      signal: requestSignal,
      cache: "no-store",
      ...(command && {
        method: "POST",
        headers: { "Idempotency-Key": command.key },
        body: JSON.stringify(command.body),
      }),
    });
    if (!response.ok) {
      const body = await response.json().catch(() => null) as { code?: unknown; message?: unknown } | null;
      const code = body?.code ?? body?.message;
      throw new ApiRequestError(typeof code === "string" && /^[A-Z][A-Z0-9_]*$/.test(code) ? code : "", "failed", response.status);
    }
    const result = await response.json() as T;
    requestSignal.throwIfAborted();
    return result;
  } catch (error) {
    requestSignal.throwIfAborted();
    throw error;
  } finally {
    unsubscribe();
  }
}

export function getAxIntake(intakeId: string, signal: AbortSignal) {
  return request<AxIntake>(intakePath(intakeId), signal);
}

export async function sendAxIntake(command: AxIntakeCommand, signal: AbortSignal): Promise<
  { kind: "candidate"; intake: AxIntake } | { kind: "created"; receipt: IntakeReceipt }
> {
  const { key } = command;
  switch (command.kind) {
    case "create":
      return { kind: "candidate", intake: await request<AxIntake>(base, signal, { key, body: { text: command.text } }) };
    case "clarify":
      return {
        kind: "candidate",
        intake: await request<AxIntake>(`${intakePath(command.intakeId)}/clarifications`, signal, {
          key, body: { version: command.version, fields: command.fields },
        }),
      };
    case "confirm":
      return {
        kind: "created",
        receipt: await request<IntakeReceipt>(`${intakePath(command.intakeId)}/confirm`, signal, {
          key, body: { version: command.version, candidateHash: command.candidateHash },
        }),
      };
  }
}
