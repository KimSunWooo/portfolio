import { expect, test, type Page, type Route } from "@playwright/test";
import type { AxGoal, AxReport, AxSnapshot, SalesReportParameters } from "../src/lib/axApi";

const period: SalesReportParameters = { from: "2025-11-01", to: "2025-11-02", source: "DEMO" };
const asOf = "2026-12-13T00:00:00Z";
const goalPath = "/api/admin/ax/goals";
const bigAmount = "900719925474099312345";

function goal(goalId: string, changes: Partial<AxGoal> = {}): AxGoal {
  return {
    goalId, rootTaskId: `task-${goalId}`, template: "SALES_REPORT_V1", parameters: period,
    status: "RUNNING", taskStatus: "RUNNING", control: "RUN", version: 1, graphVersion: 1,
    activeRevision: 1, createdAt: asOf, deadline: "2026-12-13T00:01:30Z", epoch: 0,
    totals: { spent: 0, held: 0, debt: 0, unknown: 0 }, errorCode: null, ...changes,
  };
}

function artifacts(goalId: string, empty: boolean) {
  const payload: AxSnapshot["payload"] = {
    ...period, rangeEndExclusive: "2025-11-03", asOf, currency: "KRW", minorUnit: 0,
    timezone: "Asia/Seoul", empty,
    summary: {
      orderCount: empty ? 0 : 1, quantity: empty ? 0 : 2, salesAmount: empty ? "0" : bigAmount,
      cancelledQuantity: 0, cancelledAmount: "0", refundedQuantity: 0, refundedAmount: "0",
    },
  };
  const snapshot: AxSnapshot = {
    artifactId: "snapshot-1", taskId: `task-${goalId}`, schemaVersion: 1, type: "SALES_SNAPSHOT",
    hash: "fixture-snapshot-hash", createdAt: asOf, payload,
  };
  const report: AxReport = {
    artifactId: "report-1", taskId: snapshot.taskId, schemaVersion: 1, type: "SALES_REPORT",
    hash: "fixture-report-hash", createdAt: asOf,
    payload: { ...payload, evidence: { artifactId: snapshot.artifactId, hash: snapshot.hash, sourceType: "PURCHASE_ANALYTICS" } },
  };
  return { report, snapshot };
}

function reply(route: Route, json: unknown, status = 200) {
  const headers = {
    "Access-Control-Allow-Origin": route.request().headers().origin ?? "http://localhost:3000",
    "Access-Control-Allow-Credentials": "true",
    "Access-Control-Allow-Headers": "authorization, content-type, idempotency-key",
    "Access-Control-Allow-Methods": "GET,POST,OPTIONS",
  };
  return status === 204
    ? route.fulfill({ status, headers })
    : route.fulfill({ status, headers, json });
}

async function mockAx(page: Page, handler: (route: Route, path: string) => Promise<void>,
  role = "ROLE_ADMIN", actor = () => "fixture@example.test") {
  await page.route("**/api/**", async (route) => {
    if (route.request().method() === "OPTIONS") return reply(route, null, 204);
    const path = new URL(route.request().url()).pathname;
    if (path === "/api/users/refresh") {
      const payload = Buffer.from(JSON.stringify({ sub: actor(), role, exp: 4_102_444_800 })).toString("base64url");
      return reply(route, { accessToken: `eyJhbGciOiJub25lIn0.${payload}.fixture` });
    }
    if (!path.startsWith(goalPath)) return reply(route, {}, 404);
    await handler(route, path);
  });
}

