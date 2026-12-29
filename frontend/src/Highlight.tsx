import { memo, type ReactNode } from "react";
import Prism from "prismjs";
import "prismjs/components/prism-java";
import "prismjs/components/prism-python";
import "prismjs/components/prism-typescript";
import "prismjs/components/prism-c";
import "prismjs/components/prism-cpp";
import "prismjs/components/prism-go";
import "prismjs/components/prism-rust";
import "prismjs/components/prism-sql";
import "prismjs/components/prism-ruby";
import "prismjs/components/prism-kotlin";
import "prismjs/components/prism-csharp";

export const languages = [
  "Java",
  "Python",
  "JavaScript",
  "TypeScript",
  "C++",
  "C",
  "Go",
  "Rust",
  "SQL",
  "Ruby",
  "Kotlin",
  "C#",
];

function render(
  token: string | Prism.Token | (string | Prism.Token)[],
  i = 0,
): ReactNode {
  if (typeof token === "string") return token;
  if (Array.isArray(token)) return token.map(render);
  const alias = token.alias
    ? " " + (Array.isArray(token.alias) ? token.alias.join(" ") : token.alias)
    : "";
  return (
    <span key={i} className={"token " + token.type + alias}>
      {render(token.content)}
    </span>
  );
}

// Render tokens as escaped React text. Never insert highlighted HTML.
export const Highlight = memo(function Highlight({
  code,
  language,
}: {
  code: string;
  language: string;
}) {
  const name = languages.find(
    (l) => l.toLowerCase() === language.toLowerCase(),
  );
  const id =
    name === "C++" ? "cpp" : name === "C#" ? "csharp" : name?.toLowerCase();
  const grammar = id && Prism.languages[id];
  if (!grammar || code.length > 10000) return code;
  try {
    return render(Prism.tokenize(code, grammar));
  } catch {
    return code;
  }
});
