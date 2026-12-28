import { useEffect, useState } from "react";
import {
  ArrowRight,
  CodeXml,
  FolderGit2,
  History,
  LogOut,
  LayoutDashboard,
  Settings,
} from "lucide-react";
import { api, Session } from "./api";
import { languages } from "./Highlight";
import { Brand, Landing } from "./Landing";
import { Editor } from "./Editor";
import { Archive } from "./Archive";
import { Repositories } from "./Repositories";
import { Dashboard } from "./Dashboard";
import { Account } from "./Account";
import { createRoot } from "react-dom/client";
import "@fontsource-variable/inter";
import "@fontsource-variable/plus-jakarta-sans";
import "./style.css";
const tabs = [
  ["dashboard", "Dashboard", LayoutDashboard],
  ["new", "New review", CodeXml],
  ["history", "History", History],
  ["repositories", "Repositories", FolderGit2],
  ["settings", "Settings", Settings],
] as const;
function App() {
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
  useEffect(() => {
    if (page) window.scrollTo(0, 0);
    if (!page && route) document.getElementById(route)?.scrollIntoView();
  }, [route, page]);
  if (
    !page &&
    !["", "overview", "reviews", "github", "contact"].includes(route)
  )
    return (
      <main className="desk">
        <div className="empty">
          <h1>Page not found</h1>
          <a href="#dashboard">
            Go to dashboard <ArrowRight />
          </a>
        </div>
      </main>
    );
  if (!page)
    return <Landing github={Boolean(session?.github && !session.login)} />;
  return (
    <>
      <nav aria-label="Workspace" className="pill dashboard">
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
        {session?.github && session.login ? (
          <form action="/logout" method="post">
            <input type="hidden" name="_csrf" value={session.csrf} />
            <button aria-label="Sign out">
              <LogOut />
            </button>
          </form>
        ) : (
          <small>{session && !session.github ? "Local" : ""}</small>
        )}
      </nav>
      <main className="desk">
        <div className="heading">
          <h1>{page[1]}</h1>
          <small>{session?.login}</small>
        </div>
        <div className="sheet workspace">
          {error ? (
            <div role="alert">
              <p>{error}</p>
              <button onClick={() => location.reload()}>Reconnect</button>
            </div>
          ) : !session ? (
            "Connecting…"
          ) : !session.login ? (
            <div className="empty">
              <h3>Sign in to PRoff</h3>
              {location.search.includes("login=failed") && (
                <p role="alert">
                  GitHub sign-in failed. Check app access and try again.
                </p>
              )}
              <a className="primary" href="/oauth2/authorization/github">
                Continue with GitHub <ArrowRight />
              </a>
            </div>
          ) : session.allowed === false ? (
            <p role="alert">
              Access denied. Sign out and use a GitHub account authorized for
              this workspace.
            </p>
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
