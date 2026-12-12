"use client";

import { useCallback, useEffect, useRef, useState, useSyncExternalStore, type FormEvent } from "react";
import { ApiRequestError } from "@/lib/api";
import { createSalesReport, getAxActor, listAxGoals, subscribeAxActor, type AxGoal, type AxSource, type SalesReportParameters } from "@/lib/axApi";
import AxGoalDetail from "./AxGoalDetail";
import AxIntakeForm from "./AxIntakeForm";
import { axButton, axErrorMessage, axStatusLabel, isAxAccessError, retainAxRequest, sourceLabel } from "./presentation";

const emptyForm: SalesReportParameters = { from: "", to: "", source: "DEMO" };
const seoulDate = new Intl.DateTimeFormat("en-CA", {
  timeZone: "Asia/Seoul", year: "numeric", month: "2-digit", day: "2-digit",
});

function validatePeriod({ from, to }: SalesReportParameters) {
  if (!from || !to || from > to) return "종료일은 시작일과 같거나 이후여야 합니다.";
  if (to > seoulDate.format(new Date())) return "종료일은 서울 기준 오늘까지 선택할 수 있습니다.";
  if (Date.parse(to) - Date.parse(from) >= 31 * 86_400_000) return "양끝 날짜를 포함해 최대 31일까지 조회할 수 있습니다.";
  return "";
}

interface PendingSubmission {
  parameters: SalesReportParameters;
  key: string;
}

const inputClass = "mt-1 min-h-10 w-full border border-[#ccc] bg-white px-2 text-sm disabled:opacity-60";

export default function AxPage() {
  const actor = useSyncExternalStore(subscribeAxActor, getAxActor, () => null);
  return actor ? <AxWorkspace key={actor} /> : null;
}

