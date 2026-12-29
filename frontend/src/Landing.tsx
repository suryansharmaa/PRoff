import { useState } from "react";
import { ArrowDown, ArrowRight, CodeXml, Moon, Sun } from "lucide-react";
import { Highlight } from "./Highlight";
import { HeroScene } from "./HeroScene";

export type Theme = "dark" | "light";

function MountainRange() {
  return (
    <div className="mountain-wrap" aria-hidden="true">
      <svg
        className="mountain-svg"
        viewBox="0 0 1440 220"
        preserveAspectRatio="none"
        focusable="false"
      >
        {/* Minimalist star / contour stipple dots */}
        <g className="mountain-dots">
          <circle cx="118" cy="46" r="1.2" />
          <circle cx="242" cy="28" r="1" />
          <circle cx="386" cy="54" r="1.1" />
          <circle cx="524" cy="24" r="1.3" />
          <circle cx="676" cy="42" r="1" />
          <circle cx="814" cy="19" r="1.2" />
          <circle cx="964" cy="48" r="1.1" />
          <circle cx="1112" cy="26" r="1.3" />
          <circle cx="1264" cy="44" r="1" />
          <circle cx="1368" cy="30" r="1.2" />
          <circle cx="314" cy="72" r="0.9" />
          <circle cx="604" cy="68" r="0.9" />
          <circle cx="1042" cy="66" r="0.9" />
          <circle cx="1188" cy="62" r="0.9" />
        </g>

        {/* Distant pale ridge */}
        <path
          className="mountain-layer-1"
          d="M0 156 L108 118 L194 134 L318 82 L428 124 L562 66 L690 116 L822 76 L948 122 L1096 58 L1224 114 L1342 84 L1440 120 L1440 220 L0 220 Z"
        />
        <path
          className="mountain-ridge"
          d="M0 156 L108 118 L194 134 L318 82 L428 124 L562 66 L690 116 L822 76 L948 122 L1096 58 L1224 114 L1342 84 L1440 120"
        />

        {/* Mid-far ridge */}
        <path
          className="mountain-layer-2"
          d="M0 174 L146 126 L266 152 L396 98 L518 142 L658 92 L784 136 L916 88 L1042 138 L1178 96 L1298 134 L1440 102 L1440 220 L0 220 Z"
        />
        <path
          className="mountain-ridge"
          d="M0 174 L146 126 L266 152 L396 98 L518 142 L658 92 L784 136 L916 88 L1042 138 L1178 96 L1298 134 L1440 102"
        />

        {/* Mid-near peaks */}
        <path
          className="mountain-layer-3"
          d="M0 192 L176 144 L310 176 L456 120 L592 166 L732 118 L868 164 L1006 116 L1144 162 L1272 126 L1440 158 L1440 220 L0 220 Z"
        />
        <path
          className="mountain-ridge mountain-ridge-strong"
          d="M0 192 L176 144 L310 176 L456 120 L592 166 L732 118 L868 164 L1006 116 L1144 162 L1272 126 L1440 158"
        />

        {/* Foreground blend ridge */}
        <path
          className="mountain-layer-4"
          d="M0 208 L218 168 L374 196 L536 154 L698 194 L874 156 L1042 192 L1214 158 L1362 190 L1440 176 L1440 220 L0 220 Z"
        />
        <path
          className="mountain-ridge"
          d="M0 208 L218 168 L374 196 L536 154 L698 194 L874 156 L1042 192 L1214 158 L1362 190 L1440 176"
        />
      </svg>
    </div>
  );
}

export function Brand({ href = "#overview" }: { href?: string }) {
  return (
    <a href={href} className="brand">
      <i aria-hidden="true">
        <CodeXml size={15} />
      </i>
      PRoff
    </a>
  );
}

export function ThemeToggle({
  theme,
  onToggle,
}: {
  theme: Theme;
  onToggle: () => void;
}) {
  const label =
    theme === "dark" ? "Switch to light theme" : "Switch to dark theme";
  return (
    <button
      type="button"
      className="icon-btn theme-toggle"
      aria-label="Toggle color theme"
      aria-pressed={theme === "light"}
      title={label}
      onClick={onToggle}
    >
      {theme === "dark" ? <Sun /> : <Moon />}
    </button>
  );
}

type Sample = {
  file: string;
  language: string;
  severity: "High" | "Medium" | "Clean";
  line: number | null;
  highlightLine: number;
  startLine: number;
  title: string;
  explanation: string;
  fix: string;
  lines: string[];
};

