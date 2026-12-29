import { useState } from "react";
import { ArrowRight, LogOut, ExternalLink } from "lucide-react";
import { Session } from "./api";
import { languages } from "./Highlight";
export function Account({
  session,
  preferred,
  save,
}: {
  session: Session;
  preferred: string;
  save: (v: string) => void;
}) {
  const [notice, set] = useState("");
  return (
    <div className="account">
      <section>
        <h3>{session.login}</h3>
        {session.github ? (
          <>
            <p>Authenticated with GitHub</p>
            <a href={"https://github.com/" + encodeURIComponent(session.login)}>
              View GitHub profile <ExternalLink />
            </a>
            <form action="/logout" method="post">
              <input type="hidden" name="_csrf" value={session.csrf} />
              <button className="secondary">
                Sign out <LogOut />
              </button>
            </form>
          </>
        ) : (
          <p>
            Local developer mode runs on this computer. No GitHub account is
            signed in.
          </p>
        )}
        <a href="#repositories">
          Repository connections <ArrowRight />
        </a>
      </section>
      <section>
        <h3>Editor preferences</h3>
        <label>
          Default language{" "}
          <select
            value={preferred}
            onChange={(e) => {
              save(e.target.value);
              try {
                localStorage.setItem("proff.language", e.target.value);
                set("Saved on this device");
              } catch {
                set("Saved for this visit only");
              }
            }}
          >
            {languages.map((lang) => (
              <option key={lang}>{lang}</option>
            ))}
          </select>
        </label>
        <small role="status">{notice}</small>
        <p>
          PRoff saves the review output, which may quote your code. Only submit
          non-sensitive code you can share with Gemini.
        </p>
      </section>
    </div>
  );
}
