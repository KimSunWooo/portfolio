import { useEffect, useRef, useState, type FormEvent } from "react";
import { ApiRequestError } from "@/lib/api";
import { getAxIntake, sendAxIntake, type AxIntake, type AxIntakeCommand, type AxIntakeFields } from "@/lib/axIntakeApi";
import { axButton, formatAxTime, isAxAccessError, retainAxRequest, sourceLabel } from "./presentation";

const clarificationLimit = 3;
const expiresMessage = "접수 기한이 지났습니다. 새로 접수해 주세요.";
const inputClass = "mt-1 min-h-10 w-full border border-[#ccc] bg-white px-2 text-sm disabled:opacity-60";
const submitClass = "min-h-9 bg-[#111] px-3 text-xs font-semibold text-white disabled:opacity-50";
const retryLabel = {
  create: "같은 접수 요청 다시 시도",
  clarify: "같은 보완 요청 다시 시도",
  confirm: "같은 시작 요청 다시 시도",
};

function intakeError(error: unknown, reading: boolean) {
  if (error instanceof ApiRequestError) {
    if (error.kind === "unauthenticated" || error.status === 401) return "로그인 상태를 확인할 수 없습니다. 다시 로그인해 주세요.";
    if (error.kind === "forbidden" || error.status === 403) return "자연어 접수 또는 구매 기록 출처에 접근할 권한이 없습니다.";
    if (error.status === 404) return "현재 자연어 접수를 이용할 수 없습니다. 기간과 출처를 직접 선택해 보고서를 등록할 수 있습니다.";
    if (error.status === 410) return expiresMessage;
    if (error.message === "POLICY_CHANGED") return "접수 권한이 변경됐습니다. 새로 접수해 주세요.";
    if (error.message === "IDEMPOTENCY_CONFLICT") return "같은 요청 키에 다른 내용이 접수됐습니다. 새로 접수해 주세요.";
    if (error.status === 429) return "접수 요청 한도에 도달했습니다. 잠시 후 다시 시도해 주세요.";
    if (error.message === "UNSUPPORTED_INTENT") return "매출 보고 요청만 접수할 수 있습니다.";
    if (error.status === 400 || error.status === 422) return "매출 보고의 기간과 구매 기록 출처를 다시 확인해 주세요.";
    if (error.status === 503) return "자연어 접수가 일시적으로 지연되고 있습니다. 잠시 후 다시 시도해 주세요.";
  }
  return reading ? "최신 접수 후보를 불러오지 못했습니다." : "요청 처리 결과를 확인하지 못했습니다. 같은 요청을 다시 시도할 수 있습니다.";
}

function invalidatesIntake(error: unknown) {
  return isAxAccessError(error) || (error instanceof ApiRequestError && (
    error.status === 401 || error.status === 410 || error.message === "POLICY_CHANGED" || error.message === "IDEMPOTENCY_CONFLICT"
  ));
}

