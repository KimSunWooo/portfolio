import { expect, test, type Page, type Route } from "@playwright/test";
import type { AxIntake } from "../src/lib/axIntakeApi";
import type { AxGoal } from "../src/lib/axApi";

const intakePath = "/api/admin/ax/goal-intakes";
const goalPath = "/api/admin/ax/goals";
const intakeId = "fixture-intake";
const candidatePath = `${intakePath}/${intakeId}`;
const originalText = "지난주 매출 보고해 줘 브라우저저장검사용";
const anchor = "2026-12-12";
const parameters = { from: "2026-11-30", to: "2026-12-06", source: "DEMO" } as const;

function view(changes: Partial<AxIntake> = {}): AxIntake {
  return {
    intakeId, state: "CONFIRMABLE", version: 1, missing: [],
    typedCandidate: { template: "SALES_REPORT_V1", ...parameters },
    expiresAt: new Date(Date.now() + 900_000).toISOString(), serverAnchorDate: anchor,
    candidateHash: "fixture-hash-1", clarificationCount: 0, goalId: null, errorCode: null, ...changes,
  };
}

function respond(route: Route, status: number, json: unknown = null) {
  const headers = {
    "Access-Control-Allow-Origin": route.request().headers().origin ?? "http://localhost:3000",
    "Access-Control-Allow-Credentials": "true",
    "Access-Control-Allow-Headers": "authorization, content-type, idempotency-key",
    "Access-Control-Allow-Methods": "GET,POST,OPTIONS",
  };
  return status === 204 ? route.fulfill({ status, headers }) : route.fulfill({ status, headers, json });
}

async function mockApi(page: Page, dispatch: (route: Route, path: string) => Promise<void> | undefined,
  actor = () => "intake-admin@example.test") {
  await page.route("**/api/**", async (route) => {
    if (route.request().method() === "OPTIONS") return respond(route, 204);
    const path = new URL(route.request().url()).pathname;
    if (path === "/api/users/refresh") {
      const payload = Buffer.from(JSON.stringify({ sub: actor(), role: "ROLE_ADMIN", exp: 4_102_444_800 })).toString("base64url");
      return respond(route, 200, { accessToken: `eyJhbGciOiJub25lIn0.${payload}.fixture` });
    }
    return dispatch(route, path) ?? (path === goalPath
      ? respond(route, 200, { items: [], nextCursor: null }) : respond(route, 404));
  });
}

function transmission(route: Route) {
  return { key: route.request().headers()["idempotency-key"], body: route.request().postData() };
}

function intakeRegion(page: Page) {
  return page.getByRole("region", { name: "자연어로 매출 보고 요청" });
}

async function submitText(page: Page, text = originalText) {
  const form = intakeRegion(page);
  await form.getByRole("textbox", { name: "매출 보고 요청" }).fill(text);
  await form.getByRole("button", { name: "접수 후보 확인" }).click();
  return form;
}