const samples: Sample[] = [
  {
    file: "OrderService.java",
    language: "Java",
    severity: "High",
    line: 42,
    highlightLine: 42,
    startLine: 39,
    title: "Missing null check",
    explanation:
      "findById() can return null when the order does not exist. Guard before calling getStatus().",
    fix: "return order != null ? order.getStatus() : OrderStatus.MISSING;",
    lines: [
      "public OrderStatus lookupStatus(String id) {",
      "    Order order = orders.findById(id);",
      '    log.debug("Checking order {}", id);',
      "    return order.getStatus();",
      "}",
    ],
  },
  {
    file: "pricing.py",
    language: "Python",
    severity: "Medium",
    line: 18,
    highlightLine: 18,
    startLine: 15,
    title: "Rounding error",
    explanation:
      "Rounding each item before summing drifts on large carts. Sum integer cents first.",
    fix: "return sum(round(p * 108) for p in prices) / 100",
    lines: [
      "def calculate_total(prices: list[float]) -> float:",
      "    if not prices:",
      "        return 0.0",
      "    total = sum(round(p * 1.08, 2) for p in prices)",
      "    return total",
    ],
  },
  {
    file: "Calculator.java",
    language: "Java",
    severity: "High",
    line: 4,
    highlightLine: 4,
    startLine: 1,
    title: "Division by zero",
    explanation:
      "The divisor is hardcoded to zero and throws ArithmeticException at runtime.",
    fix: 'if (divisor == 0) throw new IllegalArgumentException("Zero divisor");',
    lines: [
      "class Calculator {",
      "    static int calculate() {",
      "        int divisor = 0;",
      "        return 100 / divisor;",
      "    }",
      "}",
    ],
  },
  {
    file: "filter.ts",
    language: "TypeScript",
    severity: "Clean",
    line: null,
    highlightLine: 3,
    startLine: 1,
    title: "No findings",
    explanation:
      "Handles empty arrays cleanly and returns a new list without mutating input.",
    fix: "No change needed.",
    lines: [
      "export function activeUsers(items: User[]): User[] {",
      "  if (items.length === 0) return [];",
      "  return items.filter((item) => item.active);",
      "}",
    ],
  },
  {
    file: "client.go",
    language: "Go",
    severity: "Clean",
    line: null,
    highlightLine: 7,
    startLine: 1,
    title: "No findings",
    explanation:
      "Configures a request timeout and closes the response body before returning.",
    fix: "No change needed.",
    lines: [
      "func fetchStatus(url string) (int, error) {",
      "    client := &http.Client{Timeout: 5 * time.Second}",
      "    resp, err := client.Get(url)",
      "    if err != nil {",
      "        return 0, err",
      "    }",
      "    defer resp.Body.Close()",
      "    return resp.StatusCode, nil",
      "}",
    ],
  },
];

