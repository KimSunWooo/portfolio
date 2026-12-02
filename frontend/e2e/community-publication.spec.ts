import { expect, test, type Page } from "@playwright/test";
import { readFileSync } from "node:fs";

async function createTechPost(page: Page, title: string, publishedDate: string) {
  await page.getByRole("link", { name: "WRITE", exact: true }).click();
  await page.getByLabel("TITLE", { exact: true }).fill(title);
  await page.getByLabel("게시 날짜", { exact: true }).fill(publishedDate);
  await page.getByLabel("발생 일자", { exact: true }).fill("2020-01-01");
  await page.getByLabel("RESOLUTION", { exact: true }).fill("Isolated publication-date verification.");
  await page.getByRole("button", { name: "SUBMIT LOG", exact: true }).click();
  await expect(page.getByRole("heading", { name: title, exact: true })).toBeVisible();
  return new URL(page.url()).pathname;
}

test("backdated TECH posts use publication order and keep their detail links", async ({ page }) => {
  const properties = readFileSync("../backend/build/verify-accounts.properties", "utf8");
  const email = properties.match(/^adminEmail=(verify-admin@example\.test)$/m)?.[1];
  const password = properties.match(/^adminPassword=(.+)$/m)?.[1];
  if (!email || !password) throw new Error("Isolated verify admin fixture is missing.");
  await page.goto("/login");
  await page.getByRole("textbox", { name: "EMAIL" }).fill(email);
  await page.getByRole("textbox", { name: "PASSWORD" }).fill(password);
  await page.getByRole("button", { name: "LOG IN" }).click();
  await expect(page.getByRole("button", { name: "LOGOUT" })).toBeVisible();

  const newerTitle = "Verify publication newer " + Date.now();
  const olderTitle = "Verify publication older " + Date.now();
  await page.goto("/community");
  const newerLink = await createTechPost(page, newerTitle, "2020-02-22");
  await page.getByRole("link", { name: "Trouble-Shooting", exact: true }).click();
  const olderLink = await createTechPost(page, olderTitle, "2020-02-11");
  expect(Number(olderLink.split("/").at(-1))).toBeGreaterThan(Number(newerLink.split("/").at(-1)));

  await page.getByRole("link", { name: "Trouble-Shooting", exact: true }).click();
  const rows = page.getByRole("link").filter({ hasText: /Verify publication (newer|older)/ });
  await expect(rows.filter({ hasText: newerTitle })).toHaveAttribute("href", newerLink);
  await expect(rows.filter({ hasText: olderTitle })).toHaveAttribute("href", olderLink);
  const readRows = () => rows.evaluateAll((links) => links.filter((link) => /2020/.test(link.textContent ?? ""))
    .map((link) => [link.getAttribute("href"), link.firstElementChild?.textContent?.trim()]));
  const current = (await readRows()).filter(([href]) => href === newerLink || href === olderLink);
  expect(current.map(([href]) => href)).toEqual([newerLink, olderLink]);
  expect(Number(current[0][1])).toBeGreaterThan(Number(current[1][1]));

  const refreshed = page.waitForResponse((response) =>
    new URL(response.url()).searchParams.get("category") === "TECH" && response.ok());
  await page.getByRole("button", { name: "TECH", exact: true }).click();
  await refreshed;
  await expect(rows.filter({ hasText: olderTitle })).toBeVisible();
  expect((await readRows()).filter(([href]) => href === newerLink || href === olderLink)).toEqual(current);
});
