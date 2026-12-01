"use client";

import { Fragment, useEffect, useState } from "react";
import { fetchOrderRecommendations, sendAdminAiChat, type OrderRecommendations } from "@/lib/api";

type Product = OrderRecommendations["products"][number];
type DraftRow = { id: number; name: string; quantity: number; source: "DEMO" | "LIVE"; rationale: string };
const DRAFT_KEY = "admin-order-draft-v1";

function nonnegative(value: string, fallback = 0): number {
  const parsed = Number(value);
  return Number.isFinite(parsed) ? Math.min(999999, Math.max(0, Math.trunc(parsed))) : fallback;
}

function csvCell(value: string | number): string {
  const plain = String(value);
  // Spreadsheet programs can interpret product names as formulas.
  const safe = /^[=+\-@\t\r]/.test(plain) ? "'" + plain : plain;
  return '"' + safe.replaceAll('"', '""') + '"';
}

export default function AdminOrderPage() {
  const [source, setSource] = useState<"DEMO" | "LIVE">("DEMO");
  const [lookbackDays, setLookbackDays] = useState(30);
  const [leadDays, setLeadDays] = useState(7);
  const [safetyDays, setSafetyDays] = useState(7);
  const filterKey = `${source}:${lookbackDays}:${leadDays}:${safetyDays}`;
  const [snapshot, setSnapshot] = useState<{ key: string; data: OrderRecommendations | null; error: string }>({ key: "", data: null, error: "" });
  const [counted, setCounted] = useState<Record<number, number>>({});
  const [incoming, setIncoming] = useState<Record<number, number>>({});
  const [productLead, setProductLead] = useState<Record<number, number>>({});
  const [minimum, setMinimum] = useState<Record<number, number>>({});
  const [pack, setPack] = useState<Record<number, number>>({});
  const [selected, setSelected] = useState<Record<number, boolean>>({});
  const [expanded, setExpanded] = useState<Record<number, boolean>>({});
  const [draft, setDraft] = useState<DraftRow[]>([]);
  const [draftSavedAt, setDraftSavedAt] = useState("");
  const [aiBusy, setAiBusy] = useState(false);
  const [aiAnswer, setAiAnswer] = useState<{ key: string; text: string }>({ key: "", text: "" });
  const loading = snapshot.key !== filterKey;
  const data = loading ? null : snapshot.data;
  const error = loading ? "" : snapshot.error;
  const shownAiAnswer = aiAnswer.key === filterKey ? aiAnswer.text : "";

  useEffect(() => {
    try {
      const saved = window.localStorage.getItem(DRAFT_KEY);
      if (saved) {
        const parsed: unknown = JSON.parse(saved);
        if (parsed && typeof parsed === "object" && "rows" in parsed && Array.isArray(parsed.rows)) {
          const valid = parsed.rows.filter((row: unknown): row is DraftRow =>
            !!row && typeof row === "object" && "id" in row && typeof row.id === "number"
            && "name" in row && typeof row.name === "string"
            && "quantity" in row && typeof row.quantity === "number" && Number.isFinite(row.quantity)
            && row.quantity > 0 && "source" in row && (row.source === "DEMO" || row.source === "LIVE")
            && "rationale" in row && typeof row.rationale === "string");
          const savedAt = "savedAt" in parsed && typeof parsed.savedAt === "string" ? parsed.savedAt : "";
          queueMicrotask(() => {
            setDraft(valid);
            setDraftSavedAt(savedAt);
          });
        }
      }
    } catch { /* A disabled storage or an old draft does not block recommendations. */ }
  }, []);

  useEffect(() => {
    let cancelled = false;
    void fetchOrderRecommendations(source, lookbackDays, leadDays, safetyDays)
      .then((result) => {
        if (!cancelled) {
          setSnapshot({ key: filterKey, data: result, error: "" });
          setSelected({});
          setAiAnswer({ key: "", text: "" });
        }
      })
      .catch((caught: unknown) => {
        if (!cancelled) setSnapshot({ key: filterKey, data: null, error: caught instanceof Error ? caught.message : "조회에 실패했습니다." });
      });
    return () => { cancelled = true; };
  }, [source, lookbackDays, leadDays, safetyDays, filterKey]);

  function proposal(product: Product) {
    const count = counted[product.id] ?? product.systemStock;
    const arriving = incoming[product.id] ?? 0;
    const lead = productLead[product.id] ?? leadDays;
    const minimumUnits = minimum[product.id] ?? 1;
    const packUnits = pack[product.id] ?? 1;
    const target = Math.ceil(product.soldQuantity / lookbackDays * (lead + safetyDays));
    const shortage = product.soldQuantity === 0 ? null : Math.max(0, target - count - arriving);
    const quantity = shortage == null || shortage === 0 ? shortage :
      Math.ceil(Math.max(shortage, minimumUnits) / packUnits) * packUnits;
    return { count, arriving, lead, minimumUnits, packUnits, target, shortage, quantity };
  }

  function saveDraft() {
    if (!data) return;
    const rows: DraftRow[] = data.products.filter((product) => selected[product.id]).flatMap((product) => {
      const plan = proposal(product);
      if (!plan.quantity || plan.quantity <= 0) return [];
      return [{
        id: product.id, name: product.name, quantity: plan.quantity, source,
        rationale: `기간 판매 ${product.soldQuantity}, 조회 ${lookbackDays}일, 조달 ${plan.lead}일, 안전 ${safetyDays}일, 목표 ${plan.target}, 검토 재고 ${plan.count}, 기간 내 입고 ${plan.arriving}, 부족 ${plan.shortage}, 최소 ${plan.minimumUnits}, 포장 ${plan.packUnits}`,
      }];
    });
    const savedAt = new Date().toISOString();
    setDraft(rows);
    setDraftSavedAt(savedAt);
    try { window.localStorage.setItem(DRAFT_KEY, JSON.stringify({ savedAt, rows })); }
    catch { /* Export remains available while the page is open. */ }
  }

  const eligible = data?.products.filter((product) => (proposal(product).quantity ?? 0) > 0) ?? [];
  const selectedCount = eligible.filter((product) => selected[product.id]).length;
  const allSelected = eligible.length > 0 && selectedCount === eligible.length;
  const partiallySelected = selectedCount > 0 && !allSelected;

  function toggleAll() {
    setSelected(Object.fromEntries(eligible.map((product) => [product.id, !allSelected])));
  }

  function exportDraft() {
    if (draft.length === 0) return;
    const lines = [["상품ID", "상품명", "제안수량", "출처", "계산근거"], ...draft.map((row) =>
      [row.id, row.name, row.quantity, row.source, row.rationale])];
    const csv = "\uFEFF" + lines.map((row) => row.map(csvCell).join(",")).join("\r\n");
    const url = URL.createObjectURL(new Blob([csv], { type: "text/csv;charset=utf-8" }));
    const anchor = document.createElement("a");
    anchor.href = url;
    anchor.download = "order-draft.csv";
    document.body.appendChild(anchor);
    anchor.click();
    anchor.remove();
    window.setTimeout(() => URL.revokeObjectURL(url), 1000);
  }

  async function explain() {
    if (!data || aiBusy) return;
    setAiBusy(true);
    setAiAnswer({ key: filterKey, text: "" });
    const rows = data.products.filter((product) => product.soldQuantity > 0)
      .sort((a, b) => (proposal(b).quantity ?? 0) - (proposal(a).quantity ?? 0))
      .slice(0, 10).map((product) => {
        const plan = proposal(product);
        return `${product.name} (#${product.id}): 판매 ${product.soldQuantity}개, 검토 재고 ${plan.count}개, 입고 ${plan.arriving}개, 목표 ${plan.target}개, 부족 ${plan.shortage}개, 포장 단위 반영 제안 ${plan.quantity}개`;
      });
    try {
      const response = await sendAdminAiChat([{ role: "user", content: `다음은 관리자 발주 초안 검토용 계산입니다. 실제 주문은 하지 않습니다. 수량을 바꾸지 말고 수치의 근거와 주의 사항을 설명하세요. ${source === "DEMO" ? "DEMO 구매는 시연용 기록입니다." : "LIVE 기록 기준입니다."} 조회 ${data.from} ~ ${data.until} 미만, 기간 ${lookbackDays}일, 안전 재고일 ${safetyDays}일. 근거 없는 수요 예측을 만들지 마세요.\n${rows.join("\n")}`.slice(0, 4000) }]);
      setAiAnswer({ key: filterKey, text: response.answer });
    } catch (caught) {
      setAiAnswer({ key: filterKey, text: caught instanceof Error ? caught.message : "AI 해설에 실패했습니다." });
    } finally {
      setAiBusy(false);
    }
  }

  return (
    <div className="min-h-screen bg-[#f5f4ef] px-4 py-7 md:px-8">
      <div className="mx-auto max-w-[1400px]">
        <p className="text-[10px] tracking-[0.16em] text-[#777]">ADMIN / ORDER PREVIEW</p>
        <h1 className="mt-2 text-3xl font-semibold">추가 발주량 제안</h1>
        <p className="mt-3 text-sm text-[#555]">판매 수량과 검토 재고로 발주 초안을 만듭니다. 실제 주문은 전송하지 않습니다.</p>

        <div className="mt-6 flex flex-wrap items-end gap-4 border border-[#deddd7] bg-white p-5 text-sm">
          <label>판매 데이터
            <select value={source} onChange={(event) => setSource(event.target.value as "DEMO" | "LIVE")} className="mt-2 block border border-[#ccc] p-2">
              <option value="DEMO">시연용 DEMO</option><option value="LIVE">실제 판매 LIVE</option>
            </select>
          </label>
          <label>판매 조회일
            <select value={lookbackDays} onChange={(event) => setLookbackDays(Number(event.target.value))} className="mt-2 block border border-[#ccc] p-2">
              <option value={7}>최근 7일</option><option value={30}>최근 30일</option><option value={90}>최근 90일</option><option value={365}>최근 365일</option>
            </select>
          </label>
          <label>기본 발주 소요일
            <input type="number" min={1} max={90} value={leadDays} onChange={(event) => setLeadDays(Math.min(90, nonnegative(event.target.value, 7) || 1))} className="mt-2 block w-24 border border-[#ccc] p-2" />
          </label>
          <label>안전 재고일
            <input type="number" min={0} max={90} value={safetyDays} onChange={(event) => setSafetyDays(Math.min(90, nonnegative(event.target.value, 7)))} className="mt-2 block w-24 border border-[#ccc] p-2" />
          </label>
        </div>

        {loading && <p className="mt-5 text-sm">판매량을 집계하는 중...</p>}
        {error && <p role="alert" className="mt-5 text-sm text-red-700">{error}</p>}
        {data && (
          <>
            <p className="mt-5 border border-[#c4b28a] bg-[#f7f1df] p-3 text-xs text-[#5c4b1f]">
              {source === "DEMO" ? "시연용 구매 기록 · DB 재고" : "LIVE 구매 기록 · DB 재고"} · 조회: {data.from.slice(0, 10)} ~ {data.until.slice(0, 10)} 미만 (Asia/Seoul). {data.note}
            </p>
            <p className="mt-4 text-xs text-[#555]">
              목표 재고 = 올림(기간 판매 ÷ 조회일 × (품목별 조달일 + 안전 재고일)).
              부족 수량 = max(0, 목표 재고 − 검토 재고 − 기간 내 입고).
              제안 수량은 부족할 때만 최소 주문수량 이상으로 포장 단위에 맞춰 올립니다.
            </p>
            <div className="mt-4 overflow-x-auto border border-[#deddd7] bg-white">
              <table className="w-full min-w-[920px] table-fixed text-left text-sm">
                <colgroup><col className="w-[9%]" /><col className="w-[25%]" /><col className="w-[10%]" /><col className="w-[10%]" /><col className="w-[12%]" /><col className="w-[12%]" /><col className="w-[12%]" /><col className="w-[10%]" /></colgroup>
                <thead className="bg-[#eee] text-[#555]"><tr>
                  <th scope="col" className="px-3 py-4"><label className="inline-flex items-center gap-1 whitespace-nowrap"><input type="checkbox" aria-label="전체선택" checked={allSelected} ref={(checkbox) => { if (checkbox) checkbox.indeterminate = partiallySelected; }} disabled={eligible.length === 0} onChange={toggleAll} />전체선택</label></th>
                  <th scope="col" className="px-3 py-4">상품</th><th scope="col" className="px-3 py-4">기간 판매</th>
                  <th scope="col" className="px-3 py-4">DB 재고</th><th scope="col" className="px-3 py-4">검토 재고</th>
                  <th scope="col" className="px-3 py-4">목표 / 부족</th><th scope="col" className="px-3 py-4">제안 수량</th><th scope="col" className="px-3 py-4">설정</th>
                </tr></thead>
                <tbody>
                  {data.products.map((product) => {
                    const plan = proposal(product);
                    return <Fragment key={product.id}><tr className="border-t border-[#eee]">
                      <td className="px-3 py-3"><input type="checkbox" aria-label={`${product.name} 초안에 추가`} checked={!!selected[product.id] && !!plan.quantity}
                        disabled={!plan.quantity} onChange={(event) => setSelected((current) => ({ ...current, [product.id]: event.target.checked }))} /></td>
                      <th scope="row" className="break-words px-3 py-3 text-left font-semibold">{product.name} <span className="whitespace-nowrap text-xs text-[#888]">#{product.id}</span></th>
                      <td className="px-3 py-3 tabular-nums">{product.soldQuantity.toLocaleString()}개</td>
                      <td className="px-3 py-3 tabular-nums">{product.systemStock.toLocaleString()}개</td>
                      <td className="px-3 py-3"><input aria-label={`${product.name} 검토 재고`} type="number" min={0} value={plan.count}
                        onChange={(event) => { setCounted((current) => ({ ...current, [product.id]: nonnegative(event.target.value) })); setAiAnswer({ key: "", text: "" }); }}
                        className="w-full min-w-[76px] rounded border border-[#ccc] px-2 py-2 text-sm tabular-nums" /></td>
                      <td className="px-3 py-3 tabular-nums">{plan.target.toLocaleString()} / {plan.shortage == null ? "—" : plan.shortage.toLocaleString()}</td>
                      <td className="px-3 py-3 text-base font-bold tabular-nums">{plan.quantity == null ? "자료 부족" : `${plan.quantity.toLocaleString()}개`}</td>
                      <td className="px-2 py-3"><button type="button" aria-label={`${product.name} 조건 설정`} aria-expanded={!!expanded[product.id]} onClick={() => setExpanded((current) => ({ ...current, [product.id]: !current[product.id] }))}
                        className="inline-flex min-h-9 w-full items-center justify-center whitespace-nowrap rounded border border-[#bbb] px-2 text-xs hover:bg-[#eee]">{expanded[product.id] ? "닫기" : "조건 설정"}</button></td>
                    </tr>{expanded[product.id] && <tr><td colSpan={8} className="bg-[#faf9f6] px-5 py-4"><div className="flex flex-wrap items-end gap-4 text-sm">
                      <label>기간 내 입고<input aria-label={`${product.name} 기간 내 입고`} type="number" min={0} value={plan.arriving}
                        onChange={(event) => { setIncoming((current) => ({ ...current, [product.id]: nonnegative(event.target.value) })); setAiAnswer({ key: "", text: "" }); }}
                        className="mt-1 block w-24 rounded border border-[#ccc] p-2" /></label>
                      <label>조달일<input aria-label={`${product.name} 조달일`} type="number" min={1} max={90} value={plan.lead}
                        onChange={(event) => { setProductLead((current) => ({ ...current, [product.id]: Math.min(90, Math.max(1, nonnegative(event.target.value))) })); setAiAnswer({ key: "", text: "" }); }}
                        className="mt-1 block w-24 rounded border border-[#ccc] p-2" /></label>
                      <label>최소 주문<input aria-label={`${product.name} 최소 주문`} type="number" min={1} value={plan.minimumUnits}
                        onChange={(event) => { setMinimum((current) => ({ ...current, [product.id]: Math.max(1, nonnegative(event.target.value)) })); setAiAnswer({ key: "", text: "" }); }}
                        className="mt-1 block w-24 rounded border border-[#ccc] p-2" /></label>
                      <label>포장 단위<input aria-label={`${product.name} 포장 단위`} type="number" min={1} value={plan.packUnits}
                        onChange={(event) => { setPack((current) => ({ ...current, [product.id]: Math.max(1, nonnegative(event.target.value)) })); setAiAnswer({ key: "", text: "" }); }}
                        className="mt-1 block w-24 rounded border border-[#ccc] p-2" /></label>
                    </div></td></tr>}</Fragment>;
                  })}
                </tbody>
              </table>
              {data.products.length === 0 && <p className="p-5 text-sm text-[#777]">판매 중인 상품이 없습니다.</p>}
            </div>
            <p className="mt-3 text-xs text-[#777]">
              검토 재고에는 DB 재고가 초기값으로 들어갑니다. 실사 수량으로 수정할 수 있으며 입고 예정에는 조달 기간 안에 도착할 물량만 입력합니다.
            </p>
            <section className="mt-6 border border-[#deddd7] bg-white p-5">
              <h2 className="text-base font-semibold">발주 초안 검토</h2>
              <p className="mt-2 text-xs text-[#666]">제안할 상품을 선택하고 초안을 저장하세요. 초안은 현재 브라우저에만 보관되며 CSV로 내려받을 수 있습니다.</p>
              <button type="button" onClick={saveDraft} disabled={selectedCount === 0} className="mt-4 inline-flex min-h-10 items-center justify-center whitespace-nowrap border border-black px-4 py-2 text-sm enabled:hover:bg-black enabled:hover:text-white disabled:opacity-40">선택한 품목으로 초안 저장</button>
              {draftSavedAt && <p className="mt-3 text-xs text-[#555]">저장 시각: {new Date(draftSavedAt).toLocaleString("ko-KR")} · {draft.length}개 품목</p>}
              {draft.length > 0 && (
                <>
                  <ul className="mt-3 space-y-2 text-xs">{draft.map((row) => <li key={row.id}>{row.name} · {row.quantity.toLocaleString()}개 · {row.source}</li>)}</ul>
                  <button type="button" onClick={exportDraft} className="mt-4 inline-flex min-h-10 items-center justify-center whitespace-nowrap bg-[#111] px-4 py-2 text-sm text-white">초안 CSV 내려받기</button>
                </>
              )}
            </section>
            <section className="mt-6 border border-[#deddd7] bg-white p-5">
              <h2 className="text-base font-semibold">AI 발주 검토</h2>
              <p className="mt-2 text-xs text-[#666]">표의 계산 결과를 설명합니다. 수량 계산이나 실제 주문은 수행하지 않습니다.</p>
              <button type="button" onClick={explain} disabled={aiBusy || !data.products.some((product) => product.soldQuantity > 0)}
                className="mt-4 inline-flex min-h-10 items-center justify-center whitespace-nowrap bg-[#111] px-4 py-2 text-sm text-white disabled:opacity-40">
                {aiBusy ? "분석 중..." : "AI 해설 보기"}
              </button>
              {shownAiAnswer && <p className="mt-4 whitespace-pre-wrap text-sm leading-6">{shownAiAnswer}</p>}
            </section>
          </>
        )}
      </div>
    </div>
  );
}
