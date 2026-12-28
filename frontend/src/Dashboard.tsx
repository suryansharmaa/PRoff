import { useEffect, useState } from "react";
import {
  ArrowRight,
  CheckCircle,
  FolderGit2,
  History,
  ScanLine,
  FileCode2,
  GitPullRequest,
} from "lucide-react";
import { api, Session, Entry, Repo } from "./api";
type Stats = { total: number; reviewed: number; pullRequests: number };
export function Dashboard({ session }: { session: Session }) {
  const [data, set] = useState<{ stats: Stats; recent: Entry[] }>();
  const [repos, connect] = useState<Repo[]>();
  const [error, fail] = useState("");
  const [repoError, report] = useState("");
  useEffect(() => {
    let current = true;
    Promise.all([
      api<Stats>("/api/history/stats"),
      api<Entry[]>("/api/history?page=0"),
    ])
      .then(([stats, rows]) => {
        if (current) set({ stats, recent: rows.slice(0, 5) });
      })
      .catch((e) => {
        if (current) fail(e.message);
      });
    if (session.github)
      api<Repo[]>("/api/repositories")
        .then((r) => {
          if (current) connect(r);
        })
        .catch((e) => {
          if (current) report(e.message);
        });
    return () => {
      current = false;
    };
  }, [session.github]);
  if (error) return <p role="alert">{error}</p>;
  if (!data)
    return (
      <div role="status" className="skeleton">
        Loading reviews...
      </div>
    );
  const { stats, recent } = data;
  return (
    <>
      <div className="welcome">
        <h3>Welcome, {session.login}</h3>
        <a className="primary" href="#new">
          New review <ArrowRight />
        </a>
      </div>
      <div className="metrics">
        <div>
          <History />
          <span>Total reviews</span>
          <strong>{stats.total}</strong>
        </div>
        <div>
          <CheckCircle />
          <span>Results saved</span>
          <strong>{stats.reviewed}</strong>
        </div>
        <div>
          <GitPullRequest />
          <span>Pull request reviews</span>
          <strong>{stats.pullRequests}</strong>
        </div>
      </div>
      <div className="split overview-grid">
        <section>
          <div className="welcome">
            <h3>Recent reviews</h3>
            <a href="#history">
              All history <ArrowRight />
            </a>
          </div>
          {recent.length === 0 ? (
            <div className="empty">
              <ScanLine />
              <h3>No reviews yet</h3>
              <p>Paste a snippet or start with the Java example.</p>
              <a href="#new">
                Open editor <ArrowRight />
              </a>
            </div>
          ) : (
            recent.map((r) => (
              <a className="row" key={r.id} href={"#history/" + r.id}>
                <i>{r.repository ? <GitPullRequest /> : <FileCode2 />}</i>
                <div>
                  <b>
                    {r.repository
                      ? r.repository + " #" + r.pullNumber
                      : r.language}
                  </b>
                  <small>
                    {new Date(r.createdAt).toLocaleString()} ·{" "}
                    {r.state.replaceAll("_", " ")}
                  </small>
                </div>
                {r.result && (
                  <span className="tag">
                    {r.result.findings.length}{" "}
                    {r.result.findings.length === 1 ? "finding" : "findings"}
                  </span>
                )}
              </a>
            ))
          )}
        </section>
        <aside>
          <FolderGit2 />
          <h3>Repositories</h3>
          {!session.github ? (
            <p>Local mode is active. GitHub automation is off.</p>
          ) : repoError ? (
            <p role="alert">{repoError}</p>
          ) : !repos ? (
            <p>Syncing repositories...</p>
          ) : repos.length ? (
            <>
              <p>
                {repos.filter((r) => r.enabled).length} of {repos.length}{" "}
                enabled
              </p>
              {repos.slice(0, 4).map((r) => (
                <small key={r.id}>
                  {r.fullName} · {r.enabled ? "On" : "Off"}
                </small>
              ))}
            </>
          ) : (
            <p>Install the GitHub App on a public repository to start.</p>
          )}
          <a href="#repositories">
            Manage repositories <ArrowRight />
          </a>
        </aside>
      </div>
    </>
  );
}
