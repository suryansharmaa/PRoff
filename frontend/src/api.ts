export type Session = {
  allowed?: boolean;
  github: boolean;
  login: string;
  csrf: string;
  slug: string;
};
export type Finding = {
  title: string;
  severity: string;
  category: string;
  lineNumber: number | null;
  explanation: string;
  suggestedFix: string;
};
export type Review = { summary: string; findings: Finding[] };
export type Entry = {
  id: string;
  createdAt: string;
  language: string;
  repository?: string;
  pullNumber?: number;
  state: string;
  errorCode?: string | null;
  result?: Review;
};
export type Repo = {
  id: number;
  fullName: string;
  enabled: boolean;
  publish: boolean;
};
export async function api<T>(
  url: string,
  method = "GET",
  body?: unknown,
  csrf = "",
): Promise<T> {
  const response = await fetch(url, {
    signal: AbortSignal.timeout?.(80000),
    redirect: "error",
    method,
    headers: {
      Accept: "application/json, application/problem+json",
      "Content-Type": "application/json",
      "X-CSRF-TOKEN": csrf,
    },
    body: body ? JSON.stringify(body) : undefined,
  }).catch((e) => {
    throw new Error(
      e.name === "TimeoutError"
        ? "Request timed out. Check History before submitting again."
        : "Unable to connect. Check your network and the PRoff server.",
    );
  });
  if (response.status === 401)
    throw new Error("Session expired. Reload to sign in again.");
  if (response.status === 204) return undefined as T;
  const json = await response.json().catch(() => null);
  if (!response.ok || !json)
    throw new Error(
      json?.detail ??
        (response.status === 403
          ? "Access denied. Check account access or refresh your session."
          : "Cannot reach PRoff. Check the backend and reload."),
    );
  return json;
}