function detailFixture(route: Route, path: string, current: AxGoal, empty = false) {
  const { report, snapshot } = artifacts(current.goalId, empty);
  if (path.endsWith("/tasks")) return reply(route, {
    graphVersion: 1, items: [{
      taskId: current.rootTaskId, parentId: null, type: "SALES_REPORT_V1", status: current.taskStatus,
      depth: 0, activeRevision: 1, attemptCount: 1, errorCode: null,
    }], nextCursor: null,
  });
  if (path.endsWith("/invocations")) return reply(route, {
    items: [{
      invocationId: "fixture-step", attemptNo: 1, kind: "SALES_SUMMARY", toolVersion: "sales_summary:v1",
      status: "SUCCEEDED", argsHash: "fixture-args", startedAt: asOf, endedAt: asOf,
    }], nextCursor: null,
  });
  if (path.endsWith("/events")) return reply(route, {
    items: [{ seq: 5, type: "CLAIMED", fromStatus: "READY", toStatus: "RUNNING", reason: null, at: asOf }],
    nextAfter: 5,
  });
  if (path.endsWith("/results")) return reply(route, { items: [report], nextCursor: null });
  if (path.endsWith("/artifacts/snapshot-1")) return reply(route, snapshot);
  return reply(route, current);
}

test("a lost registration response retries the same key and preserves the exact KRW result", async ({ page }) => {
  const submitted: { key: string; body: unknown }[] = [];
  const goals = new Map<string, AxGoal>();
  await mockAx(page, async (route, path) => {
    const request = route.request();
    if (path === goalPath && request.method() === "POST") {
      const key = request.headers()["idempotency-key"];
      submitted.push({ key, body: request.postDataJSON() });
      let current = goals.get(key);
      if (!current) {
        current = goal(`fixture-${goals.size + 1}`, { status: "SUCCEEDED", taskStatus: "SUCCEEDED" });
        goals.set(key, current);
      }
      if (submitted.length === 1) return route.abort("failed");
      return reply(route, { goalId: current.goalId, rootTaskId: current.rootTaskId, status: current.status, version: current.version }, 202);
    }
    if (path === goalPath) return reply(route, { items: [...goals.values()], nextCursor: null });
    const current = [...goals.values()].find((item) => path.startsWith(`${goalPath}/${item.goalId}`));
    return current ? detailFixture(route, path, current) : reply(route, {}, 404);
  });

  await page.goto("/admin/ax");
  await expect(page.getByText("등록된 업무가 없습니다.")).toBeVisible();
  await page.getByLabel("시작일").fill(period.from);
  await page.getByLabel("종료일").fill(period.to);
  await page.getByRole("button", { name: "매출 보고 등록" }).click();
  const registration = page.getByRole("region", { name: "보고서 등록" });
  await expect(registration.getByRole("alert")).toContainText("요청 처리 결과를 확인하지 못했습니다.");
  await expect(page.getByLabel("시작일")).toBeDisabled();
  await page.getByRole("button", { name: "같은 등록 요청 다시 시도" }).click();

  await expect(page.getByRole("heading", { name: "매출 보고서", exact: true })).toBeVisible();
  await expect(page.getByText("900,719,925,474,099,312,345원", { exact: true })).toBeVisible();
  await expect(page.getByText("선택 기간에 해당하는 구매 기록이 없습니다.")).toHaveCount(0);
  await page.getByText("집계 스냅샷 근거", { exact: true }).click();
  await expect(page.getByText("fixture-snapshot-hash")).toBeVisible();
  expect(submitted[0].key).toBeTruthy();
  expect(submitted[1]).toEqual(submitted[0]);
  expect(submitted[1].body).toEqual({ template: "SALES_REPORT_V1", parameters: period });
  expect(goals.size).toBe(1);

  await page.getByRole("button", { name: "매출 보고 등록" }).click();
  await expect.poll(() => submitted.length).toBe(3);
  expect(submitted[2].key).not.toBe(submitted[0].key);
  expect(goals.size).toBe(2);
});

