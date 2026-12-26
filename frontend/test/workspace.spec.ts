import { expect, test } from "@playwright/test";
import { readFileSync } from "node:fs";
import { createRequire } from "node:module";

const baseURL = "http://127.0.0.1:8080/";
const axe = readFileSync(
  createRequire(import.meta.url).resolve("axe-core/axe.min.js"),
  "utf8",
);
test.use({
  baseURL,
  channel: process.env.BROWSER_CHANNEL || "chrome",
  reducedMotion: "reduce",
});

test.beforeEach(async ({ page }) => {
  // Never allow browser tests to spend quota or change a live account.
  await page.route("**/*", (route) => {
    const request = route.request();
    if (request.method() !== "GET" || !request.url().startsWith(baseURL))
      return route.abort();
    return route.continue();
  });
});

for (const width of [1440, 768, 390, 320]) {
  test("Navigation and accessibility at " + width, async ({ page }) => {
    await page.setViewportSize({ width, height: 900 });
    const errors: string[] = [];
    page.on("pageerror", (e) => errors.push(e.message));
    await page.goto("/");
    await page.locator(".sample").first().click();
    await expect(page.locator(".preview aside")).toContainText(
      "Missing null check",
    );
    await page.evaluate(axe);
    for (const [route, marker] of [
      ["", "Get started"],
      ["dashboard", "Total reviews"],
      ["new", "Use example"],
      ["history", "History"],
      ["repositories", "Local workspace"],
      ["settings", "Default language"],
      ["missing", "Page not found"],
    ]) {
      if (route) await page.goto("/#" + route);
      await expect(page.locator("body")).toContainText(marker);
      if (route === "new") {
        await page.getByText("Use example").click();
        await expect(page.locator(".token.keyword").first()).toBeVisible();
      }
      if (route === "history")
        await expect(page.getByLabel("Search history")).toBeVisible();
      expect
        .soft(
          await page.evaluate(() => document.documentElement.scrollWidth),
          route,
        )
        .toBeLessThanOrEqual(width);
      if (width === 390 || width === 1440) {
        const violations = await page.evaluate(async () => {
          const report = await (window as any).axe.run(document, {
            runOnly: ["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"],
          });
          return report.violations.map((v: any) => [
            v.id,
            v.nodes.map((n: any) => n.target).slice(0, 3),
          ]);
        });
        expect.soft(violations, route).toEqual([]);
      }
    }
    expect(errors).toEqual([]);
  });
}

test("Review lifecycle, escaped output, filters and clipboard", async ({
  page,
  context,
}) => {
  await context.grantPermissions(["clipboard-read", "clipboard-write"]);
  let count = 0;
  await page.route("**/api/reviews", async (route) => {
    count++;
    const input = route.request().postDataJSON();
    expect(input.code).toContain("return 100 / divisor;");
    await new Promise((resolve) => setTimeout(resolve, 300));
    await route.fulfill({
      json: {
        summary: "Test findings",
        findings: [
          {
            title: "<img src=x>",
            category: "BUG",
            severity: "HIGH",
            lineNumber: 4,
            explanation: "Zero",
            suggestedFix: "Check divisor",
          },
          {
            title: "Test name",
            category: "READABILITY",
            severity: "LOW",
            lineNumber: 2,
            explanation: "Name",
            suggestedFix: "Rename",
          },
        ],
      },
    });
  });
  await page.goto("/#new");
  await page.getByText("Use example").click();
  await page.getByRole("button", { name: "Review code" }).click();
  await expect(page.getByRole("progressbar")).toBeVisible();
  await expect(page.getByText("<img src=x>")).toBeVisible();
  await expect(page.locator("article img")).toHaveCount(0);
  await page.getByLabel("Category").selectOption("BUG");
  await expect(page.locator("article")).toHaveCount(1);
  await page.getByText("Line 4").click();
  expect(
    await page
      .locator("textarea")
      .evaluate((e) => e.value.slice(e.selectionStart, e.selectionEnd).trim()),
  ).toBe("return 100 / divisor;");
  await page.getByLabel("Copy fix").click();
  expect(await page.evaluate(() => navigator.clipboard.readText())).toBe(
    "Check divisor",
  );
  await page.getByLabel("Clear code").click();
  await expect(page.locator("textarea")).toHaveValue("");
  expect(count).toBe(1);
});

