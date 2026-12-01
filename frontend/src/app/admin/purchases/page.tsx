"use client";

import { useEffect, useState } from "react";
import PurchaseAnalyticsPanel from "@/components/admin/purchase/PurchaseAnalyticsPanel";
import { ensureAccessToken, isAdminFromToken, rebuildDemoPurchaseDates } from "@/lib/api";

export default function AdminPurchasesPage() {
  const [isAdmin, setIsAdmin] = useState(false);
  const [working, setWorking] = useState(false);
  const [message, setMessage] = useState("");
  const [reloadKey, setReloadKey] = useState(0);

  useEffect(() => {
    void ensureAccessToken().then((token) => setIsAdmin(isAdminFromToken(token))).catch(() => setIsAdmin(false));
  }, []);

  async function rebuild() {
    if (working) return;
    setWorking(true);
    setMessage("");
    try {
      const result = await rebuildDemoPurchaseDates();
      setMessage(result.eligibleOrders === 0 ? "재분배할 시연용 구매 데이터가 없습니다."
        : result.alreadyDistributed ? `${result.from} ~ ${result.to} 기간에 이미 분배되어 있습니다. 변경 사항이 없습니다.`
        : `${result.from} ~ ${result.to} 기간에 시연용 구매 ${result.updatedOrders}건을 분배하고 상품 ${result.updatedStocks}건의 DB 재고를 동기화했습니다.`);
      setReloadKey((current) => current + 1);
    } catch (error) {
      setMessage(error instanceof Error ? error.message : "구매데이터 재구축에 실패했습니다.");
    } finally {
      setWorking(false);
    }
  }

  return (
    <div className="min-h-screen bg-[#f5f4ef] px-4 py-6 md:px-8 md:py-8">
      {isAdmin && (
        <div className="mb-6 flex flex-wrap items-center gap-3 border border-[#deddd7] bg-white p-4">
          <button type="button" disabled={working} onClick={rebuild}
            className="inline-flex min-h-10 shrink-0 items-center justify-center whitespace-nowrap border border-black px-4 py-2 text-sm hover:bg-black hover:text-white disabled:opacity-50">
            {working ? "재구축 중..." : "구매데이터 재구축"}
          </button>
          <p className="text-sm leading-6 text-[#666]">기존 시연용 구매일을 최근 365일에 분배하고 SALE 상품의 DB 재고를 결제 완료 판매량에 맞춰 1~60개로 재설정합니다. 실제 사용자 주문·LIVE 구매일은 유지됩니다.</p>
          {message && <p role="status" className="w-full text-xs text-[#333]">{message}</p>}
        </div>
      )}
      <PurchaseAnalyticsPanel mode="full" reloadKey={reloadKey} />
    </div>
  );
}