test("control refreshes a conflict, separates acceptance from state, and stops polling on cancellation or expiry", async ({ page }) => {
  let current = goal("fixture-1");
  const expired = goal("fixture-expired", {
    parameters: { ...period, from: "2025-11-03", to: "2025-11-04" },
    status: "EXPIRED", taskStatus: "EXPIRED", errorCode: "DEADLINE_EXPIRED",
  });
  let detailReads = 0;
  const commands: { action: string; expectedVersion: number }[] = [];
  await page.clock.install();
  await mockAx(page, async (route, path) => {
    if (path === goalPath) return reply(route, { items: [current, expired], nextCursor: null });
    if (path.endsWith("/commands")) {
      const command = route.request().postDataJSON();
      commands.push(command);
      if (commands.length === 1) {
        current = { ...current, version: 2 };
        return reply(route, { message: "STALE_VERSION" }, 409);
      }
      const acceptedControl = { PAUSE: "PAUSING", RESUME: "RUN", CANCEL: "CANCELLING" };
      return reply(route, { commandId: `command-${commands.length}`, control: acceptedControl[command.action as keyof typeof acceptedControl] }, 202);
    }
    if (path === `${goalPath}/${current.goalId}` || path === `${goalPath}/${expired.goalId}`) detailReads += 1;
    if (path.startsWith(`${goalPath}/${expired.goalId}`)) return detailFixture(route, path, expired);
    return detailFixture(route, path, current);
  });

  await page.goto("/admin/ax");
  await page.getByRole("button", { name: /2025-11-01/ }).click();
  const detail = page.getByRole("region", { name: "업무 상세" });
  await expect(detail.getByText("SALES_SUMMARY", { exact: true })).toBeVisible();
  const pause = detail.getByRole("button", { name: "일시정지", exact: true });
  await pause.click();
  await expect(detail.getByRole("alert")).toContainText("업무 상태가 변경됐습니다.");
  await pause.click();
  await expect(detail.getByText("일시정지 요청을 접수했습니다.")).toBeVisible();
  await expect(detail.getByText("일시정지됨")).toHaveCount(0);
  expect(commands).toEqual([{ action: "PAUSE", expectedVersion: 1 }, { action: "PAUSE", expectedVersion: 2 }]);

  current = { ...current, version: 3, control: "PAUSING" };
  await page.clock.fastForward(10_100);
  await expect(detail.getByText("일시정지 처리 중", { exact: true })).toBeVisible();
  await expect(detail.getByRole("button", { name: "취소", exact: true })).toBeEnabled();
  await expect(detail.getByRole("button", { name: "재개" })).toHaveCount(0);

  current = { ...current, version: 4, control: "PAUSED", status: "READY", taskStatus: "READY" };
  await page.clock.fastForward(10_100);
  await expect(detail.getByText("일시정지됨", { exact: true })).toBeVisible();
  await detail.getByRole("button", { name: "재개" }).click();
  await expect(detail.getByText("재개 요청을 접수했습니다.")).toBeVisible();
  expect(commands.at(-1)).toEqual({ action: "RESUME", expectedVersion: 4 });

  current = { ...current, version: 5, control: "RUN", status: "RUNNING", taskStatus: "RUNNING" };
  await page.clock.fastForward(10_100);
  await detail.getByRole("button", { name: "취소", exact: true }).click();
  await expect(detail.getByText("취소 요청을 접수했습니다.")).toBeVisible();
  expect(commands.at(-1)).toEqual({ action: "CANCEL", expectedVersion: 5 });

  current = { ...current, version: 6, control: "CANCELLING" };
  await page.clock.fastForward(10_100);
  await expect(detail.getByText("취소 처리 중", { exact: true })).toBeVisible();
  await expect(detail.getByRole("button", { name: /^(취소|일시정지|재개)$/ })).toHaveCount(0);

  current = { ...current, version: 7, status: "CANCELLED", taskStatus: "CANCELLED", control: "CANCELLED" };
  await page.clock.fastForward(10_100);
  await expect(detail.getByText("취소됨", { exact: true })).toBeVisible();
  const terminalReads = detailReads;
  await page.clock.fastForward(30_000);
  expect(detailReads).toBe(terminalReads);

  await page.getByRole("button", { name: /2025-11-03/ }).click();
  await expect(detail.getByText("기한 만료", { exact: true })).toBeVisible();
  await expect(detail.getByRole("button", { name: "취소", exact: true })).toHaveCount(0);
  await expect(detail.getByText("SALES_SUMMARY", { exact: true })).toBeVisible();
  const expiredReads = detailReads;
  await page.clock.fastForward(30_000);
  expect(detailReads).toBe(expiredReads);
});

