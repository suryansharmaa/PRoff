import { ArrowLeft, ArrowRight, LogOut } from "lucide-react";
import type { Session } from "./api";
import { HeroScene } from "./HeroScene";
import { Brand, ThemeToggle, type Theme } from "./Landing";

function GitHubMark() {
  return (
    <svg
      viewBox="0 0 16 16"
      width="16"
      height="16"
      fill="currentColor"
      aria-hidden="true"
      focusable="false"
    >
      <path d="M8 0C3.58 0 0 3.58 0 8c0 3.54 2.29 6.53 5.47 7.59.4.07.55-.17.55-.38 0-.19-.01-.82-.01-1.49-2.01.37-2.53-.49-2.69-.94-.09-.23-.48-.94-.82-1.13-.28-.15-.68-.52-.01-.53.63-.01 1.08.58 1.23.82.72 1.21 1.87.87 2.33.66.07-.52.28-.87.51-1.07-1.78-.2-3.64-.89-3.64-3.95 0-.87.31-1.59.82-2.15-.08-.2-.36-1.02.08-2.12 0 0 .67-.21 2.2.82.64-.18 1.32-.27 2-.27s1.36.09 2 .27c1.53-1.04 2.2-.82 2.2-.82.44 1.1.16 1.92.08 2.12.51.56.82 1.27.82 2.15 0 3.07-1.87 3.75-3.65 3.95.29.25.54.73.54 1.48 0 1.07-.01 1.93-.01 2.2 0 .21.15.46.55.38A8.01 8.01 0 0 0 16 8c0-4.42-3.58-8-8-8Z" />
    </svg>
  );
}

export function SignIn({
  session,
  theme,
  onToggleTheme,
}: {
  session: Session;
  theme: Theme;
  onToggleTheme: () => void;
}) {
  const denied = Boolean(session.login) && session.allowed === false;
  const loginFailed = !denied && location.search.includes("login=failed");

  return (
    <>
      <header className="topbar signin-topbar">
        <div className="topbar-inner">
          <Brand href="/" />
          <div className="topbar-actions">
            <ThemeToggle theme={theme} onToggle={onToggleTheme} />
          </div>
        </div>
      </header>

      <main className="signin-screen">
        <div className="signin-backdrop" aria-hidden="true">
          <HeroScene theme={theme} />
        </div>

        <span className="nf-corner nf-tl" aria-hidden="true">
          AUTH // OAUTH2
        </span>
        <span className="nf-corner nf-tr" aria-hidden="true">
          PRIVATE WORKSPACE
        </span>

        <div className="signin-wrap">
          <div className="signin-card">
            <p className="signin-eyebrow">
              {denied ? "ACCESS DENIED" : "GITHUB OAUTH"}
            </p>

            <h1 className="signin-title">
              {denied ? (
                <>
                  Access <em className="serif-accent">denied.</em>
                </>
              ) : (
                <>
                  Sign in to <em className="serif-accent">PRoff.</em>
                </>
              )}
            </h1>

            <p className="signin-subtitle">
              {denied
                ? "Switch to an authorized GitHub account to continue."
                : "Connect your GitHub account to review snippets and manage pull request automation."}
            </p>

            {denied ? (
              <>
                <p role="alert" className="signin-notice">
                  {session.login
                    ? `${session.login} is not authorized for this workspace.`
                    : "This GitHub account is not authorized for this workspace."}
                </p>
                <form className="signin-form" action="/logout" method="post">
                  <input type="hidden" name="_csrf" value={session.csrf} />
                  <button className="primary signin-cta" type="submit">
                    <span>Sign out</span>
                    <LogOut />
                  </button>
                </form>
              </>
            ) : (
              <>
                {loginFailed && (
                  <div role="alert" className="signin-notice">
                    GitHub sign-in failed. Check app access and try again.
                  </div>
                )}

                <a
                  className="primary signin-cta"
                  href="/oauth2/authorization/github"
                >
                  <GitHubMark />
                  <span>Continue with GitHub</span>
                  <ArrowRight />
                </a>

                <p className="signin-note">
                  Your review history is scoped privately to your GitHub
                  account. Submitted code is analyzed live and never stored.
                </p>
              </>
            )}
          </div>

          <a className="signin-back" href="/">
            <ArrowLeft />
            <span>Back to overview</span>
          </a>
        </div>
      </main>
    </>
  );
}