function AxWorkspace() {
  const [form, setForm] = useState(emptyForm);
  const [pendingSubmission, setPendingSubmission] = useState<PendingSubmission | null>(null);
  const [saving, setSaving] = useState(false);
  const [formError, setFormError] = useState("");
  const [goals, setGoals] = useState<AxGoal[]>([]);
  const [nextCursor, setNextCursor] = useState<string | null>(null);
  const [listing, setListing] = useState(true);
  const [listError, setListError] = useState("");
  const [listQuery, setListQuery] = useState<{ cursor?: string }>({});
  const [selected, setSelected] = useState<string | null>(null);
  const submitController = useRef<AbortController | null>(null);

  useEffect(() => () => submitController.current?.abort(), []);

  useEffect(() => {
    const controller = new AbortController();
    void listAxGoals(controller.signal, listQuery.cursor).then((page) => {
      if (controller.signal.aborted) return;
      setGoals((current) => {
        const previous = new Map(current.map((goal) => [goal.goalId, goal]));
        if (listQuery.cursor) return [...current, ...page.items.filter((goal) => !previous.has(goal.goalId))];
        return page.items.map((goal) => {
          const stored = previous.get(goal.goalId);
          return stored && stored.version > goal.version ? stored : goal;
        });
      });
      setNextCursor(page.nextCursor);
      setListError("");
    }).catch((error: unknown) => {
      if (controller.signal.aborted) return;
      setListError(axErrorMessage(error, "list"));
      if (isAxAccessError(error)) {
        setGoals([]);
        setNextCursor(null);
        setSelected(null);
      }
    }).finally(() => {
      if (!controller.signal.aborted) setListing(false);
    });
    return () => controller.abort();
  }, [listQuery]);

  function loadList(cursor?: string) {
    setListing(true);
    setListError("");
    setListQuery({ cursor });
  }

  const updateListGoal = useCallback((updated: AxGoal) => {
    setGoals((current) => current.map((goal) => goal.goalId === updated.goalId && goal.version <= updated.version
      ? updated : goal));
  }, []);

  const forgetListGoal = useCallback((goalId: string) => {
    setGoals((current) => current.filter((goal) => goal.goalId !== goalId));
  }, []);

  async function register(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (submitController.current) return;
    const invalidPeriod = pendingSubmission ? "" : validatePeriod(form);
    if (invalidPeriod) {
      setFormError(invalidPeriod);
      return;
    }
    const submission = pendingSubmission ?? { parameters: form, key: crypto.randomUUID() };
    const controller = new AbortController();
    submitController.current = controller;
    setSaving(true);
    setFormError("");
    try {
      const receipt = await createSalesReport(submission.parameters, submission.key, controller.signal);
      if (controller.signal.aborted) return;
      setPendingSubmission(null);
      setSelected(receipt.goalId);
      loadList();
    } catch (error) {
      if (controller.signal.aborted) return;
      setPendingSubmission(retainAxRequest(error) ? submission : null);
      setFormError(axErrorMessage(error, "create"));
      if (error instanceof ApiRequestError && (error.status === 404 || error.status === 503)) loadList();
    } finally {
      if (!controller.signal.aborted) setSaving(false);
      if (submitController.current === controller) submitController.current = null;
    }
  }

  const formUnavailable = (listing || !!listError) && goals.length === 0;
  const today = seoulDate.format(new Date());

  return (
    <div className="min-h-[calc(100vh-60px)] bg-[#f5f4ef] px-4 py-6 md:px-8 md:py-8">
      <div className="mx-auto max-w-6xl">
        <header className="border-b border-[#202020] pb-5">
          <h1 className="text-[clamp(30px,5vw,54px)] font-bold tracking-[-0.05em]">매출 보고 업무</h1>
          <p className="mt-2 text-sm text-[#555]">기간과 구매 기록 출처를 선택해 보고서를 생성합니다. 모델 호출 0회 · 모델 비용 0원</p>
        </header>

        <section aria-labelledby="new-report" className="mt-6 border border-[#deddd7] bg-white p-4 md:p-5">
          <h2 id="new-report" className="text-base font-bold">보고서 등록</h2>
          <p className="mt-1 text-xs text-[#555]">서울 날짜 기준으로 시작일과 종료일을 포함해 최대 31일까지 조회합니다.</p>
          <form onSubmit={register} className="mt-4 space-y-3">
            <fieldset disabled={saving || pendingSubmission !== null || formUnavailable} className="grid gap-3 sm:grid-cols-3">
              <label className="text-xs font-semibold">시작일
                <input className={inputClass} type="date" required value={form.from} min="1000-01-01" max={form.to || today}
                  onChange={(event) => setForm({ ...form, from: event.target.value })} />
              </label>
              <label className="text-xs font-semibold">종료일
                <input className={inputClass} type="date" required value={form.to} min={form.from || "1000-01-01"} max={today}
                  onChange={(event) => setForm({ ...form, to: event.target.value })} />
              </label>
              <label className="text-xs font-semibold">구매 기록 출처
                <select className={inputClass} value={form.source}
                  onChange={(event) => setForm({ ...form, source: event.target.value as AxSource })}>
                  <option value="DEMO">{sourceLabel.DEMO}</option>
                  <option value="LIVE">{sourceLabel.LIVE}</option>
                </select>
              </label>
            </fieldset>
            {formError && <p role="alert" className="text-sm text-[#992121]">{formError}</p>}
            <div className="flex flex-wrap items-center gap-2">
              <button type="submit" disabled={saving || formUnavailable} className="min-h-9 bg-[#111] px-3 text-xs font-semibold text-white disabled:opacity-50">
                {saving ? "접수 확인 중…" : pendingSubmission ? "같은 등록 요청 다시 시도" : "매출 보고 등록"}
              </button>
              {pendingSubmission && (
                <button
                  type="button"
                  disabled={saving || formUnavailable}
                  className={axButton}
                  onClick={() => { setPendingSubmission(null); setForm(emptyForm); setFormError(""); }}
                >
                  새 작업 입력
                </button>
              )}
            </div>
          </form>
        </section>

        <AxIntakeForm onCreated={(goalId) => {
          setSelected(goalId);
          loadList();
        }} />

        <div className="mt-5 grid items-start gap-5 lg:grid-cols-[minmax(0,1fr)_minmax(0,2fr)]">
          <section aria-labelledby="goal-list" className="border border-[#deddd7] bg-white p-4">
            <div className="flex items-center justify-between gap-3">
              <h2 id="goal-list" className="text-base font-bold">내 매출 보고 업무</h2>
              <button type="button" className={axButton} disabled={listing} onClick={() => loadList()}>목록 새로고침</button>
            </div>
            {listing && <p role="status" className="mt-3 text-sm text-[#555]">업무 목록을 불러오는 중…</p>}
            {listError && <p role="alert" className="mt-3 text-sm text-[#992121]">{listError}</p>}
            {!listing && !listError && goals.length === 0 && <p className="mt-3 text-sm text-[#555]">등록된 업무가 없습니다.</p>}
            {goals.length > 0 && (
              <ul className="mt-3 divide-y divide-[#eee]">
                {goals.map((goal) => (
                  <li key={goal.goalId}>
                    <button
                      type="button"
                      aria-pressed={selected === goal.goalId}
                      onClick={() => setSelected(goal.goalId)}
                      className="block w-full px-2 py-3 text-left hover:bg-[#faf9f6] aria-pressed:bg-[#f0eee6]"
                    >
                      <span className="block text-sm font-semibold">{goal.parameters.from} ~ {goal.parameters.to}</span>
                      <span className="block text-xs text-[#555]">{sourceLabel[goal.parameters.source]} · {axStatusLabel(goal)}</span>
                    </button>
                  </li>
                ))}
              </ul>
            )}
            {nextCursor && <button type="button" className={`mt-3 ${axButton}`} disabled={listing} onClick={() => loadList(nextCursor)}>업무 더 보기</button>}
          </section>

          {selected
            ? <AxGoalDetail key={selected} goalId={selected} onStatus={updateListGoal} onAccessLost={forgetListGoal} />
            : <p className="border border-[#deddd7] bg-white p-4 text-sm text-[#555]">업무를 선택하면 진행 상태와 결과를 볼 수 있습니다.</p>}
        </div>
      </div>
    </div>
  );
}
