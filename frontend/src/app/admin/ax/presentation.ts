import { ApiRequestError } from "@/lib/api";
import type { AxGoal, AxSource, AxStatus } from "@/lib/axApi";

export const axButton = "min-h-9 border border-[#ccc] bg-white px-3 text-xs font-semibold hover:border-[#111] disabled:opacity-50";

export const sourceLabel: Record<AxSource, string> = {
  DEMO: "시연용 구매 기록 (DEMO)",
  LIVE: "실제 구매 기록 (LIVE)",
};

export const statusLabel: Record<AxStatus, string> = {
  READY: "대기 중",
  RUNNING: "실행 중",
  BACKOFF: "재시도 대기 중",
  SUCCEEDED: "완료",
  FAILED: "실패",
  CANCELLED: "취소됨",
  EXPIRED: "기한 만료",
};

const terminalStatuses = new Set<AxStatus>(["SUCCEEDED", "FAILED", "CANCELLED", "EXPIRED"]);

export function isAxTerminal(status: AxStatus) {
  return terminalStatuses.has(status);
}

export function axStatusLabel(goal: AxGoal) {
  if (!isAxTerminal(goal.status)) {
    if (goal.control === "PAUSING") return "일시정지 처리 중";
    if (goal.control === "PAUSED") return "일시정지됨";
    if (goal.control === "CANCELLING") return "취소 처리 중";
  }
  return statusLabel[goal.status];
}

export function isAxAccessError(error: unknown) {
  return error instanceof ApiRequestError && (
    error.kind === "forbidden" || error.kind === "unauthenticated"
    || error.status === 403 || error.status === 404
  );
}

export function isAxTemporaryReadError(error: unknown) {
  return error instanceof ApiRequestError && (
    error.kind === "network" || error.kind === "recovery_failed" || (error.status ?? 0) >= 500
  );
}

export function retainAxRequest(error: unknown) {
  return !(error instanceof ApiRequestError && error.status && error.status < 500)
    && !(error instanceof ApiRequestError && error.kind === "forbidden");
}

export function axErrorMessage(error: unknown, area: "list" | "detail" | "create" | "command") {
  if (error instanceof ApiRequestError) {
    if (error.kind === "unauthenticated") return "로그인 상태를 확인할 수 없습니다. 다시 로그인해 주세요.";
    if (error.kind === "forbidden") return "이 업무 또는 구매 기록 출처에 접근할 권한이 없습니다.";
    if (error.status === 404 && (area === "detail" || area === "command")) return "업무를 찾을 수 없거나 현재 접근할 수 없습니다.";
    if (error.status === 404 || error.status === 503) return "현재 매출 보고 기능을 이용할 수 없습니다. 잠시 후 다시 시도해 주세요.";
    if (error.message === "IDEMPOTENCY_CONFLICT") return "동일한 요청 키가 다른 내용에 사용됐습니다. 요청 내용을 다시 확인해 주세요.";
    if (error.status === 409) return "업무 상태가 변경됐습니다. 최신 상태를 확인해 주세요.";
    if (error.status === 429) return "요청이 너무 많습니다. 잠시 후 다시 시도해 주세요.";
    if (error.status === 400 || error.status === 422) return "요청 값이 허용된 범위를 벗어났습니다.";
  }
  if (area === "create" || area === "command") return "요청 처리 결과를 확인하지 못했습니다. 같은 요청을 다시 시도할 수 있습니다.";
  return area === "list" ? "업무 목록을 불러오지 못했습니다." : "업무 상태 또는 결과를 불러오지 못했습니다.";
}

const seoulTime = new Intl.DateTimeFormat("ko-KR", {
  timeZone: "Asia/Seoul",
  dateStyle: "medium",
  timeStyle: "medium",
});

export function formatAxTime(value: string) {
  return seoulTime.format(new Date(value));
}