test("Preferences survive reload and unknown routes recover", async ({
  page,
}) => {
  await page.goto("/#settings");
  await page.getByLabel("Default language").selectOption("Python");
  await page.reload();
  await page.getByLabel("New review").click();
  await expect(page.getByLabel("Language")).toHaveValue("Python");
  await page.goto("/#missing");
  await page.getByText("Go to dashboard").click();
  await expect(page.getByText("Total reviews")).toBeVisible();
});

test("Saved reviews, source filtering, pagination and confirmed removal", async ({
  page,
}) => {
  let deleted = false;
  const row = {
    id: "sample",
    language: "Java",
    state: "COMPLETE",
    createdAt: "2026-01-05T00:00:00Z",
    result: { summary: "Saved review", findings: [] },
  };
  await page.route("**/api/history/search?*", (route) => {
    const params = new URL(route.request().url()).searchParams;
    const empty =
      deleted ||
      params.get("source") === "github" ||
      params.get("q") === "absent";
    return route.fulfill({
      json: {
        pages: empty ? 0 : 2,
        rows: empty
          ? []
          : [
              {
                ...row,
                language: params.get("page") === "1" ? "Python" : "Java",
              },
            ],
      },
    });
  });
  await page.route("**/api/history/sample", (route) => {
    expect(route.request().method()).toBe("DELETE");
    expect(Boolean(route.request().headers()["x-csrf-token"])).toBeTruthy();
    deleted = true;
    return route.fulfill({ status: 204 });
  });
  await page.goto("/#history");
  await expect(page.getByText("Saved review")).toBeVisible();
  await page.getByLabel("Next page").click();
  await expect(page.getByText("Python review")).toBeVisible();
  await page.getByLabel("Review source").selectOption("github");
  await expect(page.getByText("No matches")).toBeVisible();
  await page.getByLabel("Review source").selectOption("manual");
  await expect(page.getByText("Java review")).toBeVisible();
  await page.getByLabel("Search history").fill("absent");
  await expect(page.getByText("No matches")).toBeVisible();
  await page.getByLabel("Search history").clear();
  page.once("dialog", (d) => d.accept());
  await page.getByLabel("Delete review").click();
  await expect(page.getByText("Review deleted")).toBeVisible();
  expect(deleted).toBe(true);
});

test("GitHub UI only saves explicit automation choices", async ({ page }) => {
  await page.route("**/api/session", (route) =>
    route.fulfill({
      json: {
        github: true,
        login: "sample",
        allowed: true,
        csrf: "example",
        slug: "demo",
      },
    }),
  );
  let settings = { enabled: false, publish: false };
  await page.route("**/api/repositories", (route) =>
    route.fulfill({ json: [{ id: 7, fullName: "sample/repo", ...settings }] }),
  );
  await page.route("**/api/repositories/7", (route) => {
    expect(route.request().method()).toBe("PUT");
    settings = route.request().postDataJSON();
    return route.fulfill({ status: 204 });
  });
  await page.goto("/#repositories");
  await expect(page.getByText("Install GitHub App")).toHaveAttribute(
    "href",
    "https://github.com/apps/demo/installations/new",
  );
  await page.getByLabel("Search repositories").fill("gone");
  await expect(page.getByText("No matching repositories.")).toBeVisible();
  await page.getByLabel("Search repositories").clear();
  const mode = page.getByLabel("Automation for sample/repo");
  for (const value of ["Dashboard only", "Inline comments", "Off"]) {
    await mode.selectOption(value);
    await expect(mode).toBeEnabled();
    await expect(mode).toHaveValue(value);
    expect(settings).toEqual({
      enabled: value !== "Off",
      publish: value === "Inline comments",
    });
  }
});

test("Timeout keeps the draft without retrying", async ({ page }) => {
  let calls = 0;
  await page.route("**/api/reviews", (route) => {
    calls++;
    return route.fulfill({
      status: 504,
      json: { code: "AI_TIMEOUT", detail: "Review timed out." },
    });
  });
  await page.goto("/#new");
  await page.getByText("Use example").click();
  await page.getByRole("button", { name: "Review code" }).click();
  await expect(page.getByRole("alert")).toHaveText("Review timed out.");
  await expect(page.locator("textarea")).toHaveValue(/Calculator/);
  expect(calls).toBe(1);
});
