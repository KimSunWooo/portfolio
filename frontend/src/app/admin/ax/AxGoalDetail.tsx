"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { ApiRequestError } from "@/lib/api";
import { formatAxWon } from "@/lib/axMoney";
import {
  getAxGoal, getAxSnapshot, listAxEvents, listAxInvocations, listAxReports, listAxTasks, sendAxCommand,
  type AxAction, type AxEvent, type AxGoal, type AxInvocation, type AxReport, type AxSnapshot, type AxTask,
  type SalesSnapshot,
} from "@/lib/axApi";
import {
  axButton, axErrorMessage, axStatusLabel, formatAxTime, isAxAccessError, isAxTemporaryReadError, isAxTerminal,
  retainAxRequest, sourceLabel, statusLabel,
} from "./presentation";

const actionLabel: Record<AxAction, string> = { PAUSE: "일시정지", RESUME: "재개", CANCEL: "취소" };

type GoalTrace = {
  tasks: AxTask[];
  invocations: AxInvocation[];
  events: AxEvent[];
  nextAfter: number | null;
  report?: AxReport;
  snapshot?: AxSnapshot;
};

interface PendingCommand {
  action: AxAction;
  version: number;
  key: string;
}

async function getTrace(goal: AxGoal, eventAfter: number, signal: AbortSignal): Promise<GoalTrace> {
  const [tasks, invocations, events, reports] = await Promise.all([
    listAxTasks(goal.goalId, goal.graphVersion, signal),
    listAxInvocations(goal.goalId, goal.rootTaskId, signal),
    listAxEvents(goal.goalId, eventAfter, signal),
    goal.status === "SUCCEEDED" ? listAxReports(goal.goalId, signal) : null,
  ]);
  const report = reports?.items.find((item) => item.type === "SALES_REPORT");
  if (!report) {
    return { tasks: tasks.items, invocations: invocations.items, events: events.items, nextAfter: events.nextAfter };
  }
  const { artifactId, hash } = report.payload.evidence;
  const snapshot = await getAxSnapshot(goal.goalId, artifactId, signal);
  if (snapshot.type !== "SALES_SNAPSHOT" || snapshot.artifactId !== artifactId || snapshot.hash !== hash) {
    throw new Error("매출 집계 근거를 확인할 수 없습니다.");
  }
  return { tasks: tasks.items, invocations: invocations.items, events: events.items, nextAfter: events.nextAfter, report, snapshot };
}

const number = new Intl.NumberFormat("ko-KR");

function Report({ report, snapshot }: { report: AxReport; snapshot: AxSnapshot }) {
  const { payload } = report;
  const { summary }: SalesSnapshot = payload;
  const metrics = [
    ["결제 완료 주문", `${number.format(summary.orderCount)}건`],
    ["판매 수량", `${number.format(summary.quantity)}개`],
    ["판매 금액", formatAxWon(summary.salesAmount)],
    ["취소 수량·금액", `${number.format(summary.cancelledQuantity)}개 · ${formatAxWon(summary.cancelledAmount)}`],
    ["환불 수량·금액", `${number.format(summary.refundedQuantity)}개 · ${formatAxWon(summary.refundedAmount)}`],
  ];

  return (
    <section aria-labelledby="report-heading" className="mt-5 border-t border-[#ddd] pt-4">
      <h3 id="report-heading" className="text-sm font-bold">매출 보고서</h3>
      <p className="mt-1 text-sm">{payload.from} ~ {payload.to} · {sourceLabel[payload.source]}</p>
      <p className="mt-1 text-xs text-[#555]">집계 기준 시각 <time dateTime={payload.asOf}>{formatAxTime(payload.asOf)}</time> (서울) · {payload.currency}</p>
      {payload.empty && <p className="mt-3 text-sm">선택 기간에 해당하는 구매 기록이 없습니다.</p>}
      <dl className="mt-3 grid gap-2 sm:grid-cols-2 xl:grid-cols-3">
        {metrics.map(([label, value]) => (
          <div key={label} className="border border-[#eee] p-2">
            <dt className="text-xs text-[#555]">{label}</dt>
            <dd className="mt-1 break-all text-sm font-semibold tabular-nums">{value}</dd>
          </div>
        ))}
      </dl>
      <details className="mt-3 text-xs text-[#555]">
        <summary className="cursor-pointer font-semibold">집계 스냅샷 근거</summary>
        <dl className="mt-2 space-y-1 break-all">
          <div><dt className="inline font-semibold">스냅샷 ID </dt><dd className="inline">{snapshot.artifactId}</dd></div>
          <div><dt className="inline font-semibold">스냅샷 해시 </dt><dd className="inline">{snapshot.hash}</dd></div>
          <div><dt className="inline font-semibold">보고서 ID </dt><dd className="inline">{report.artifactId}</dd></div>
          <div><dt className="inline font-semibold">집계 시각 </dt><dd className="inline">{formatAxTime(snapshot.payload.asOf)} (서울)</dd></div>
        </dl>
      </details>
    </section>
  );
}

