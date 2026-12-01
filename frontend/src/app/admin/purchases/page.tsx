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
      setMessage(result.totalDemoOrders === 0 ? "변경할 DEMO 구매 데이터가 없습니다."
        : result.alreadyCurrentMonth ? `${result.month} 데이터가 이미 구성되어 있습니다. 변경 사항이 없습니다.`
        : `${result.month}로 DEMO 구매 ${result.updatedOrders}건의 날짜를 변경했습니다.`);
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
            className="border border-black px-4 py-2 text-xs hover:bg-black hover:text-white disabled:opacity-50">
            {working ? "재구축 중..." : "구매데이터 재구축"}
          </button>
          <p className="text-xs text-[#666]">기존 DEMO 구매일만 이번 달로 이동합니다. 구매 건수와 상품 수량은 유지됩니다.</p>
          {message && <p role="status" className="w-full text-xs text-[#333]">{message}</p>}
        </div>
      )}
      <PurchaseAnalyticsPanel mode="full" reloadKey={reloadKey} />
    </div>
  );
}
