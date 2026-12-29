import { useEffect, useState } from "react";
import { ArrowRight, FolderGit2, RefreshCw, ArrowUpRight } from "lucide-react";
import { api, Session, Repo } from "./api";
export function Repositories({ session }: { session: Session }) {
  const [filter, search] = useState("");
  const [rows, set] = useState<Repo[]>([]),
    [msg, show] = useState(""),
    [busy, wait] = useState(false);
  async function load() {
    wait(true);
    show("");
    try {
      set(await api("/api/repositories"));
    } catch (e) {
      show((e as Error).message);
    } finally {
      wait(false);
    }
  }
  useEffect(() => {
    if (session.github) void load();
  }, [session.github]);
  async function update(r: Repo, value: string) {
    wait(true);
    try {
      await api(
        "/api/repositories/" + r.id,
        "PUT",
        { enabled: value !== "Off", publish: value === "Inline comments" },
        session.csrf,
      );
      await load();
      show((previous) => previous || "Settings saved for " + r.fullName);
    } catch (e) {
      show((e as Error).message);
    } finally {
      wait(false);
    }
  }
  if (!session.github)
    return (
      <div className="empty">
        <FolderGit2 />
        <h3>Local workspace</h3>
        <p>
          Start PRoff with the GitHub profile to sign in and manage installed
          repositories. Setup instructions are in the project README.
        </p>
        <a href="#new">
          Review a snippet <ArrowRight />
        </a>
      </div>
    );
  const slug = session.slug.trim();
  const hasSlug = /^[A-Za-z0-9-]+$/.test(slug);
  return (
    <>
      <p>
        Only enable public repositories you own. New pull request changes go to
        Gemini. Inline comments are visible on GitHub.
      </p>
      <div className="toolbar">
        {hasSlug ? (
          <a
            className="primary"
            href={
              "https://github.com/apps/" +
              encodeURIComponent(slug) +
              "/installations/new"
            }
          >
            Install GitHub App <ArrowUpRight />
          </a>
        ) : (
          <small role="status">
            GitHub App slug is not configured. Set GITHUB_APP_SLUG to enable
            installation.
          </small>
        )}
        <button type="button" className="secondary" disabled={busy} onClick={load}>
          Refresh <RefreshCw />
        </button>
      </div>
      <input
        className="repo-search"
        placeholder="Search repositories"
        aria-label="Search repositories"
        value={filter}
        onChange={(e) => search(e.target.value)}
      />
      <p role="status">
        {msg ||
          (busy
            ? "Loading…"
            : !rows.length
              ? "No eligible repositories found."
              : "")}
      </p>
      {!busy &&
        rows.length > 0 &&
        !rows.some((r) =>
          r.fullName.toLowerCase().includes(filter.toLowerCase()),
        ) && <p>No matching repositories.</p>}
      {rows
        .filter((r) => r.fullName.toLowerCase().includes(filter.toLowerCase()))
        .map((r) => (
          <div key={r.id} className="row">
            <div>
              <b>{r.fullName}</b>
              <small>
                {r.enabled
                  ? "Automation enabled"
                  : "Installed · Automation off"}
              </small>
            </div>
            <select
              aria-label={"Automation for " + r.fullName}
              disabled={busy}
              value={
                r.publish
                  ? "Inline comments"
                  : r.enabled
                    ? "Dashboard only"
                    : "Off"
              }
              onChange={(e) => update(r, e.target.value)}
            >
              <option>Off</option>
              <option>Dashboard only</option>
              <option>Inline comments</option>
            </select>
          </div>
        ))}
    </>
  );
}