test("an empty report shows zero totals and hides results when access is removed", async ({ page }) => {
  const current = goal("empty-period", { status: "SUCCEEDED", taskStatus: "SUCCEEDED" });
  let status = 200;
  await mockAx(page, async (route, path) => {
    if (path === goalPath) return reply(route, { items: [current], nextCursor: null });
    if (status !== 200) return reply(route, {}, status);
    return detailFixture(route, path, current, true);
  });
  await page.goto("/admin/ax");
  await page.getByRole("button", { name: /2025-11-01/ }).click();
  const detail = page.getByRole("region", { name: "업무 상세" });
  await expect(detail.getByText("선택 기간에 해당하는 구매 기록이 없습니다.")).toBeVisible();
  await expect(detail.getByText("0원", { exact: true })).toBeVisible();

  for (const reversal of [403, 404]) {
    status = reversal;
    await detail.getByRole("button", { name: "상세 새로고침" }).click();
    await expect(detail.getByRole("alert")).toContainText(reversal === 403 ? "접근할 권한이 없습니다" : "업무를 찾을 수 없거나");
    await expect(detail.getByRole("heading", { name: "매출 보고서", exact: true })).toHaveCount(0);
    await expect(page.getByRole("button", { name: /2025-11-01/ })).toHaveCount(0);
  }
});

test("a lost command receipt survives a detail 503 and retries the original command once recovered", async ({ page }) => {
  let current = goal("fixture-1");
  let detailReads = 0;
  let unavailable = false;
  const posted: { key: string; body: unknown }[] = [];
  const accepted = new Map<string, { body: unknown; commandId: string }>();
  await page.clock.install();
  await mockAx(page, async (route, path) => {
    if (path === goalPath) return reply(route, { items: [current], nextCursor: null });
    if (path.endsWith("/commands")) {
      const body = route.request().postDataJSON();
      const key = route.request().headers()["idempotency-key"];
      posted.push({ key, body });
      const receipt = accepted.get(key);
      if (receipt) {
        return JSON.stringify(body) === JSON.stringify(receipt.body)
          ? reply(route, { commandId: receipt.commandId, control: "PAUSED" }, 202)
          : reply(route, { message: "IDEMPOTENCY_CONFLICT" }, 409);
      }
      if (body.expectedVersion !== current.version) return reply(route, { message: "STALE_VERSION" }, 409);
      accepted.set(key, { body, commandId: "command-1" });
      current = { ...current, version: 2, control: "PAUSED", status: "READY", taskStatus: "READY" };
      unavailable = true;
      return route.abort("failed");
    }
    if (path === `${goalPath}/${current.goalId}`) {
      detailReads += 1;
      if (unavailable) return reply(route, { message: "AX_TEMPORARILY_UNAVAILABLE" }, 503);
    }
    return detailFixture(route, path, current);
  });

  await page.goto("/admin/ax");
  await page.getByRole("button", { name: /2025-11-01/ }).click();
  const detail = page.getByRole("region", { name: "업무 상세" });
  await detail.getByRole("button", { name: "일시정지", exact: true }).click();
  await expect(detail.getByRole("alert").filter({ hasText: "요청 처리 결과를 확인하지 못했습니다." })).toBeVisible();
  await detail.getByRole("button", { name: "상세 새로고침" }).click();
  await expect(detail.getByRole("alert").filter({ hasText: "현재 매출 보고 기능을 이용할 수 없습니다." })).toBeVisible();
  const retry = detail.getByRole("button", { name: "같은 일시정지 요청 다시 시도" });
  await expect(retry).toBeDisabled();
  unavailable = false;
  await page.clock.fastForward(10_100);
  await expect(detail.getByText("일시정지됨", { exact: true })).toBeVisible();
  const replayedReceipt = page.waitForResponse((response) => response.url().endsWith("/commands")
    && response.request().method() === "POST");
  await retry.click();
  const replayed = await replayedReceipt;
  expect(replayed.status()).toBe(202);
  expect(await replayed.json()).toEqual({ commandId: "command-1", control: "PAUSED" });
  await expect(detail.getByText("일시정지 요청을 접수했습니다.")).toBeVisible();
  expect(posted[0].key).toBeTruthy();
  expect(posted[1]).toEqual(posted[0]);
  expect(posted[1].body).toEqual({ action: "PAUSE", expectedVersion: 1 });
  expect(accepted.size).toBe(1);

  await page.getByRole("link", { name: "AI CHAT", exact: true }).click();
  await expect(page.getByRole("heading", { name: "AI Chat", exact: true })).toBeVisible();
  const readsAfterNavigation = detailReads;
  await page.clock.fastForward(30_000);
  expect(detailReads).toBe(readsAfterNavigation);
});