test("each POST replays its exact key and body, and only the explicit start creates and selects one report", async ({ page }) => {
  const confirmed = view({ version: 2, candidateHash: "fixture-hash-2", clarificationCount: 1 });
  const clarify = view({ expiresAt: confirmed.expiresAt, state: "CLARIFY", missing: ["source"], candidateHash: null,
    typedCandidate: { template: "SALES_REPORT_V1", ...parameters, source: null } });
  const receipt = { goalId: "fixture-m2-goal", rootTaskId: "fixture-m2-root", status: "READY", version: 1 } as const;
  const goal: AxGoal = {
    ...receipt, template: "SALES_REPORT_V1", parameters, taskStatus: "READY", control: "RUN", graphVersion: 1,
    activeRevision: 1, createdAt: confirmed.expiresAt, deadline: confirmed.expiresAt, epoch: 0,
    totals: { spent: 0, held: 0, debt: 0, unknown: 0 }, errorCode: null,
  };
  const posts = new Map<string, ReturnType<typeof transmission>[]>();
  const accepted = new Set<string>();
  let typedPosts = 0;
  await mockApi(page, (route, path) => {
    if (route.request().method() === "POST" && path.startsWith(intakePath)) {
      const sent = transmission(route);
      const attempts = [...(posts.get(path) ?? []), sent];
      posts.set(path, attempts);
      if (path === intakePath) return attempts.length === 1 ? route.abort("failed") : respond(route, 201, clarify);
      if (path.endsWith("/clarifications")) return attempts.length === 1
        ? respond(route, 503, { message: "AX_TEMPORARILY_UNAVAILABLE" }) : respond(route, 200, confirmed);
      if (path.endsWith("/confirm")) {
        accepted.add(sent.key);
        return attempts.length === 1 ? route.abort("failed") : respond(route, 202, receipt);
      }
    }
    if (path === goalPath) {
      if (route.request().method() === "POST") typedPosts += 1;
      return respond(route, 200, { items: accepted.size ? [goal] : [], nextCursor: null });
    }
    if (path === `${goalPath}/${goal.goalId}`) return respond(route, 200, goal);
    if (path.startsWith(`${goalPath}/${goal.goalId}/`)) return respond(route, 200, { items: [], graphVersion: 1 });
  });

  await page.goto("/admin/ax");
  const form = await submitText(page);
  const createRetry = form.getByRole("button", { name: "같은 접수 요청 다시 시도" });
  await expect(createRetry).toBeEnabled();
  await expect(form.getByRole("textbox")).toHaveCount(0);
  await createRetry.click();
  const source = form.getByRole("combobox", { name: "구매 기록 출처", exact: true });
  await expect(source).toHaveValue("");
  await expect(form.getByLabel("시작일")).toHaveCount(0);
  await expect(form.getByLabel("종료일")).toHaveCount(0);
  await form.getByRole("button", { name: "누락 정보 보완" }).click();
  expect(posts.has(`${candidatePath}/clarifications`)).toBe(false);
  await source.selectOption("DEMO");
  await form.getByRole("button", { name: "누락 정보 보완" }).click();
  const clarifyRetry = form.getByRole("button", { name: "같은 보완 요청 다시 시도" });
  await expect(clarifyRetry).toBeEnabled();
  await expect(source).toBeDisabled();
  await clarifyRetry.click();

  const start = form.getByRole("button", { name: "확인하고 매출 보고 시작" });
  await expect(start).toBeEnabled();
  await expect(form.getByText("2026-11-30 ~ 2026-12-06")).toBeVisible();
  await expect(form.getByText("시연용 구매 기록 (DEMO)")).toBeVisible();
  await expect(form.getByText(anchor, { exact: true })).toBeVisible();
  await expect(form.locator("time")).toHaveAttribute("datetime", confirmed.expiresAt);
  await expect(form.getByText(/업무 기한 90초.*모델 호출 0회/)).toBeVisible();
  expect(accepted.size).toBe(0);
  expect(typedPosts).toBe(0);
  expect(posts.has(`${candidatePath}/confirm`)).toBe(false);
  const storage = await page.evaluate(() => JSON.stringify([localStorage, sessionStorage]));
  expect(storage).not.toContain(originalText);
  await expect(form.getByText(originalText, { exact: true })).toHaveCount(0);

  await start.click();
  await form.getByRole("button", { name: "같은 시작 요청 다시 시도" }).click();
  await expect(page.getByRole("region", { name: "업무 상세" })).toBeVisible();
  await expect(page.getByRole("button", { name: /2026-11-30.*2026-12-06/ })).toHaveAttribute("aria-pressed", "true");
  await expect(form.getByRole("textbox")).toHaveValue("");
  const expected = [
    [intakePath, { text: originalText }],
    [`${candidatePath}/clarifications`, { version: 1, fields: { source: "DEMO" } }],
    [`${candidatePath}/confirm`, { version: 2, candidateHash: "fixture-hash-2" }],
  ] as const;
  const keys = new Set<string>();
  for (const [path, body] of expected) {
    const attempts = posts.get(path) ?? [];
    expect(attempts).toHaveLength(2);
    expect(attempts[0].key).toBeTruthy();
    expect(JSON.parse(attempts[0].body ?? "null")).toEqual(body);
    expect(attempts[1]).toEqual(attempts[0]);
    keys.add(attempts[0].key);
  }
  expect(keys.size).toBe(3);
  expect(accepted.size).toBe(1);
});

test("a version conflict fetches fresh details and requires a second explicit start", async ({ page }) => {
  const sent: ReturnType<typeof transmission>[] = [];
  let refreshes = 0;
  const changed = view({ version: 2, candidateHash: "fixture-hash-2",
    typedCandidate: { template: "SALES_REPORT_V1", ...parameters, from: "2026-12-01", source: "LIVE" } });
  await mockApi(page, (route, path) => {
    if (path === intakePath) return respond(route, 201, view());
    if (path === candidatePath) {
      refreshes += 1;
      return refreshes === 1 ? respond(route, 503) : respond(route, 200, changed);
    }
    if (path.endsWith("/confirm")) {
      sent.push(transmission(route));
      return sent.length === 1 ? respond(route, 409, { message: "STALE_VERSION" })
        : respond(route, 202, { goalId: "accepted", rootTaskId: "root", status: "READY", version: 1 });
    }
  });
  await page.goto("/admin/ax");
  const form = await submitText(page);
  const start = form.getByRole("button", { name: "확인하고 매출 보고 시작" });
  await start.click();
  await expect(form.getByRole("alert")).toContainText("일시적으로 지연");
  await expect(start).toHaveCount(0);
  await expect(form.getByText("2026-11-30 ~ 2026-12-06")).toHaveCount(0);
  await form.getByRole("button", { name: "최신 후보 다시 불러오기" }).click();
  await expect(form.getByRole("alert")).toContainText("최신 내용을 다시 확인");
  await expect(form.getByText("2026-12-01 ~ 2026-12-06")).toBeVisible();
  await expect(form.getByText("실제 구매 기록 (LIVE)")).toBeVisible();
  expect(sent).toHaveLength(1);
  expect(refreshes).toBe(2);
  await start.click();
  await expect(form.getByRole("textbox")).toBeVisible();
  expect(sent).toHaveLength(2);
  expect(sent[1].key).not.toBe(sent[0].key);
  expect(JSON.parse(sent[1].body ?? "null")).toEqual({ version: 2, candidateHash: "fixture-hash-2" });
});