function ExecutionTrace({ trace, eventAfter, setEventAfter }: {
  trace: GoalTrace;
  eventAfter: number;
  setEventAfter: (after: number) => void;
}) {
  const { nextAfter } = trace;
  return (
    <section aria-labelledby="trace-heading" className="mt-5 border-t border-[#ddd] pt-4">
      <h3 id="trace-heading" className="text-sm font-bold">실행 기록</h3>
      {trace.tasks.length === 0
        ? <p className="mt-2 text-xs text-[#555]">표시할 실행 단계가 없습니다.</p>
        : (
          <ul aria-label="실행 단계" className="mt-2 space-y-2 text-xs">
            {trace.tasks.map((task) => (
              <li key={task.taskId} className="break-all">
                {task.type} · {statusLabel[task.status]} · 시도 {task.attemptCount}회
                {task.errorCode && ` · ${task.errorCode}`}
              </li>
            ))}
          </ul>
        )}
      <h4 className="mt-3 text-xs font-semibold">도구 호출</h4>
      {trace.invocations.length === 0
        ? <p className="mt-1 text-xs text-[#555]">기록된 호출이 없습니다.</p>
        : (
          <ul aria-label="도구 호출" className="mt-1 space-y-2 text-xs">
            {trace.invocations.map((invocation) => (
              <li key={invocation.invocationId} className="border-l border-[#ddd] pl-2">
                <span className="font-semibold">{invocation.kind}</span> · {invocation.status} · 시도 {invocation.attemptNo}
                <span className="block text-[#555]">
                  {formatAxTime(invocation.startedAt)}{invocation.endedAt && ` ~ ${formatAxTime(invocation.endedAt)}`}
                </span>
              </li>
            ))}
          </ul>
        )}
      <h4 className="mt-3 text-xs font-semibold">상태 이력</h4>
      {trace.events.length === 0
        ? <p className="mt-1 text-xs text-[#555]">표시할 상태 이력이 없습니다.</p>
        : (
          <ol aria-label="상태 이력" className="mt-1 space-y-1 text-xs">
            {trace.events.map((event) => (
              <li key={event.seq}>{formatAxTime(event.at)} · {event.type}
                {event.toStatus && ` · ${statusLabel[event.toStatus]}`}{event.reason && ` · ${event.reason}`}
              </li>
            ))}
          </ol>
        )}
      {(eventAfter > 0 || nextAfter !== null) && (
        <div className="mt-2 flex flex-wrap gap-2">
          {eventAfter > 0 && <button type="button" className={axButton} onClick={() => setEventAfter(0)}>첫 이력 보기</button>}
          {nextAfter !== null && <button type="button" className={axButton} onClick={() => setEventAfter(nextAfter)}>다음 이력 보기</button>}
        </div>
      )}
    </section>
  );
}

