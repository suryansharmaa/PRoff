import { useEffect, useState, useRef } from "react";
import {
  ArrowRight,
  LoaderCircle,
  Trash2,
  ScanLine,
  ShieldCheck,
} from "lucide-react";
import { api, Session, Review } from "./api";
import { languages, Highlight } from "./Highlight";
import { Results, CopyButton } from "./Results";
const example =
  "class Calculator {\n    static int calculate() {\n        int divisor = 0;\n        return 100 / divisor;\n    }\n}";
export function Editor({
  session,
  preferred,
}: {
  session: Session;
  preferred: string;
}) {
  const [language, setLanguage] = useState(preferred),
    [code, setCode] = useState(""),
    [error, setError] = useState(""),
    [review, setReview] = useState<Review>(),
    [busy, setBusy] = useState(false);
  const area = useRef<HTMLTextAreaElement>(null),
    mirror = useRef<HTMLPreElement>(null),
    gutter = useRef<HTMLPreElement>(null);
  useEffect(() => {
    if ((review || error) && innerWidth < 801)
      document.getElementById("review-output")?.scrollIntoView();
  }, [review, error]);
  function change(value: string) {
    setCode(value);
    setReview(undefined);
    setError("");
  }
  function jump(n: number) {
    const el = area.current!;
    const lines = el.value.split("\n");
    const start = lines
      .slice(0, n - 1)
      .reduce((total, line) => total + line.length + 1, 0);
    el.focus();
    el.setSelectionRange(start, start + (lines[n - 1]?.length ?? 0));
    el.scrollIntoView({ block: "center" });
    el.scrollTop = Math.max(0, 24 * (n - 5));
  }
  async function submit() {
    if (busy || !code.trim() || !language.trim()) return;
    setBusy(true);
    setError("");
    setReview(undefined);
    try {
      setReview(
        await api<Review>(
          "/api/reviews",
          "POST",
          { language, code },
          session.csrf,
        ),
      );
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setBusy(false);
    }
  }
  return (
    <div className="workgrid">
      <div className="editor">
        <div className="toolbar">
          <input
            aria-label="Language"
            list="languages"
            maxLength={50}
            value={language}
            onChange={(e) => {
              setLanguage(e.target.value);
              change(code);
            }}
            disabled={busy}
          />
          <datalist id="languages">
            {languages.map((l) => (
              <option key={l}>{l}</option>
            ))}
          </datalist>
          <button
            type="button"
            className="secondary"
            disabled={busy}
            onClick={() => {
              setLanguage("Java");
              change(example);
            }}
          >
            Use example
          </button>
          {code && <CopyButton label="Copy code" text={code} />}
          <button
            type="button"
            className="icon-btn danger-hover"
            title="Clear code"
            aria-label="Clear code"
            disabled={busy || !code}
            onClick={() => change("")}
          >
            <Trash2 />
          </button>
        </div>
        <div className="codebox">
          <pre aria-hidden ref={gutter}>
            {code
              .split("\n")
              .map((_, i) => i + 1)
              .join("\n")}
          </pre>
          <div className="source">
            <pre aria-hidden ref={mirror}>
              <Highlight code={code} language={language} />
            </pre>
            <textarea
              ref={area}
              spellCheck={false}
              wrap="off"
              readOnly={busy}
              placeholder="Paste your code here…"
              value={code}
              aria-label="Source code"
              onChange={(e) => change(e.target.value)}
              onScroll={(e) => {
                gutter.current!.scrollTop = e.currentTarget.scrollTop;
                mirror.current!.scrollTop = e.currentTarget.scrollTop;
                mirror.current!.scrollLeft = e.currentTarget.scrollLeft;
              }}
            />
          </div>
        </div>
        <div className="toolbar">
          <small role="status" className={code.length > 10000 ? "warn" : ""}>
            {code.length.toLocaleString()} / 10,000 characters
          </small>
          <button
            type="button"
            className="primary"
            disabled={
              busy || !code.trim() || code.length > 10000 || !language.trim()
            }
            onClick={submit}
          >
            {busy ? (
              <>
                <LoaderCircle className="animate-spin" /> Reviewing…
              </>
            ) : (
              <>
                Review code <ArrowRight />
              </>
            )}
          </button>
        </div>
        {code.length > 10000 && (
          <p role="alert" className="alert-text">
            Shorten the snippet to 10,000 characters or fewer.
          </p>
        )}
        <small className="privacy">
          <ShieldCheck /> Sent to Gemini. Use public or synthetic code without
          secrets. PRoff saves the review, which may quote your code.
        </small>
      </div>
      <div
        id="review-output"
        className="output"
        aria-live="polite"
        aria-busy={busy}
      >
        {review ? (
          <Results review={review} jump={jump} />
        ) : (
          <div className="empty">
            {busy && <progress aria-label="Review in progress" />}
            {busy ? <LoaderCircle className="animate-spin" /> : <ScanLine />}
            <h3>
              {busy
                ? "Reviewing your code"
                : error
                  ? "Review unavailable"
                  : "Review findings"}
            </h3>
            <p role={error ? "alert" : undefined}>
              {error ||
                (busy
                  ? "Successful reviews are saved in History."
                  : "Issues, line references and suggested fixes will appear here.")}
            </p>
          </div>
        )}
      </div>
    </div>
  );
}
