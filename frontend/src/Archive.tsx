import { useEffect, useState } from "react";
import {
  ArrowRight,
  History,
  RefreshCw,
  Trash2,
  ArrowUpRight,
  ChevronLeft,
  ChevronRight,
  FileCode2,
} from "lucide-react";
import { api, Session, Entry } from "./api";
import { Results } from "./Results";
const errorMessages: Record<string, string> = {
  RATE_LIMITED: "Rate limit reached. Try again later.",
  TIMEOUT: "The request timed out before completing.",
  AUTH_FAILED: "GitHub authorization failed. Check app access.",
  UPSTREAM_ERROR: "An upstream service returned an error.",
  INTERRUPTED: "Processing was interrupted. The job was not retried.",
  INTERNAL_ERROR: "An unexpected internal error occurred.",
};

function describeError(code?: string | null): string {
  return (code && errorMessages[code]) || "";
}

export function Archive({
  session,
  initial,
}: {
  session: Session;
  initial?: string;
}) {
  const [rows, set] = useState<Entry[]>([]),
    [page, go] = useState(0),
    [selected, choose] = useState(initial || ""),
    [query, search] = useState(""),
    [error, fail] = useState(""),
    [loading, wait] = useState(true);
  const [source, setSource] = useState("all"),
    [pages, setPages] = useState(0);
  const [notice, notify] = useState("");
  const [revision, refresh] = useState(0);
  useEffect(() => {
    let alive = true;
    wait(true);
    fail("");
    const timer = setTimeout(
      () => {
        const params = new URLSearchParams({
          page: String(page),
          q: query,
          source,
        });
        api<{ rows: Entry[]; pages: number }>("/api/history/search?" + params)
          .then((data) => {
            if (!alive) return;
            set(data.rows);
            setPages(data.pages);
            if (page > 0 && page >= data.pages) go(Math.max(0, data.pages - 1));
          })
          .catch((e) => {
            if (alive) fail(e.message);
          })
          .finally(() => {
            if (alive) wait(false);
          });
      },
      query ? 250 : 0,
    );
    return () => {
      alive = false;
      clearTimeout(timer);
    };
  }, [page, revision, source, query]);
  const entry = rows.find((e) => e.id === selected) ?? rows[0];
  useEffect(() => {
    if (initial && entry?.id === initial && innerWidth < 801)
      document.getElementById("details")?.scrollIntoView();
  }, [initial, entry?.id]);
  async function remove(e: Entry) {
    if (!confirm("Delete this saved review?")) return;
    try {
      await api("/api/history/" + e.id, "DELETE", undefined, session.csrf);
      notify("Review deleted");
      refresh((x) => x + 1);
    } catch (e) {
      fail((e as Error).message);
    }
  }
  return (
    <>
      {notice && (
        <p role="status" className="status-banner">
          {notice}
        </p>
      )}
      <div className="toolbar archive-tools">
        <input
          maxLength={100}
          placeholder="Search reviews"
          aria-label="Search history"
          value={query}
          onChange={(e) => {
            search(e.target.value);
            go(0);
            notify("");
          }}
        />
        <select
          aria-label="Review source"
          value={source}
          onChange={(e) => {
            setSource(e.target.value);
            go(0);
          }}
        >
          <option value="all">All sources</option>
          <option value="manual">Manual</option>
          <option value="github">GitHub</option>
        </select>
        <button
          type="button"
          className="icon-btn"
          onClick={() => refresh((x) => x + 1)}
          aria-label="Refresh history"
          title="Refresh history"
        >
          <RefreshCw />
        </button>
        <div className="pager">
          <button
            type="button"
            className="icon-btn"
            disabled={!page || loading}
            onClick={() => go(page - 1)}
            aria-label="Previous page"
            title="Previous page"
          >
            <ChevronLeft />
          </button>
          <span className="page-num">{page + 1}</span>
          <button
            type="button"
            className="icon-btn"
            disabled={page + 1 >= pages || loading}
            onClick={() => go(page + 1)}
            aria-label="Next page"
            title="Next page"
          >
            <ChevronRight />
          </button>
        </div>
      </div>
      {error ? (
        <p role="alert">{error}</p>
      ) : loading ? (
        <p>Loading history…</p>
      ) : !entry ? (
        <div className="empty">
          <History />
          <h3>
            {query || source !== "all"
              ? "No matches"
              : "No saved reviews on this page"}
          </h3>
          <a href="#new">
            Start a review <ArrowRight />
          </a>
        </div>
      ) : (
        <div className="split archive">
          <div>
            {rows.map((e) => (
              <button
                aria-pressed={entry.id === e.id}
                key={e.id}
                onClick={() => {
                  choose(e.id);
                  if (innerWidth < 801)
                    document.getElementById("details")?.scrollIntoView();
                }}
                className={"row " + (entry.id === e.id ? "selected" : "")}
              >
                <i>
                  <FileCode2 />
                </i>
                <div>
                  <b>
                    {e.repository
                      ? e.repository + " #" + e.pullNumber
                      : e.language}
                  </b>
                  <small>
                    {e.repository ? "GitHub" : "Manual"} ·{" "}
                    {new Date(e.createdAt).toLocaleString()}
                  </small>
                </div>
                <span className="tag">
                  {e.result
                    ? e.result.findings.length +
                      (e.result.findings.length === 1 ? " issue" : " issues")
                    : e.state}
                </span>
              </button>
            ))}
          </div>
          <aside id="details">
            {initial &&
              selected === initial &&
              entry.id !== initial &&
              !query &&
              !page &&
              source === "all" &&
              !notice && (
                <p role="status">
                  The requested review is unavailable on this page. Showing the
                  newest result.
                </p>
              )}
            <h3>
              {entry.repository
                ? entry.repository + " #" + entry.pullNumber
                : entry.language + " review"}
            </h3>
            <div className="filters">
              {[...new Set(entry.result?.findings.map((x) => x.severity))].map(
                (level) => (
                  <span key={level} className={"tag " + level}>
                    {level}
                  </span>
                ),
              )}
            </div>
            <div className="detail-meta">
              <span className="state-label">
                {entry.state.replaceAll("_", " ")}
              </span>
              {!entry.repository ? (
                <button
                  type="button"
                  className="icon-btn danger-hover"
                  aria-label="Delete review"
                  title="Delete review"
                  onClick={() => remove(entry)}
                >
                  <Trash2 />
                </button>
              ) : (
                <a
                  className="secondary"
                  href={
                    "https://github.com/" +
                    entry.repository +
                    "/pull/" +
                    entry.pullNumber
                  }
                >
                  View PR <ArrowUpRight />
                </a>
              )}
            </div>
            {entry.repository && (
              <small>Line numbers refer to the combined diff.</small>
            )}
            {entry.state === "POST_FAILED" && (
              <p role="alert">
                Review saved. GitHub comment delivery failed.
                {describeError(entry.errorCode)
                  ? " " + describeError(entry.errorCode)
                  : ""}
              </p>
            )}
            {entry.result ? (
              <Results key={entry.id} review={entry.result} />
            ) : (
              <p>
                {entry.state === "FAILED"
                  ? "Review failed." +
                    (describeError(entry.errorCode)
                      ? " " + describeError(entry.errorCode)
                      : " Check GitHub access and service availability.")
                  : entry.state === "INTERRUPTED"
                    ? "Processing was interrupted. The job was not retried."
                    : ["RUNNING", "QUEUED"].includes(entry.state)
                      ? "Refresh to check this review."
                      : "No result saved. The diff may be unsupported, outdated or unavailable."}
              </p>
            )}
          </aside>
        </div>
      )}
    </>
  );
}