export default function AxGoalDetail({ goalId, onStatus, onAccessLost }: {
  goalId: string;
  onStatus: (goal: AxGoal) => void;
  onAccessLost: (goalId: string) => void;
}) {
  const [goal, setGoal] = useState<AxGoal | null>(null);
  const [traceRead, setTraceRead] = useState<{ version: number; eventAfter: number; trace: GoalTrace } | null>(null);
  const [error, setError] = useState("");
  const [accessLost, setAccessLost] = useState(false);
  const [refresh, setRefresh] = useState(0);
  const [loadedRefresh, setLoadedRefresh] = useState(-1);
  const [eventAfter, setEventAfter] = useState(0);
  const [pendingCommand, setPendingCommand] = useState<PendingCommand | null>(null);
  const [sending, setSending] = useState(false);
  const [message, setMessage] = useState("");
  const [commandError, setCommandError] = useState("");
  const commandController = useRef<AbortController | null>(null);

  useEffect(() => () => commandController.current?.abort(), []);

  const discardDetail = useCallback(() => {
    commandController.current?.abort();
    commandController.current = null;
    setAccessLost(true);
    setGoal(null);
    setTraceRead(null);
    setSending(false);
    setPendingCommand(null);
    setMessage("");
    setCommandError("");
    onAccessLost(goalId);
  }, [goalId, onAccessLost]);

  useEffect(() => {
    if (accessLost) return;
    const controller = new AbortController();
    const { signal } = controller;
    let timer: ReturnType<typeof setTimeout> | undefined;

    async function poll() {
      let terminal = false;
      let retryRead = false;
      let accessDenied = false;
      try {
        const current = await getAxGoal(goalId, signal);
        if (signal.aborted) return;
        terminal = isAxTerminal(current.status);
        setGoal(current);
        setLoadedRefresh(refresh);
        onStatus(current);
        const result = await getTrace(current, eventAfter, signal);
        if (signal.aborted) return;
        setTraceRead({ version: current.version, eventAfter, trace: result });
        setError("");
      } catch (caught) {
        if (signal.aborted) return;
        setError(axErrorMessage(caught, "detail"));
        setTraceRead(null);
        accessDenied = isAxAccessError(caught);
        retryRead = isAxTemporaryReadError(caught);
        if (accessDenied) discardDetail();
      } finally {
        if (!signal.aborted && !accessDenied && (!terminal || retryRead)) {
          timer = setTimeout(poll, document.hidden ? 10_000 : 2_000);
        }
      }
    }

    void poll();
    return () => {
      controller.abort();
      clearTimeout(timer);
    };
  }, [accessLost, discardDetail, eventAfter, goalId, onStatus, refresh]);

  function refreshDetail() {
    setAccessLost(false);
    setRefresh((current) => current + 1);
  }

  async function control(action: AxAction) {
    if (!goal || error || accessLost || loadedRefresh !== refresh || commandController.current) return;
    const request = pendingCommand ?? { action, version: goal.version, key: crypto.randomUUID() };
    const controller = new AbortController();
    commandController.current = controller;
    setSending(true);
    setMessage("");
    setCommandError("");
    try {
      await sendAxCommand(goalId, request.action, request.version, request.key, controller.signal);
      if (controller.signal.aborted) return;
      setPendingCommand(null);
      setMessage(`${actionLabel[request.action]} 요청을 접수했습니다.`);
      setRefresh((current) => current + 1);
    } catch (caught) {
      if (controller.signal.aborted) return;
      const failure = axErrorMessage(caught, "command");
      if (isAxAccessError(caught)) {
        discardDetail();
        setError(failure);
      } else {
        setPendingCommand(retainAxRequest(caught) ? request : null);
        setCommandError(failure);
        if (caught instanceof ApiRequestError && caught.status === 409) refreshDetail();
      }
    } finally {
      if (!controller.signal.aborted) setSending(false);
      if (commandController.current === controller) commandController.current = null;
    }
  }

  const canControl = goal && !isAxTerminal(goal.status) && goal.control !== "CANCELLING" && goal.control !== "CANCELLED";
  const refreshing = loadedRefresh !== refresh;
  const trace = traceRead && goal?.version === traceRead.version && eventAfter === traceRead.eventAfter
    ? traceRead.trace : null;
  const actions: AxAction[] = goal?.control === "PAUSED" ? ["RESUME", "CANCEL"]
    : goal?.control === "PAUSING" ? ["CANCEL"] : ["PAUSE", "CANCEL"];

  return (
    <section aria-labelledby="goal-details" className="min-w-0 border border-[#deddd7] bg-white p-4 md:p-5">
      <div className="flex items-center justify-between gap-3">
        <h2 id="goal-details" className="text-base font-bold">업무 상세</h2>
        <button type="button" className={axButton} disabled={sending} onClick={refreshDetail}>상세 새로고침</button>
      </div>
      {!goal && !error && <p role="status" className="mt-3 text-sm text-[#555]">업무 상세를 불러오는 중…</p>}
      {error && <p role="alert" className="mt-3 text-sm text-[#992121]">{error}</p>}
      {goal && !accessLost && (
        <>
          <dl className="mt-3 grid gap-2 text-sm sm:grid-cols-2">
            <div><dt className="text-xs text-[#555]">상태</dt><dd className="font-semibold">{axStatusLabel(goal)}</dd></div>
            <div><dt className="text-xs text-[#555]">실행 기한</dt><dd>{formatAxTime(goal.deadline)} (서울)</dd></div>
            <div><dt className="text-xs text-[#555]">조회 기간</dt><dd>{goal.parameters.from} ~ {goal.parameters.to}</dd></div>
            <div><dt className="text-xs text-[#555]">구매 기록 출처</dt><dd>{sourceLabel[goal.parameters.source]}</dd></div>
          </dl>
          {goal.errorCode && <p className="mt-2 text-xs text-[#992121]">실행 종료 사유 {goal.errorCode}</p>}
          {canControl && !pendingCommand && (
            <div className="mt-3 flex flex-wrap gap-2">
              {actions.map((action) => (
                <button key={action} type="button" className={axButton} disabled={sending || refreshing || !!error}
                  onClick={() => void control(action)}>{actionLabel[action]}</button>
              ))}
            </div>
          )}
          {pendingCommand && (
            <button type="button" className={`mt-3 ${axButton}`} disabled={sending || refreshing || !!error}
              onClick={() => void control(pendingCommand.action)}>같은 {actionLabel[pendingCommand.action]} 요청 다시 시도</button>
          )}
          {sending && <p role="status" className="mt-2 text-xs">제어 요청을 보내는 중…</p>}
          {message && <p role="status" className="mt-2 text-xs">{message}</p>}
          {commandError && <p role="alert" className="mt-2 text-sm text-[#992121]">{commandError}</p>}
          {!trace && !error && <p role="status" className="mt-3 text-sm text-[#555]">실행 기록을 불러오는 중…</p>}
          {trace && (
            <>
              {trace.report && trace.snapshot && <Report report={trace.report} snapshot={trace.snapshot} />}
              {goal.status === "SUCCEEDED" && !trace.report && !error && (
                <p className="mt-3 text-sm text-[#555]">완료된 보고서를 불러오지 못했습니다. 상세를 새로고침해 주세요.</p>
              )}
              <ExecutionTrace trace={trace} eventAfter={eventAfter} setEventAfter={setEventAfter} />
            </>
          )}
        </>
      )}
    </section>
  );
}
