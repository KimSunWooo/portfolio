"use client";

import { useEffect, useState } from "react";
import Link from "next/link";
import { fetchPurchaseOrderDetails, type PurchaseOrderDetails } from "@/lib/api";
const EMPTY_FILTER: string[] = [];

export default function PurchaseOrderDetailTable({ from, to, recordSource, products = EMPTY_FILTER, categories = EMPTY_FILTER,
  ageBands = EMPTY_FILTER, reloadKey = 0, dashboard = false }: {
  from: string; to: string; recordSource: string;
  products?: string[]; categories?: string[]; ageBands?: string[];
  reloadKey?: number; dashboard?: boolean;
}) {
  const key = [from, to, recordSource, products.join("\0"), categories.join("\0"), ageBands.join("\0")].join("|");
  const [pageState, setPageState] = useState({ key, page: 0 });
  const page = pageState.key === key ? pageState.page : 0;
  const requestKey = `${key}:${page}:${reloadKey}`;
  const [snapshot, setSnapshot] = useState<{ key: string; data: PurchaseOrderDetails | null; error: string }>(
    { key: "", data: null, error: "" });
  const loading = snapshot.key !== requestKey;
  const data = loading ? null : snapshot.data;

  useEffect(() => {
    let cancelled = false;
    void fetchPurchaseOrderDetails({ from, to, recordSource, page, products, categories, ageBands })
      .then((result) => { if (!cancelled) setSnapshot({ key: requestKey, data: result, error: "" }); })
      .catch((error: unknown) => { if (!cancelled) setSnapshot({ key: requestKey, data: null,
        error: error instanceof Error ? error.message : "구매 내역 조회에 실패했습니다." }); });
    return () => { cancelled = true; };
  }, [requestKey, from, to, recordSource, page, products, categories, ageBands]);

  return (
    <section className="min-w-0 overflow-hidden border border-black/10 bg-white p-4 md:p-5" aria-label="상세 구매내역">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h3 className="text-base font-semibold">상세 구매내역</h3>
          <p className="mt-1 text-xs text-[#666]">{from} ~ {to} · {data?.total.toLocaleString("ko-KR") ?? "—"}건 · 결제 완료 항목 기준</p>
        </div>
        {dashboard && <Link href="/admin/purchases" className="inline-flex min-h-10 items-center whitespace-nowrap border border-black px-3 py-2 text-sm hover:bg-black hover:text-white">구매 분석 보기</Link>}
      </div>
      {loading && <p className="mt-4 text-sm">구매내역을 불러오는 중…</p>}
      {!loading && snapshot.error && <p role="alert" className="mt-4 text-sm text-red-700">{snapshot.error}</p>}
      {data && <>
        <div className="mt-4 overflow-x-auto">
          <table className="w-full min-w-[760px] text-left text-sm">
            <thead className="border-b border-black/15 bg-[#faf9f6] text-[#555]"><tr>
              <th scope="col" className="px-3 py-3">구매일시</th><th scope="col" className="px-3 py-3">주문번호</th>
              <th scope="col" className="px-3 py-3">구매 상품</th><th scope="col" className="px-3 py-3">수량</th>
              <th scope="col" className="px-3 py-3">판매금액</th><th scope="col" className="px-3 py-3">출처</th>
            </tr></thead>
            <tbody>
              {data.rows.map((row) => <tr key={row.orderKey} className="border-b border-black/10">
                <td className="whitespace-nowrap px-3 py-3 tabular-nums">{row.purchasedAt.replace("T", " ").slice(0, 16)}</td>
                <td className="max-w-32 truncate px-3 py-3 text-xs" title={row.orderKey}>{row.orderKey}</td>
                <td className="max-w-64 break-words px-3 py-3">{row.products}</td>
                <td className="whitespace-nowrap px-3 py-3 tabular-nums">{row.quantity.toLocaleString("ko-KR")}개</td>
                <td className="whitespace-nowrap px-3 py-3 tabular-nums">₩{row.salesAmount.toLocaleString("ko-KR")}</td>
                <td className="px-3 py-3">{row.recordSource}</td>
              </tr>)}
              {data.rows.length === 0 && <tr><td colSpan={6} className="px-3 py-6 text-[#777]">조건에 맞는 구매내역이 없습니다.</td></tr>}
            </tbody>
          </table>
        </div>
        <div className="mt-4 flex items-center justify-end gap-3 text-sm">
          <button type="button" className="min-h-10 whitespace-nowrap border border-black/20 px-4 py-2 disabled:opacity-40" disabled={page === 0}
            onClick={() => setPageState({ key, page: page - 1 })}>이전</button>
          <span className="whitespace-nowrap tabular-nums">{page + 1} / {Math.max(1, Math.ceil(data.total / data.size))}</span>
          <button type="button" className="min-h-10 whitespace-nowrap border border-black/20 px-4 py-2 disabled:opacity-40"
            disabled={(page + 1) * data.size >= data.total} onClick={() => setPageState({ key, page: page + 1 })}>다음</button>
        </div>
      </>}
    </section>
  );
}