for (const status of [401, 403, 404, 409, 410]) {
  test(`confirmation ${status} discards the candidate and does not replay`, async ({ page }) => {
    let actor = "first@example.test";
    let confirmations = 0;
    let reads = 0;
    await mockApi(page, (route, path) => {
      if (path === intakePath) return respond(route, 201, view());
      if (path === candidatePath) {
        reads += 1;
        return respond(route, 200, view());
      }
      if (path.endsWith("/confirm")) {
        confirmations += 1;
        if (status === 401) actor = "second@example.test";
        return respond(route, status, { message: status === 409 ? "POLICY_CHANGED" : "DENIED" });
      }
    }, () => actor);
    await page.goto("/admin/ax");
    const form = await submitText(page);
    await form.getByRole("button", { name: "확인하고 매출 보고 시작" }).click();
    await expect(form.getByRole("textbox")).toHaveValue("");
    if (status === 409) await expect(form.getByRole("alert")).toContainText("접수 권한이 변경됐습니다");
    await expect(form.getByText("2026-11-30 ~ 2026-12-06")).toHaveCount(0);
    await expect(form.getByRole("button", { name: /다시 시도|보고 시작/ })).toHaveCount(0);
    expect(confirmations).toBe(1);
    expect(reads).toBe(0);
  });
}

test("only missing dates are editable and the third clarification is the last", async ({ page }) => {
  const initial = view({ state: "CLARIFY", version: 3, clarificationCount: 2, candidateHash: null, missing: ["from", "to"],
    typedCandidate: { template: "SALES_REPORT_V1", from: null, to: null, source: "DEMO" } });
  const posted: unknown[] = [];
  await mockApi(page, (route, path) => {
    if (path === intakePath) return respond(route, 201, initial);
    if (path.endsWith("/clarifications")) {
      posted.push(route.request().postDataJSON());
      return respond(route, 200, { ...initial, version: 4, clarificationCount: 3 });
    }
  });
  await page.goto("/admin/ax");
  const form = await submitText(page, "시연용 구매 기록 매출");
  await expect(form.getByText("보완 2/3회 사용")).toBeVisible();
  await expect(form.getByRole("combobox")).toHaveCount(0);
  await form.getByLabel("시작일").fill(parameters.from);
  await form.getByLabel("종료일").fill(parameters.to);
  await form.getByRole("button", { name: "누락 정보 보완" }).click();
  await expect(form.getByText("보완 3/3회 사용")).toBeVisible();
  await expect(form.getByRole("button", { name: "누락 정보 보완" })).toHaveCount(0);
  expect(posted).toEqual([{ version: 3, fields: { from: parameters.from, to: parameters.to } }]);
});

test("an unconfirmed candidate disappears when its local expiry elapses", async ({ page }) => {
  const now = new Date();
  await page.clock.install({ time: now });
  const expiresAt = new Date(now.getTime() + 120_000).toISOString();
  let confirmations = 0;
  await mockApi(page, (route, path) => {
    if (path === intakePath) return respond(route, 201, view({ expiresAt }));
    if (path.endsWith("/confirm")) confirmations += 1;
  });
  await page.goto("/admin/ax");
  const form = await submitText(page);
  const start = form.getByRole("button", { name: "확인하고 매출 보고 시작" });
  await expect(start).toBeEnabled();
  await page.clock.fastForward(121_000);
  await expect(form.getByRole("alert")).toContainText("접수 기한이 지났습니다");
  await expect(start).toHaveCount(0);
  await expect(form.getByRole("textbox")).toHaveValue("");
  expect(confirmations).toBe(0);
});

test("a disabled intake endpoint leaves the existing typed report form available", async ({ page }) => {
  await mockApi(page, (route, path) => {
    if (path === intakePath) return respond(route, 404);
  });
  await page.goto("/admin/ax");
  const form = await submitText(page);
  await expect(form.getByRole("alert")).toContainText("현재 자연어 접수를 이용할 수 없습니다");
  await expect(form.getByRole("textbox")).toHaveValue("");
  const typedForm = page.getByRole("region", { name: "보고서 등록", exact: true });
  await expect(typedForm.getByLabel("시작일")).toBeEnabled();
  await expect(typedForm.getByRole("button", { name: "매출 보고 등록" })).toBeEnabled();
});

for (const status of [422, 429]) {
  test(`a rejected intake (${status}) clears raw input and allows a new request`, async ({ page }) => {
    await mockApi(page, (route, path) => {
      if (path === intakePath) return respond(route, status, { message: status === 422 ? "UNSUPPORTED_INTENT" : "RATE_LIMIT" });
    });
    await page.goto("/admin/ax");
    const form = await submitText(page);
    await expect(form.getByRole("alert")).toContainText(status === 422 ? "매출 보고 요청만" : "요청 한도에 도달");
    await expect(form.getByRole("textbox")).toHaveValue("");
    await expect(form.getByRole("button", { name: "접수 후보 확인" })).toBeEnabled();
  });
}
