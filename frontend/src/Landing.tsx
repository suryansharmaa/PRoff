import { useAnimate } from "motion/react-mini";
import { useState, useEffect } from "react";
import {
  ArrowDown,
  ArrowUp,
  ArrowUpRight,
  ArrowRight,
  CodeXml,
  GitPullRequest,
  FileCode2,
  History,
  LayoutDashboard,
  GitBranch,
  ScanLine,
  FileDiff,
  ShieldCheck,
  Braces,
} from "lucide-react";

export function Brand() {
  return (
    <a href="#overview" className="brand">
      <i>
        <CodeXml size={17} />
      </i>
      PRoff
    </a>
  );
}

const samples = [
  [
    "OrderService.java",
    "Java",
    "High",
    "42",
    "Missing null check",
    "An order can be absent. Check it before reading its status.",
  ],
  [
    "filter.ts",
    "TypeScript",
    "Clean",
    "",
    "No findings",
    "The function handles an empty array and preserves the original list.",
  ],
  [
    "pricing.py",
    "Python",
    "Medium",
    "18",
    "Rounding error",
    "Sum prices in cents before converting to a display amount.",
  ],
  [
    "client.go",
    "Go",
    "Clean",
    "",
    "No findings",
    "The request has a timeout and closes the response body.",
  ],
  [
    "Calculator.java",
    "Java",
    "High",
    "4",
    "Division by zero",
    "The divisor is always zero. Validate it before dividing.",
  ],
];
export function Landing({ github }: { github: boolean }) {
  const [scope, animate] = useAnimate();
  useEffect(() => {
    if (
      window.matchMedia?.("(prefers-reduced-motion: reduce)").matches ||
      !Element.prototype.animate
    )
      return;
    const entrance = animate(
      ".hero",
      { opacity: [0, 1], transform: ["translateY(14px)", "translateY(0)"] },
      { duration: 0.55, ease: "easeOut" },
    );
    return () => entrance.stop();
  }, []);
  const [idx, select] = useState(4);
  const [active, set] = useState("overview");
  const [blur, adjust] = useState(1);
  useEffect(() => {
    function scroll() {
      adjust(Math.max(0, 1 - window.scrollY / 250));
      set(
        ["contact", "github", "reviews", "overview"].find(
          (id) =>
            (document.getElementById(id)?.getBoundingClientRect().top ??
              Infinity) <
            innerHeight * 0.53,
        ) ?? "overview",
      );
    }
    scroll();
    window.addEventListener("scroll", scroll);
    return () => window.removeEventListener("scroll", scroll);
  }, []);
  const row = samples[idx];
  const links = ["Overview", "Reviews", "GitHub", "Contact"].map((s) => (
    <a
      key={s}
      className={active === s.toLowerCase() ? "active" : ""}
      href={"#" + s.toLowerCase()}
    >
      {s}
    </a>
  ));
  return (
    <>
      <nav className="pill">
        <Brand />
        <div className="links">{links}</div>
        <a
          className="quiet"
          href={github ? "/oauth2/authorization/github" : "#dashboard"}
        >
          {github ? "Log in" : "Dashboard"}
        </a>
        <a className="primary" href="#new">
          Get started
        </a>
      </nav>
      <main ref={scope}>
        <section id="overview">
          <div className="hero">
            <h1>
              Review code
              <br />
              before you merge.
            </h1>
            <p>
              Find bugs, see the exact lines, and get practical fixes for
              snippets and GitHub pull requests.
            </p>
          </div>
          <div
            className="frame preview"
            style={{
              filter: "blur(" + blur * 2.7 + "px)",
              transform: "scale(" + (1 - blur * 0.033) + ")",
            }}
          >
            <div className="sheet">
              <div className="strip">
                <strong>PRoff</strong>
                <span>
                  <LayoutDashboard /> Dashboard
                </span>
                <span>
                  <FileCode2 /> Reviews
                </span>
                <small>Sample workspace</small>
              </div>
              <div className="split">
                <div>
                  <h3>Recent reviews</h3>
                  {samples.map(([name, lang, level, line], i) => (
                    <button
                      className={"sample row " + (idx === i ? "selected" : "")}
                      key={name}
                      aria-pressed={idx === i}
                      onClick={() => select(i)}
                    >
                      <i>
                        <FileCode2 />
                      </i>
                      <div>
                        <b>{name}</b>
                        <small>
                          {lang} · {i === 2 ? "Pull request" : "Manual review"}
                        </small>
                      </div>
                      <span className={"tag " + level}>{level}</span>
                      <b>{line ? "1 issue" : "0 issues"}</b>
                    </button>
                  ))}
                </div>
                <aside key={idx}>
                  <ScanLine size={23} />
                  <span className={"tag " + row[2]}>{row[2]}</span>
                  <h3>{row[4]}</h3>
                  <p>{row[5]}</p>
                  <small>
                    {row[0]} {row[3] && "· Line " + row[3]}
                  </small>
                  <a href="#new">
                    Review code <ArrowRight />
                  </a>
                </aside>
              </div>
            </div>
          </div>
          <a className="down" href="#reviews">
            Explore reviews <ArrowDown />
          </a>
        </section>
        <section id="reviews" className="feature">
          <h2>From code to a fix.</h2>
          <p>Follow each finding back to the line that needs attention.</p>
          <div className="steps">
            {[
              [
                Braces,
                "Add your code",
                "Choose a language and paste up to 10,000 characters.",
              ],
              [
                ScanLine,
                "Check the evidence",
                "Read the impact and severity of each finding.",
              ],
              [
                History,
                "Revisit the review",
                "Open past results without resubmitting your code.",
              ],
            ].map(([Icon, title, body], i) => (
              <article key={i}>
                <div className="flex justify-between">
                  <Icon />
                  <small>0{i + 1}</small>
                </div>
                <h3>{String(title)}</h3>
                <p>{String(body)}</p>
              </article>
            ))}
          </div>
        </section>
        <section id="github" className="feature">
          <h2>Review pull requests.</h2>
          <p>
            Connect a public repository through the GitHub App and decide where
            findings appear.
          </p>
          <div className="steps">
            <article>
              <GitBranch />
              <h3>Repository access</h3>
              <p>Enable reviews for individual repositories you own.</p>
            </article>
            <article>
              <FileDiff />
              <h3>Added lines</h3>
              <p>
                Trace comments to changed files and lines in the pull request.
              </p>
            </article>
            <article>
              <ShieldCheck />
              <h3>Publishing controls</h3>
              <p>Keep results in PRoff or turn on inline GitHub comments.</p>
            </article>
          </div>
          <a className="primary" href="#repositories">
            <GitPullRequest /> Repositories
          </a>
        </section>
        <section className="closing">
          <div>
            <h2>Ready to review?</h2>
            <p>Start with a snippet or connect a public repository.</p>
          </div>
          <a href="#new" className="primary">
            Start a review <ArrowUpRight />
          </a>
        </section>
      </main>
      <footer id="contact">
        <div>
          <Brand />
          <p>AI code review for developers.</p>
        </div>
        <div>
          <b>Product</b>
          {links.slice(0, 3)}
        </div>
        <div>
          <b>Contact</b>
          <a href="https://github.com/suryansharmaa/PRoff">
            GitHub <ArrowUpRight />
          </a>
          <a href="https://github.com/suryansharmaa/PRoff/issues">
            Report an issue
          </a>
        </div>
        <a href="#overview">
          Back to top <ArrowUp />
        </a>
      </footer>
    </>
  );
}
