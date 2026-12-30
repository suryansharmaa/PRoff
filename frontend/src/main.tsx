import { useEffect, useState } from "react";
import {
  CodeXml,
  FolderGit2,
  History,
  LogOut,
  LayoutDashboard,
  Settings,
} from "lucide-react";
import { api, Session } from "./api";
import { languages } from "./Highlight";
import { Brand, Landing, ThemeToggle, type Theme } from "./Landing";
import { Editor } from "./Editor";
import { Archive } from "./Archive";
import { Repositories } from "./Repositories";
import { Dashboard } from "./Dashboard";
import { Account } from "./Account";
import { NotFound } from "./NotFound";
import { SignIn } from "./SignIn";
import { createRoot } from "react-dom/client";
import "@fontsource-variable/inter";
import "@fontsource-variable/plus-jakarta-sans";
import "@fontsource/instrument-serif/400.css";
import "@fontsource/instrument-serif/400-italic.css";
import "@fontsource-variable/jetbrains-mono";
import "./style.css";

// Synchronously initialize theme before React mounts (no inline script; strict CSP).
function readInitialTheme(): Theme {
  try {
    return localStorage.getItem("proff-theme") === "light" ? "light" : "dark";
  } catch {
    return "dark";
  }
}

function applyTheme(theme: Theme) {
  document.documentElement.dataset.theme = theme;
  const meta = document.querySelector('meta[name="theme-color"]');
  if (meta)
    meta.setAttribute("content", theme === "light" ? "#f7f8fa" : "#191a1d");
}

const initialTheme = readInitialTheme();
applyTheme(initialTheme);

const tabs = [
  ["dashboard", "Dashboard", LayoutDashboard],
  ["new", "New review", CodeXml],
  ["history", "History", History],
  ["repositories", "Repositories", FolderGit2],
  ["settings", "Settings", Settings],
] as const;

function App() {
  const [theme, setTheme] = useState<Theme>(initialTheme);
  useEffect(() => {
    applyTheme(theme);
    try {
      localStorage.setItem("proff-theme", theme);
    } catch {
      // Ignore storage failures in restricted browsing contexts.
    }
  }, [theme]);
  const toggleTheme = () =>
    setTheme((current) => (current === "dark" ? "light" : "dark"));

  const [preferred, save] = useState(() => {
    try {
      return (
        languages.find((l) => l === localStorage.getItem("proff.language")) ||
        "Java"
      );
    } catch {
      return "Java";
    }
  });
  const [route, set] = useState(location.hash.slice(1)),
    [session, ready] = useState<Session>(),
    [error, fail] = useState("");
  useEffect(() => {
    api<Session>("/api/session")
      .then(ready)
      .catch((e) => fail(e.message));
    function change() {
      set(location.hash.slice(1));
    }
    window.addEventListener("hashchange", change);
    return () => window.removeEventListener("hashchange", change);
  }, []);
  const [section, id] = route.split("/");
  const page = tabs.find(
    (t) =>
      t[0] === section &&
      (route === section ||
        (section === "history" && /^history\/[\da-f-]{36}$/.test(route))),
  );
  const isNotFound =
    !page &&
    !["", "overview", "workbench", "reviews", "github", "contact"].includes(route);
  const isDenied = Boolean(
    page && !error && session && session.login && session.allowed === false,
  );
  const isAuthGate = Boolean(
    page && !error && session && (!session.login || session.allowed === false),
  );
  useEffect(() => {
    document.title = isDenied
      ? "Access denied · PRoff"
      : isAuthGate
        ? "Sign in · PRoff"
        : page
          ? `${page[1]} · PRoff`
          : isNotFound
            ? "404 · PRoff"
            : "PRoff";
    if (page) window.scrollTo(0, 0);
    if (!page && route) document.getElementById(route)?.scrollIntoView();
  }, [route, page, isNotFound, isAuthGate, isDenied]);
  if (isNotFound)
    return (
      <>
        <header className="topbar">
          <div className="topbar-inner">
            <Brand />
            <div className="topbar-actions">
              <ThemeToggle theme={theme} onToggle={toggleTheme} />
              <a className="primary" href="#dashboard">
                Dashboard
              </a>
            </div>
          </div>
        </header>
        <NotFound route={route} theme={theme} />
      </>
    );
  if (!page)
    return (
      <Landing
        github={Boolean(session?.github && !session.login)}
        theme={theme}
        onToggleTheme={toggleTheme}
      />
    );
  if (isAuthGate && session)
    return (
      <SignIn
        session={session}
        theme={theme}
        onToggleTheme={toggleTheme}
      />
    );
  return (
    <>
      <header className="topbar workspace-bar">
        <nav aria-label="Workspace" className="topbar-inner">
          <Brand />
          <div className="links">
            {tabs.map(([id, title, Icon]) => (
              <a
                key={id}
                href={"#" + id}
                aria-current={section === id ? "page" : undefined}
                className={section === id ? "active" : ""}
                aria-label={title}
              >
                <Icon />
                <span>{title}</span>
              </a>
            ))}
          </div>
          <div className="topbar-actions">
            <ThemeToggle theme={theme} onToggle={toggleTheme} />
            {session?.github && session.login ? (
              <form action="/logout" method="post">
                <input type="hidden" name="_csrf" value={session.csrf} />
                <button
                  className="icon-btn"
                  aria-label="Sign out"
                  title="Sign out"
                >
                  <LogOut />
                </button>
              </form>
            ) : (
              session &&
              !session.github && <small className="mode-badge">Local</small>
            )}
          </div>
        </nav>
      </header>
      <main className="desk">
        <div className="heading">
          <h1>{page[1]}</h1>
          {session?.login && <small>{session.login}</small>}
        </div>
        <div className="sheet workspace">
          {error ? (
            <div role="alert" className="alert-box">
              <p>{error}</p>
              <button className="secondary" onClick={() => location.reload()}>
                Reconnect
              </button>
            </div>
          ) : !session ? (
            <div role="status" className="skeleton">
              Connecting…
            </div>
          ) : section === "dashboard" ? (
            <Dashboard session={session} />
          ) : section === "settings" ? (
            <Account session={session} preferred={preferred} save={save} />
          ) : route === "new" ? (
            <Editor session={session} preferred={preferred} />
          ) : section === "history" ? (
            <Archive key={id} initial={id} session={session} />
          ) : (
            <Repositories session={session} />
          )}
        </div>
      </main>
    </>
  );
}
createRoot(document.getElementById("root")!).render(<App />);
