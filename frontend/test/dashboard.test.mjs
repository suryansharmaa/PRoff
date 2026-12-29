import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { setTimeout as sleep } from "node:timers/promises";
import { JSDOM } from "jsdom";

async function screen(
  t,
  route = "",
  github = false,
  failure = false,
  sessionOverride = null,
  historyRows = [],
) {
  const dom = new JSDOM(readFileSync("dist/index.html", "utf8"), {
    url: "http://localhost/" + route,
    runScripts: "outside-only",
  });
  t.after(() => dom.window.close());
  const { window: w } = dom,
    doc = w.document;
  w.scrollTo = () => {};
  w.HTMLElement.prototype.scrollIntoView = () => {};
  const calls = [];
  w.fetch = async (url, options) => {
    calls.push([url, options]);
    if (url === "/api/session")
      return Response.json(
        sessionOverride ?? {
          login: github ? "" : "Local developer",
          github,
          csrf: "test",
          slug: "",
        },
      );
    if (url === "/api/reviews")
      return failure
        ? Response.json({ detail: "AI service unavailable" }, { status: 502 })
        : Response.json({
            summary: "Definite bug",
            findings: [
              {
                lineNumber: 4,
                title: "Zero divisor",
                severity: "HIGH",
                category: "BUG",
                explanation: "Zero",
                suggestedFix: "Check first",
              },
            ],
          });
    if (url === "/api/history/stats")
      return Response.json({ total: 17, reviewed: 15, pullRequests: 3 });
    if (url === "/api/repositories") return Response.json([]);
    if (url.startsWith("/api/history/search"))
      return Response.json({
        rows: historyRows,
        pages: historyRows.length ? 1 : 0,
      });
    if (url.startsWith("/api/history")) return Response.json([]);
    throw Error("Unexpected URL");
  };
  w.eval(
    readFileSync(
      "dist" + doc.querySelector("script").getAttribute("src"),
      "utf8",
    ),
  );
  async function waitFor(text) {
    for (let i = 0; i < 100; i++) {
      if (doc.body.textContent.includes(text)) return;
      await sleep(12);
    }
    assert.fail("Missing " + text + " in " + doc.body.textContent);
  }
  async function waitForTitle(title) {
    for (let i = 0; i < 100; i++) {
      if (doc.title === title) return;
      await sleep(12);
    }
    assert.equal(doc.title, title);
  }
  function click(label) {
    const el = [...doc.querySelectorAll("button,a")].find(
      (b) => b.textContent.trim() === label,
    );
    assert.ok(el && !el.disabled, label);
    el.click();
  }
  return { doc, w, waitFor, waitForTitle, click, calls };
}
test("Landing to review, source preservation and line navigation", async (t) => {
  const { doc, waitFor, click, calls } = await screen(t);
  await waitFor("Get started");
  click("Get started");
  await waitFor("Use example");
  click("Use example");
  await sleep(25);
  click("Review code");
  await waitFor("Zero divisor");
  click("Line 4");
  const code = doc.querySelector("textarea");
  assert.equal(
    code.value.slice(code.selectionStart, code.selectionEnd).trim(),
    "return 100 / divisor;",
  );
  const submissions = calls.filter(([url]) => url === "/api/reviews");
  assert.equal(submissions.length, 1);
  assert.deepEqual(JSON.parse(submissions[0][1].body), {
    language: "Java",
    code: code.value,
  });
  click("History");
  await waitFor("No saved reviews");
  click("Repositories");
  await waitFor("Local workspace");
});
test("Failure keeps source available without a retry", async (t) => {
  const { doc, waitFor, click, calls } = await screen(t, "#new", false, true);
  await waitFor("Use example");
  click("Use example");
  await sleep(25);
  click("Review code");
  await waitFor("AI service unavailable");
  assert.match(doc.querySelector("textarea").value, /Calculator/);
  assert.equal(calls.filter(([url]) => url === "/api/reviews").length, 1);
});
test("GitHub workspace requires login", async (t) => {
  const { doc, waitFor, waitForTitle } = await screen(t, "#new", true);
  await waitFor("Continue with GitHub");
  await waitForTitle("Sign in · PRoff");
  assert.equal(doc.querySelector("textarea"), null);
  assert.equal(doc.querySelector('nav[aria-label="Workspace"]'), null);
  assert.equal(doc.querySelector('a[href="#dashboard"]'), null);
  assert.equal(doc.querySelector('a[href="#history"]'), null);
  assert.equal(
    doc.querySelector('a[href="/oauth2/authorization/github"]')?.textContent.trim(),
    "Continue with GitHub",
  );
  assert.equal(doc.querySelector("header .brand")?.getAttribute("href"), "/");
  assert.ok(
    doc.querySelector('button[aria-label="Toggle color theme"]'),
    "Theme toggle should remain visible on sign-in screen",
  );
});

