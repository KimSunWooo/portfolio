import { expect, test, type Page } from "@playwright/test";
import { readFileSync } from "node:fs";

async function loginAdmin(page: Page) {
  const properties = readFileSync("../backend/build/verify-accounts.properties", "utf8");
  const email = properties.match(/^adminEmail=(verify-admin@example\.test)$/m)?.[1];
  const password = properties.match(/^adminPassword=(.+)$/m)?.[1];
  if (!email || !password) throw new Error("Isolated verify admin fixture is missing.");
  await page.goto("/login");
  await page.getByRole("textbox", { name: "EMAIL" }).fill(email);
  await page.getByRole("textbox", { name: "PASSWORD" }).fill(password);
  await page.getByRole("button", { name: "LOG IN" }).click();
  await expect(page.getByRole("button", { name: "LOGOUT" })).toBeVisible();
}

test("admin AI history survives reload, navigation and a new browser session", async ({ page, browser }) => {
  await loginAdmin(page);
  await page.goto("/admin/ai-chat");
  const question = "대화 보관 브라우저 검증";
  const input = page.getByRole("textbox", { name: "AI에게 보낼 메시지" });
  await input.fill(question);
  await page.getByRole("button", { name: "전송", exact: true }).click();
  const answer = "검증 응답: " + question;
  await expect(page.getByRole("log").getByText(answer, { exact: true })).toBeVisible();

  await page.reload();
  await expect(page.getByRole("log").getByText(answer, { exact: true })).toBeVisible();
  await expect(page.getByText("verify-model", { exact: true })).toBeVisible();
  await page.getByRole("link", { name: "PURCHASES", exact: true }).click();
  await expect(page).toHaveURL(/\/admin\/purchases/);
  await page.getByRole("link", { name: "AI CHAT", exact: true }).click();
  await expect(page.getByRole("log").getByText(answer, { exact: true })).toBeVisible();

  const independent = await browser.newContext({ baseURL: "http://localhost:3000" });
  try {
    const otherPage = await independent.newPage();
    await loginAdmin(otherPage);
    await otherPage.goto("/admin/ai-chat");
    await expect(otherPage.getByRole("log").getByText(answer, { exact: true })).toBeVisible();
    await otherPage.getByRole("button", { name: "대화 지우기", exact: true }).click();
    await expect(otherPage.getByRole("heading", { name: "첫 질문을 보내보세요" })).toBeVisible();
    await otherPage.reload();
    await expect(otherPage.getByRole("heading", { name: "첫 질문을 보내보세요" })).toBeVisible();
  } finally {
    await independent.close();
  }
});