export function Landing({
  github,
  theme,
  onToggleTheme,
}: {
  github: boolean;
  theme: Theme;
  onToggleTheme: () => void;
}) {
  const [idx, select] = useState(0);
  const current = samples[idx];
  const tone =
    current.severity === "High"
      ? "high"
      : current.severity === "Medium"
        ? "medium"
        : "clean";

  return (
    <>
      <header className="topbar">
        <div className="topbar-inner">
          <Brand />
          <div className="topbar-actions">
            <ThemeToggle theme={theme} onToggle={onToggleTheme} />
            <a
              className="secondary nav-login"
              href={github ? "/oauth2/authorization/github" : "#dashboard"}
            >
              {github ? "Log in" : "Dashboard"}
            </a>
            <a className="primary" href="#new">
              Get started
            </a>
          </div>
        </div>
      </header>

      <main>
        {/* Screen 1 — Pure Typographic Front Screen over 3D Monochrome Terrain */}
        <section id="overview" className="hero-screen">
          <HeroScene theme={theme} />
          <div className="hero-center">
            <p className="hero-eyebrow">
              CODE REVIEW · SNIPPETS &amp; GITHUB PRS
            </p>
            <h1>
              <span className="hero-strong">Review code</span>
              <span className="hero-soft">
                before you <em className="serif-accent">merge.</em>
              </span>
            </h1>
            <p className="hero-subline">
              Trace bugs to exact lines, verify suggested fixes, and keep pull
              request reviews quiet and focused.
            </p>
            <div className="hero-buttons hero-actions">
              <a className="primary" href="#new">
                Get started <ArrowRight />
              </a>
              <a
                className="secondary"
                href={github ? "/oauth2/authorization/github" : "#dashboard"}
              >
                {github ? "Log in" : "Dashboard"}
              </a>
            </div>
          </div>
          <a className="scroll-cue" href="#workbench">
            Explore the workbench <ArrowDown />
          </a>
        </section>

        {/* Screen 2 — Interactive Workbench & Capability Split */}
        <section id="workbench" className="workbench-section">
          <div className="workbench-head">
            <p className="section-eyebrow">INTERACTIVE INSPECTION</p>
            <h2>
              Inspect a finding{" "}
              <em className="serif-accent">line by line.</em>
            </h2>
          </div>

          <div className="workbench-wrap">
            <div className="frame preview">
              <div className="stage-artifact">
                <div
                  className="stage-tabs"
                  role="group"
                  aria-label="Sample files"
                >
                  {samples.map((item, i) => {
                    const dotTone =
                      item.severity === "High"
                        ? "dot-high"
                        : item.severity === "Medium"
                          ? "dot-medium"
                          : "dot-clean";
                    return (
                      <button
                        type="button"
                        key={item.file}
                        aria-pressed={idx === i}
                        className={
                          "sample stage-tab" + (idx === i ? " selected" : "")
                        }
                        onClick={() => select(i)}
                      >
                        <span
                          className={"tab-dot " + dotTone}
                          aria-hidden="true"
                        />
                        <span>{item.file}</span>
                      </button>
                    );
                  })}
                </div>

                <div
                  className="stage-code"
                  role="region"
                  aria-label={current.file}
                  tabIndex={0}
                >
                  {current.lines.map((line, i) => {
                    const lineNumber = current.startLine + i;
                    const flagged = lineNumber === current.highlightLine;
                    return (
                      <div
                        key={current.file + "-" + lineNumber}
                        className={
                          "stage-line" +
                          (flagged ? " stage-line-" + tone : "")
                        }
                      >
                        <span className="stage-ln" aria-hidden="true">
                          {lineNumber}
                        </span>
                        <span className="stage-text">
                          <Highlight code={line} language={current.language} />
                        </span>
                      </div>
                    );
                  })}
                </div>

                <aside key={current.file} className="stage-annotation">
                  <div className="annotation-head">
                    <span className={"tag " + current.severity}>
                      {current.severity}
                    </span>
                    <span className="annotation-ref">
                      {current.file}
                      {current.line ? " · Line " + current.line : ""}
                    </span>
                  </div>
                  <h3>{current.title}</h3>
                  <p>{current.explanation}</p>
                  <div className="annotation-fix">
                    <span className="fix-label">Suggested fix</span>
                    <code>{current.fix}</code>
                  </div>
                  <div className="annotation-foot">
                    <a className="annotation-link" href="#new">
                      Review code <ArrowRight />
                    </a>
                  </div>
                </aside>
              </div>
            </div>
          </div>

          <div className="capabilities">
            <div className="capabilities-grid">
              <div className="capability">
                <h3>Snippet Review</h3>
                <p>
                  Paste up to 10,000 characters, jump directly to flagged lines,
                  and keep searchable history without storing raw source code.
                </p>
                <a className="capability-link" href="#new">
                  Open editor <ArrowRight />
                </a>
              </div>
              <div className="capability">
                <h3>GitHub Pull Requests</h3>
                <p>
                  Connect public repositories via the GitHub App, automatically
                  review new PR diffs, and optionally post inline review
                  comments.
                </p>
                <a className="capability-link" href="#repositories">
                  Manage repositories <ArrowRight />
                </a>
              </div>
            </div>
          </div>
        </section>
      </main>

      <footer className="site-footer">
        <div className="footer-top">
          <div className="footer-summary">
            <Brand />
            <p>
              Structured code reviews for snippets and GitHub pull requests.
            </p>
          </div>
          <div className="footer-columns">
            <div className="footer-group">
              <b>Workspace</b>
              <a href="#new">New review</a>
              <a href="#dashboard">Dashboard</a>
              <a href="#history">History</a>
              <a href="#repositories">Repositories</a>
              <a href="#settings">Settings</a>
            </div>
            <div className="footer-group">
              <b>Platform</b>
              <a href="#workbench">Workbench</a>
              {github ? (
                <a href="/oauth2/authorization/github">GitHub sign-in</a>
              ) : (
                <span className="footer-status">Local mode</span>
              )}
            </div>
          </div>
        </div>
        <div className="footer-bottom">
          <span className="footer-brand-note">PRoff</span>
          <span className="footer-sep" aria-hidden="true">
            ·
          </span>
          <p className="footer-note">
            Source code is sent to Gemini for analysis and is never persisted.
          </p>
        </div>
        <MountainRange />
      </footer>
    </>
  );
}