export default function AxIntakeForm({ onCreated }: { onCreated: (goalId: string) => void }) {
  const [text, setText] = useState("");
  const [intake, setIntake] = useState<AxIntake | null>(null);
  const [fields, setFields] = useState<AxIntakeFields>({});
  const [pending, setPending] = useState<AxIntakeCommand | null>(null);
  const [refreshId, setRefreshId] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [feedback, setFeedback] = useState("");
  const request = useRef<AbortController | null>(null);

  useEffect(() => () => request.current?.abort(), []);

  useEffect(() => {
    if (!intake) return;
    const timer = window.setTimeout(() => {
      setIntake(null);
      setFields({});
      // An already submitted confirmation may have committed before this deadline.
      setPending((current) => current?.kind === "confirm" ? current : null);
      setFeedback(expiresMessage);
    }, Date.parse(intake.expiresAt) - Date.now());
    return () => window.clearTimeout(timer);
  }, [intake]);

  function resetIntake() {
    setText("");
    setIntake(null);
    setFields({});
    setPending(null);
    setRefreshId(null);
    setFeedback("");
  }

  function showCandidate(result: AxIntake, refreshed: boolean) {
    resetIntake();
    if (result.state === "CONFIRMED" && result.goalId) {
      onCreated(result.goalId);
    } else if (result.state === "EXPIRED" || Date.parse(result.expiresAt) <= Date.now()) {
      setFeedback(expiresMessage);
    } else if (result.state === "CLARIFY" || result.state === "CONFIRMABLE") {
      setIntake(result);
      if (refreshed) setFeedback("접수 후보가 변경됐습니다. 최신 내용을 다시 확인해 주세요.");
    } else {
      setFeedback("매출 보고 요청을 접수할 수 없습니다.");
    }
  }

  async function run(operation: AxIntakeCommand | { kind: "read"; intakeId: string }) {
    if (request.current) return;
    const controller = new AbortController();
    const { signal } = controller;
    const cancelled = (error: unknown) => signal.aborted || (error instanceof DOMException && error.name === "AbortError");
    request.current = controller;
    setBusy(true);
    setFeedback("");

    async function refresh(intakeId: string) {
      setIntake(null);
      setFields({});
      setPending(null);
      setRefreshId(intakeId);
      try {
        const latest = await getAxIntake(intakeId, signal);
        if (!signal.aborted) showCandidate(latest, true);
      } catch (error) {
        if (cancelled(error)) return;
        if (invalidatesIntake(error)) resetIntake();
        setFeedback(intakeError(error, true));
      }
    }

    try {
      if (operation.kind === "read") {
        await refresh(operation.intakeId);
        return;
      }
      setPending(operation);
      if (operation.kind === "create") setText("");
      const result = await sendAxIntake(operation, signal);
      if (signal.aborted) return;
      if (result.kind === "created") {
        resetIntake();
        onCreated(result.receipt.goalId);
      } else {
        showCandidate(result.intake, false);
      }
    } catch (error) {
      if (cancelled(error)) return;
      if (invalidatesIntake(error)) {
        resetIntake();
      } else if (operation.kind !== "create" && error instanceof ApiRequestError && error.status === 409) {
        await refresh(operation.intakeId);
        return;
      } else if (operation.kind === "clarify" && error instanceof ApiRequestError && error.status === 429) {
        resetIntake();
        setFeedback("보완 요청 한도에 도달했습니다. 새로 접수해 주세요.");
        return;
      } else if (!retainAxRequest(error)) {
        setPending(null);
      }
      setFeedback(intakeError(error, false));
    } finally {
      if (!signal.aborted) setBusy(false);
      request.current = null;
    }
  }

  function create(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (pending) return;
    if (!text.trim() || Array.from(text).length > 500) {
      setFeedback("요청을 1자 이상 500자 이하로 입력해 주세요.");
      return;
    }
    void run({ kind: "create", text, key: crypto.randomUUID() });
  }

  function clarify(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (pending || !intake || intake.state !== "CLARIFY" || intake.clarificationCount >= clarificationLimit
      || Date.parse(intake.expiresAt) <= Date.now() || intake.missing.some((field) => !fields[field])) return;
    const submitted = Object.fromEntries(intake.missing.map((field) => [field, fields[field]]));
    void run({ kind: "clarify", intakeId: intake.intakeId, version: intake.version, fields: submitted, key: crypto.randomUUID() });
  }

  function confirm() {
    if (pending || !intake || intake.state !== "CONFIRMABLE" || !intake.candidateHash
      || Date.parse(intake.expiresAt) <= Date.now()) return;
    void run({ kind: "confirm", intakeId: intake.intakeId, version: intake.version,
      candidateHash: intake.candidateHash, key: crypto.randomUUID() });
  }

  const candidate = intake?.typedCandidate;
  const reviewReady = intake?.state === "CONFIRMABLE" && intake.candidateHash && candidate?.from && candidate.to && candidate.source;

  return (
    <section aria-labelledby="ax-intake-title" className="mt-6 border border-[#deddd7] bg-white p-4 md:p-5">
      <h2 id="ax-intake-title" className="text-base font-bold">자연어로 매출 보고 요청</h2>
      {!intake && !pending && !refreshId && (
        <form onSubmit={create} className="mt-3 space-y-3">
          <label className="block text-xs font-semibold">매출 보고 요청
            <textarea className={`${inputClass} block py-2`} rows={3} required disabled={busy} value={text}
              placeholder="지난주 시연용 구매 기록의 매출을 알려줘" onChange={(event) => setText(event.target.value)} />
          </label>
          <button type="submit" className={submitClass} disabled={busy}>접수 후보 확인</button>
        </form>
      )}
      {intake && (
        <dl className="mt-3 grid gap-2 text-sm sm:grid-cols-2">
          {candidate?.from && candidate?.to && <div><dt className="font-semibold">조회 기간</dt><dd>{candidate.from} ~ {candidate.to}</dd></div>}
          {candidate?.source && <div><dt className="font-semibold">구매 기록 출처</dt><dd>{sourceLabel[candidate.source]}</dd></div>}
          <div><dt className="font-semibold">최초 접수 기준일 (서울)</dt><dd>{intake.serverAnchorDate}</dd></div>
          <div><dt className="font-semibold">접수 만료 시각 (서울)</dt><dd><time dateTime={intake.expiresAt}>{formatAxTime(intake.expiresAt)}</time></dd></div>
        </dl>
      )}
      {intake?.state === "CLARIFY" && (
        <form onSubmit={clarify} className="mt-3 space-y-3">
          <p className="text-xs text-[#555]">보완 {intake.clarificationCount}/{clarificationLimit}회 사용</p>
          {intake.clarificationCount >= clarificationLimit ? <p className="text-sm">보완 한도에 도달했습니다. 새로 접수해 주세요.</p> : (
            <>
              <fieldset disabled={busy || pending !== null} className="grid gap-3 sm:grid-cols-3">
                {intake.missing.includes("from") && <label className="text-xs font-semibold">시작일
                  <input className={inputClass} type="date" required min="1000-01-01" max={fields.to || candidate?.to || intake.serverAnchorDate}
                    value={fields.from ?? ""} onChange={(event) => setFields({ ...fields, from: event.target.value })} />
                </label>}
                {intake.missing.includes("to") && <label className="text-xs font-semibold">종료일
                  <input className={inputClass} type="date" required min={fields.from || candidate?.from || "1000-01-01"}
                    max={intake.serverAnchorDate} value={fields.to ?? ""} onChange={(event) => setFields({ ...fields, to: event.target.value })} />
                </label>}
                {intake.missing.includes("source") && <label className="text-xs font-semibold">구매 기록 출처
                  <select className={inputClass} required value={fields.source ?? ""} onChange={(event) => {
                    const source = event.target.value;
                    setFields({ ...fields, source: source === "DEMO" || source === "LIVE" ? source : undefined });
                  }}>
                    <option value="">출처를 선택해 주세요</option>
                    <option value="DEMO">{sourceLabel.DEMO}</option>
                    <option value="LIVE">{sourceLabel.LIVE}</option>
                  </select>
                </label>}
              </fieldset>
              {!pending && <button type="submit" className={submitClass} disabled={busy}>누락 정보 보완</button>}
            </>
          )}
        </form>
      )}
      {reviewReady && (
        <div className="mt-3 space-y-3">
          <p className="text-xs text-[#555]">조회 기간 최대 31일 · 시작 후 업무 기한 90초 · 실행 최대 3시도 · 집계 읽기 최대 2회 · 모델 호출 0회 · 모델 비용 0원</p>
          {!pending && <button type="button" className={submitClass} disabled={busy} onClick={confirm}>확인하고 매출 보고 시작</button>}
        </div>
      )}
      {busy && <p role="status" className="mt-3 text-sm text-[#555]">접수 상태를 확인하는 중…</p>}
      {feedback && <p role="alert" className="mt-3 text-sm text-[#992121]">{feedback}</p>}
      {(intake || pending || refreshId) && (
        <div className="mt-3 flex flex-wrap gap-2">
          {pending && <button type="button" className={submitClass} disabled={busy} onClick={() => void run(pending)}>{retryLabel[pending.kind]}</button>}
          {refreshId && <button type="button" className={axButton} disabled={busy}
            onClick={() => void run({ kind: "read", intakeId: refreshId })}>최신 후보 다시 불러오기</button>}
          {pending?.kind !== "confirm" && <button type="button" className={axButton} disabled={busy} onClick={resetIntake}>새 요청 입력</button>}
        </div>
      )}
    </section>
  );
}
