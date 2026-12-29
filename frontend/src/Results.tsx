import { useState } from "react";
import { CheckCircle, Filter, Copy } from "lucide-react";
import { Review } from "./api";
export function CopyButton({ text, label }: { text: string; label: string }) {
  const [message, set] = useState("");
  async function copy() {
    try {
      await navigator.clipboard.writeText(text);
      set("Copied");
    } catch {
      set("Select and copy manually");
    }
    setTimeout(() => set(""), 2500);
  }
  return (
    <button
      type="button"
      className="ghost copy-btn"
      aria-label={label}
      onClick={copy}
      title={label}
    >
      <Copy />
      {message && <span aria-live="polite">{message}</span>}
    </button>
  );
}

export function Results({
  review,
  jump,
}: {
  review: Review;
  jump?: (n: number) => void;
}) {
  const [severity, filter] = useState("");
  const [category, setCategory] = useState("");
  const categories = [...new Set(review.findings.map((f) => f.category))];
  const levels = [...new Set(review.findings.map((f) => f.severity))];
  return (
    <div className="result">
      <h3>
        {review.findings.length === 0 ? (
          <>
            <CheckCircle className="clean-icon" /> No findings
          </>
        ) : (
          review.findings.length +
          " finding" +
          (review.findings.length === 1 ? "" : "s")
        )}
      </h3>
      <p>{review.summary}</p>
      <div className="filters">
        <CopyButton
          label="Copy review"
          text={JSON.stringify(review, null, 2)}
        />
        {categories.length > 1 && (
          <select
            aria-label="Category"
            value={category}
            onChange={(e) => setCategory(e.target.value)}
          >
            <option value="">All categories</option>
            {categories.map((x) => (
              <option key={x}>{x}</option>
            ))}
          </select>
        )}
        {levels.length > 1 && (
          <label>
            <Filter />
            <select
              aria-label="Severity"
              value={severity}
              onChange={(e) => filter(e.target.value)}
            >
              <option value="">All severities</option>
              {levels.map((x) => (
                <option key={x}>{x}</option>
              ))}
            </select>
          </label>
        )}
      </div>
      {!review.findings.some(
        (x) =>
          (!category || x.category === category) &&
          (!severity || x.severity === severity),
      ) &&
        review.findings.length > 0 && <p>No matching findings.</p>}
      {review.findings
        .filter(
          (x) =>
            (!category || x.category === category) &&
            (!severity || x.severity === severity),
        )
        .map((f, i) => (
          <article key={i} className="finding-card">
            <div className="finding-meta">
              <span className={"tag " + f.severity}>{f.severity}</span>
              <span className="category-label">
                {f.category.replaceAll("_", " ")}
              </span>
              {f.lineNumber && !jump && (
                <small className="line-ref">Line {f.lineNumber}</small>
              )}
              {f.lineNumber && jump && (
                <button
                  type="button"
                  className="line-btn"
                  disabled={!jump}
                  onClick={() => jump?.(f.lineNumber!)}
                >
                  Line {f.lineNumber}
                </button>
              )}
            </div>
            <h4>{f.title}</h4>
            <p>{f.explanation}</p>
            <div className="fix-box">
              <div className="fix-head">
                <b>Suggested fix</b>
                <CopyButton label="Copy fix" text={f.suggestedFix} />
              </div>
              <p className="fix-body">{f.suggestedFix}</p>
            </div>
          </article>
        ))}
    </div>
  );
}
