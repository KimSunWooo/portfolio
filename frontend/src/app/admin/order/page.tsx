"use client";

import { useEffect, useState } from "react";
import { fetchOrderRecommendations, sendAdminAiChat, type OrderRecommendations } from "@/lib/api";

export default function AdminOrderPage() {
  const [source, setSource] = useState<"DEMO" | "LIVE">("DEMO");
  const [lookbackDays, setLookbackDays] = useState(30);
  const [leadDays, setLeadDays] = useState(7);
  const [safetyDays, setSafetyDays] = useState(7);
  const filterKey = `${source}:${lookbackDays}:${leadDays}:${safetyDays}`;
  const [snapshot, setSnapshot] = useState<{ key: string; data: OrderRecommendations | null; error: string }>({ key: "", data: null, error: "" });
  const [counted, setCounted] = useState<Record<number, number>>({});
  const [incoming, setIncoming] = useState<Record<number, number>>({});
  const [aiBusy, setAiBusy] = useState(false);
  const [aiAnswer, setAiAnswer] = useState<{ key: string; text: string }>({ key: "", text: "" });
  const loading = snapshot.key !== filterKey;
  const data = loading ? null : snapshot.data;
  const error = loading ? "" : snapshot.error;
  const shownAiAnswer = aiAnswer.key === filterKey ? aiAnswer.text : "";

  useEffect(() => {
    let cancelled = false;
    void fetchOrderRecommendations(source, lookbackDays, leadDays, safetyDays)
      .then((result) => { if (!cancelled) { setSnapshot({ key: filterKey, data: result, error: "" }); setCounted({}); setIncoming({}); } })
      .catch((caught: unknown) => { if (!cancelled) setSnapshot({ key: filterKey, data: null, error: caught instanceof Error ? caught.message : "조회에 실패했습니다." }); });
    return () => { cancelled = true; };
  }, [source, lookbackDays, leadDays, safetyDays, filterKey]);

  async function explain() {
    if (!data || aiBusy) return;
    setAiBusy(true);
    setAiAnswer({ key: filterKey, text: "" });
    const rows = data.products.filter((product) => product.soldQuantity > 0).slice(0, 10).map((product) => {
      const count = counted[product.id] ?? product.systemStock;
      const arriving = incoming[product.id] ?? 0;
      const target = Math.ceil(product.soldQuantity / data.lookbackDays * (data.leadDays + data.safetyDays));
      return `${product.name} (#${product.id}): 판매 ${product.soldQuantity}개, 실사 ${count}개, 입고예정 ${arriving}개, 목표 ${target}개, 제안 ${Math.max(0, target - count - arriving)}개`;
    });
    try {
      const response = await sendAdminAiChat([{ role: "user", content: `다음은 관리자 발주 검토용 계산 결과입니다. 실제 주문은 하지 않습니다. 계산된 수량을 임의로 바꾸지 말고 주요 품목과 부족 가능성을 짧게 설명하세요. 판매 출처는 ${data.source}이며 DEMO는 시연용 기록입니다. 조회 기간 ${data.from} ~ ${data.until} 미만, 발주 소요일 ${data.leadDays}일, 안전 재고일 ${data.safetyDays}일입니다. 판매 이력만으로 수요를 확정할 수 없음을 밝혀 주세요.\n${rows.join("\n")}`.slice(0, 4000) }]);
      setAiAnswer({ key: filterKey, text: response.answer });
    } catch (caught) {
      setAiAnswer({ key: filterKey, text: caught instanceof Error ? caught.message : "AI 해설에 실패했습니다." });
    } finally {
      setAiBusy(false);
    }
  }

  return (
    <div className="min-h-screen bg-[#f5f4ef] px-4 py-7 md:px-8">
      <div className="mx-auto max-w-6xl">
        <p className="text-[10px] tracking-[0.16em] text-[#777]">ADMIN / ORDER PREVIEW</p>
        <h1 className="mt-2 text-3xl font-semibold">추가 발주량 제안</h1>
        <p className="mt-3 text-sm text-[#555]">판매 수량과 실사 재고로 발주 직전의 수량을 계산합니다. 실제 발주는 전송하지 않습니다.</p>

        <div className="mt-6 flex flex-wrap gap-4 border border-[#deddd7] bg-white p-5 text-xs">
          <label>판매 데이터
            <select value={source} onChange={(event) => setSource(event.target.value as "DEMO" | "LIVE")}
              className="mt-2 block border border-[#ccc] p-2">
              <option value="DEMO">시연용 DEMO</option><option value="LIVE">실제 판매 LIVE</option>
            </select>
          </label>
          <label>판매 조회일
            <select value={lookbackDays} onChange={(event) => setLookbackDays(Number(event.target.value))}
              className="mt-2 block border border-[#ccc] p-2">
              <option value={7}>최근 7일</option><option value={30}>최근 30일</option><option value={90}>최근 90일</option>
            </select>
          </label>
          <label>발주 소요일
            <input type="number" min={1} max={90} value={leadDays} onChange={(event) => setLeadDays(Number(event.target.value))}
              className="mt-2 block w-24 border border-[#ccc] p-2" />
          </label>
          <label>안전 재고일
            <input type="number" min={0} max={90} value={safetyDays} onChange={(event) => setSafetyDays(Number(event.target.value))}
              className="mt-2 block w-24 border border-[#ccc] p-2" />
          </label>
        </div>

        {loading && <p className="mt-5 text-sm">판매량을 집계하는 중...</p>}
        {error && <p role="alert" className="mt-5 text-sm text-red-700">{error}</p>}
        {data && (
          <>
            <p className="mt-5 border border-[#c4b28a] bg-[#f7f1df] p-3 text-xs text-[#5c4b1f]">
              {data.source === "DEMO" ? "시연용 구매 데이터" : "LIVE 구매 데이터"} · 조회: {data.from.slice(0, 10)} ~ {data.until.slice(0, 10)} 미만 (Asia/Seoul). {data.note}
            </p>
            <p className="mt-4 text-xs text-[#555]">
              계산: max(0, 올림(판매수량 ÷ 조회일 × (발주 소요일 + 안전 재고일)) − 실사 재고 − 입고 예정량). 판매 이력이 없으면 수량을 제안하지 않습니다.
            </p>
            <div className="mt-4 overflow-x-auto border border-[#deddd7] bg-white">
              <table className="w-full min-w-[850px] text-left text-xs">
                <thead className="bg-[#eee] text-[#555]"><tr>
                  <th className="p-3">상품</th><th className="p-3">기간 판매수량</th><th className="p-3">시스템 재고</th>
                  <th className="p-3">실사 재고</th><th className="p-3">입고 예정</th><th className="p-3">제안 발주수량</th>
                </tr></thead>
                <tbody>
                  {data.products.map((product) => {
                    const count = counted[product.id] ?? product.systemStock;
                    const arriving = incoming[product.id] ?? 0;
                    const target = Math.ceil(product.soldQuantity / data.lookbackDays * (data.leadDays + data.safetyDays));
                    const suggestion = product.soldQuantity === 0 ? null : Math.max(0, target - count - arriving);
                    return <tr key={product.id} className="border-t border-[#eee]">
                      <td className="p-3 font-semibold">{product.name} <span className="text-[#888]">#{product.id}</span></td>
                      <td className="p-3">{product.soldQuantity.toLocaleString()}개</td>
                      <td className="p-3">{product.systemStock.toLocaleString()}개</td>
                      <td className="p-3"><input aria-label={`${product.name} 실사 재고`} type="number" min={0} value={count}
                        onChange={(event) => setCounted((current) => ({ ...current, [product.id]: Math.max(0, Number(event.target.value)) }))}
                        className="w-24 border border-[#ccc] p-2" /></td>
                      <td className="p-3"><input aria-label={`${product.name} 입고 예정`} type="number" min={0} value={arriving}
                        onChange={(event) => setIncoming((current) => ({ ...current, [product.id]: Math.max(0, Number(event.target.value)) }))}
                        className="w-24 border border-[#ccc] p-2" /></td>
                      <td className="p-3 text-base font-bold">{suggestion == null ? "자료 부족" : `${suggestion.toLocaleString()}개`}</td>
                    </tr>;
                  })}
                </tbody>
              </table>
              {data.products.length === 0 && <p className="p-5 text-sm text-[#777]">판매 중인 상품이 없습니다.</p>}
            </div>
            <p className="mt-3 text-xs text-[#777]">실사 재고를 입력하기 전에는 시스템 재고를 임시로 사용합니다. 이 화면은 주문서를 저장하거나 발주를 실행하지 않습니다.</p>
            <div className="mt-6 border border-[#deddd7] bg-white p-5">
              <h2 className="text-base font-semibold">AI 발주 검토</h2>
              <p className="mt-2 text-xs text-[#666]">표에 표시된 수량을 근거로 설명을 생성합니다. 수량 계산은 위 공식에서 수행합니다.</p>
              <button type="button" onClick={explain} disabled={aiBusy || !data.products.some((product) => product.soldQuantity > 0)}
                className="mt-4 bg-[#111] px-4 py-2 text-xs text-white disabled:opacity-40">
                {aiBusy ? "분석 중..." : "AI 해설 보기"}
              </button>
              {shownAiAnswer && <p className="mt-4 whitespace-pre-wrap text-sm leading-6">{shownAiAnswer}</p>}
            </div>
          </>
        )}
      </div>
    </div>
  );
}