test("Sign-in screen displays error banner when login fails", async (t) => {
  const { doc, waitFor, waitForTitle } = await screen(
    t,
    "?login=failed#dashboard",
    true,
  );
  await waitFor("GitHub sign-in failed.");
  await waitForTitle("Sign in · PRoff");
  const alert = doc.querySelector('[role="alert"]');
  assert.ok(alert, "Expected role=alert banner");
  assert.match(alert.textContent, /GitHub sign-in failed/);
  assert.equal(doc.querySelector('nav[aria-label="Workspace"]'), null);
});

test("Access denied renders full-screen gate with CSRF sign-out form", async (t) => {
  const { doc, waitFor, waitForTitle } = await screen(
    t,
    "#settings",
    true,
    false,
    {
      login: "unauthorized-user",
      allowed: false,
      github: true,
      csrf: "csrf-token-123",
      slug: "",
    },
  );
  await waitFor("Access denied.");
  await waitForTitle("Access denied · PRoff");
  assert.equal(doc.querySelector('nav[aria-label="Workspace"]'), null);
  const alert = doc.querySelector('[role="alert"]');
  assert.ok(alert, "Expected role=alert message");
  assert.match(alert.textContent, /unauthorized-user/);
  assert.ok(
    alert.classList.contains("signin-notice"),
    "Expected centered signin-notice style",
  );
  const form = doc.querySelector('form[action="/logout"][method="post"]');
  assert.ok(form, "Expected POST /logout form");
  assert.equal(
    form.querySelector('input[type="hidden"][name="_csrf"]')?.value,
    "csrf-token-123",
  );
  assert.match(
    form.querySelector('button[type="submit"]')?.textContent ?? "",
    /Sign out/,
  );
});

test("Dashboard uses account totals from the API", async (t) => {
  const { doc, waitFor, calls } = await screen(t, "#dashboard");
  await waitFor("Total reviews");
  assert.deepEqual(
    [...doc.querySelectorAll(".metrics strong")].map((n) => n.textContent),
    ["17", "15", "3"],
  );
  assert.ok(calls.every(([, options]) => options.method === "GET"));
});
test("Unknown pages have a working route back", async (t) => {
  const { waitFor, click } = await screen(t, "#unknown");
  await waitFor("Page not found");
  click("Go to dashboard");
  await waitFor("Total reviews");
});
test("Repositories hides install link when GitHub App slug is blank", async (t) => {
  const { doc, waitFor } = await screen(t, "#repositories", true, false, {
    login: "me",
    allowed: true,
    github: true,
    csrf: "test",
    slug: "   ",
  });
  await waitFor("GitHub App slug is not configured");
  assert.equal(doc.querySelector('a[href*="/apps/"]'), null);
});
test("Archive shows sanitized error details for failed jobs", async (t) => {
  const { waitFor } = await screen(
    t,
    "#history",
    false,
    false,
    null,
    [
      {
        id: "11111111-1111-1111-1111-111111111111",
        createdAt: "2026-12-28T00:00:00Z",
        language: "Diff",
        repository: "me/sample",
        pullNumber: 7,
        state: "FAILED",
        errorCode: "RATE_LIMITED",
      },
    ],
  );
  await waitFor("Rate limit reached. Try again later.");
});
test("Theme defaults to dark, toggles to light with persistence, and toggles back", async (t) => {
  const { doc, w, waitFor } = await screen(t);
  await waitFor("Get started");
  assert.equal(doc.documentElement.dataset.theme, "dark");
  const toggle = doc.querySelector('button[aria-label="Toggle color theme"]');
  assert.ok(toggle, "Theme toggle button should exist");
  toggle.click();
  await sleep(20);
  assert.equal(doc.documentElement.dataset.theme, "light");
  assert.equal(w.localStorage.getItem("proff-theme"), "light");
  toggle.click();
  await sleep(20);
  assert.equal(doc.documentElement.dataset.theme, "dark");
  assert.equal(w.localStorage.getItem("proff-theme"), "dark");
});