for (const denied of [403, 404, 401]) {
  test(`pending command and cached details are removed after access changes (${denied})`, async ({ page }) => {
    const current = goal("private-goal");
    const originalActor = "fixture@example.test";
    let actor = originalActor;
    let deny = false;
    let posts = 0;
    let oldGoalReadsAsNewActor = 0;
    await mockAx(page, async (route, path) => {
      if (path === goalPath) return reply(route, { items: actor === originalActor ? [current] : [], nextCursor: null });
      if (path.endsWith("/commands")) {
        posts += 1;
        return route.abort("failed");
      }
      if (path === `${goalPath}/${current.goalId}` && deny) {
        if (actor !== originalActor) oldGoalReadsAsNewActor += 1;
        if (denied === 401) actor = "different-fixture@example.test";
        return reply(route, {}, denied);
      }
      return detailFixture(route, path, current);
    }, "ROLE_ADMIN", () => actor);

    await page.goto("/admin/ax");
    await page.getByRole("button", { name: /2025-11-01/ }).click();
    const detail = page.getByRole("region", { name: "업무 상세" });
    await expect(detail.getByText("SALES_SUMMARY", { exact: true })).toBeVisible();
    const pause = detail.getByRole("button", { name: "일시정지", exact: true });
    const retry = detail.getByRole("button", { name: "같은 일시정지 요청 다시 시도" });
    const refresh = detail.getByRole("button", { name: "상세 새로고침" });
    await pause.click();
    await expect(retry).toBeEnabled();
    deny = true;
    await refresh.click();

    await expect(retry).toHaveCount(0);
    await expect(detail.getByText("SALES_SUMMARY", { exact: true })).toHaveCount(0);
    await expect(page.getByRole("button", { name: /2025-11-01/ })).toHaveCount(0);
    if (denied === 401) {
      await expect(page.getByText("등록된 업무가 없습니다.")).toBeVisible();
      expect(oldGoalReadsAsNewActor).toBe(0);
    } else {
      await expect(detail.getByRole("alert")).toContainText(denied === 403 ? "접근할 권한이 없습니다" : "업무를 찾을 수 없거나");
      deny = false;
      await refresh.click();
      await expect(pause).toBeEnabled();
      await expect(retry).toHaveCount(0);
    }
    expect(posts).toBe(1);
  });
}

for (const status of [404, 503]) {
  test(`feature unavailable (${status}) disables registration and preserves admin navigation`, async ({ page }) => {
    await mockAx(page, (route) => reply(route, {}, status));
    await page.goto("/admin/ax");
    const goalList = page.getByRole("region", { name: "내 매출 보고 업무" });
    await expect(goalList.getByRole("alert")).toHaveText("현재 매출 보고 기능을 이용할 수 없습니다. 잠시 후 다시 시도해 주세요.");
    await expect(page.getByRole("button", { name: "매출 보고 등록" })).toBeDisabled();
    await expect(page.getByRole("link", { name: "AI CHAT", exact: true })).toBeVisible();
    await expect(page.getByRole("link", { name: "ORDER", exact: true })).toBeVisible();
  });
}

test("demo administrators cannot open the AX screen or request its APIs", async ({ page }) => {
  let axRequests = 0;
  await mockAx(page, (route) => {
    axRequests += 1;
    return reply(route, {}, 403);
  }, "ROLE_DEMO");
  await page.goto("/admin/ax");
  await expect(page).toHaveURL(/\/admin\/purchases$/);
  await expect(page.getByRole("link", { name: "AX 업무", exact: true })).toHaveCount(0);
  expect(axRequests).toBe(0);
});
