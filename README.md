# PRoff

Review a snippet or a public GitHub pull request with Gemini. The React dashboard, REST API and background worker run in one Spring Boot process. PostgreSQL stores review results and GitHub repository settings.

## Start on Windows

Run from the original repository root with Java 21, Node 22.12+ and npm. Start Docker Desktop and use the existing PostgreSQL 17 container on port 5433. Keep backend/.env private. On a fresh checkout, use backend/.env.example to create it with your database password and a free-tier Gemini key.

~~~powershell
.\Build-PRoff.cmd
.\Start-PRoff.cmd
~~~

Open [PRoff](http://127.0.0.1:8080). The launcher starts the existing proff-db container if available. Stop with Ctrl+C before rebuilding on Windows. Get started opens the editor. Use example loads synthetic Java. Review code makes one Gemini request. Select a finding's line number to highlight the source. Dashboard, History, Repositories and Settings are available in the workspace navigation.

The existing PostgreSQL setup expects database proff on localhost port 5433, user postgres and DB_PASSWORD. On a fresh machine, create a dedicated empty database and supply SPRING_DATASOURCE_URL and SPRING_DATASOURCE_USERNAME as process environment variables if needed. Spring SQL initialization runs the additive migrations in backend/src/main/resources/db/001-platform.sql and backend/src/main/resources/db/002-worker-diagnostics.sql before Hibernate validates the schema. Existing review and connection tables are preserved. Back up existing data first. GEMINI_API_KEY must belong to your free-tier project. Never commit .env, private keys, session cookies or request logs.

Local mode is for one trusted developer on loopback only. Do not expose it through a tunnel or reverse proxy. The landing page uses labeled samples. The workspace calls the API. No sample review can stand in for a failed request.

## Build from source

Use Java 21 and Node 22.12+ with npm. Run Build-PRoff.cmd, or run these commands from the repository root in a POSIX shell.

```sh
(cd frontend && npm ci && npm test)
(cd backend && sh mvnw clean verify)
(cd backend && java -jar target/PRoff.jar --server.port=8080)
```

Build the UI first. Maven embeds frontend/dist into the JAR. For hot reload run the backend on its default port 8080, then npm run dev inside frontend. Test scopes use an in-memory H2 database and synthetic credentials. HTTP mocks cover Gemini. The dashboard tests use jsdom on the production build. The CI workflow runs both suites. CI does not publish builds.

### Testing

The Maven suite uses H2 and mocked external services. Do not point the full test suite at a development database. To run only the rollback-protected PostgreSQL smoke test against the configured database, run from backend:

~~~powershell
.\mvnw.cmd "-Dspring.config.location=file:./src/main/resources/application.properties" "-Dtest=HistoryTest#persistsThroughHttpAndDeletesOnlyWithSessionCsrf" test
~~~

With the packaged app running in local mode on port 8080 and Chrome installed, run npm run test:browser in frontend. Browser tests use the real local read APIs, with isolated fixtures for sign-in, generated findings and writes. They block outgoing mutations and external requests. The browser suite checks navigation, accessibility, narrow screens, review errors, repository controls, copy actions and history. npm test runs the TypeScript check, production build and jsdom tests without needing Chrome.

## Review behavior

POST /api/reviews accepts JSON with language (1–50 characters) and code (1–10,000 characters). Both must be nonblank. A separate 25,000-character prompt limit covers line numbering and JSON expansion. Use public, non-sensitive examples. Gemini receives the submitted text. PRoff stores validated review output, language and metadata. Generated text may quote parts of the input. The original source and patch are not stored as separate fields.

GET /api/session returns the current login, mode and CSRF token. GET /api/history?page=0 lists up to 20 newest results for that identity. DELETE /api/history/{id} removes an owned manual review. Send the session cookie and X-CSRF-TOKEN from the session endpoint for writes. Non-browser JSON clients without Origin or Sec-Fetch-Site can submit local reviews directly. Browser writes require CSRF. Local history stays separate from GitHub users.

A timeout or upstream failure is shown as an error. There are no automatic application retries. Check the sanitized Gemini status, duration and usage event before resubmitting. Free-tier quota and response time are external limits. A successful review cannot guarantee that code is correct.

### HTTP API

All API calls are same-origin. Send JSON with Content-Type application/json. Start with GET /api/session, retain its session cookie and pass the returned csrf value as X-CSRF-TOKEN on writes. Never log these values. The GitHub profile requires a signed-in, allowlisted numeric account ID for protected resources.

| Method and path | Behavior |
| --- | --- |
| GET /api/session | Returns github, login, allowed, slug and csrf. No OAuth credentials. |
| POST /api/reviews | Accepts language and code. Returns summary and findings on success. |
| GET /api/history?page=0 | Newest 20 owned entries for the requested zero-based page. |
| GET /api/history/search?q=java&source=manual&page=0 | Returns rows, total and pages. Search covers language, repository, state and result text. Source accepts all, manual or github. |
| GET /api/history/stats | Returns total records, reviewed records with a saved result and pullRequests including queued jobs. |
| DELETE /api/history/{id} | Returns 204 for an owned manual review or 404 when absent or protected. |
| GET /oauth2/authorization/github | Starts GitHub authorization in GitHub mode. |
| GET /api/repositories | Lists eligible installations with id, fullName, enabled and publish. |
| PUT /api/repositories/{id} | Sets enabled and publish booleans after rechecking access. Publishing requires automation. |
| POST /api/webhooks/github | Accepts signed pull_request deliveries in GitHub mode. Returns 202 when queued, 204 when ignored and 401 for a bad signature. |
| POST /logout | Ends the session. The HTML form sends the CSRF value as _csrf. |

Example JSON request body:

~~~json
{"language":"Java","code":"int square(int n) { return n * n; }"}
~~~

Each finding has title, severity, category, lineNumber (one-based or null), explanation and suggestedFix. The editor can jump to an affected line while the original draft is open. History stores the validated output, not the draft. Clearing or leaving the editor discards source. The default language preference stays in the browser.

Validation errors use HTTP 400. Authentication and permission errors use 401 or 403. Manual review rate limits return HTTP 429 (`RATE_LIMITED` with `Retry-After`). Provider and invalid-response errors use 502, quota and connectivity errors use 503, and timeouts use 504. Error bodies from the review controller use application/problem+json. Security filters can return empty error bodies. Check history before resubmitting after an ambiguous timeout.

Manual reviews are rate-limited in memory by default (`proff.review.rate-limit.per-user-per-hour=10` and `proff.review.rate-limit.global-per-day=50`). Set either value to `0` to disable it.

## Optional GitHub mode

Use a dedicated GitHub App with user authorization. The default local profile does not activate GitHub requests. GitHub mode requires a real GitHub App, OAuth callback, private key and a publicly reachable HTTPS webhook receiver. There is no automatic fallback to local authentication. Keep the deployment private until verified in a test repository.

1. Put the app behind a trusted HTTPS reverse proxy on the same host. Strip client-supplied forwarding headers, supply the actual HTTPS host and scheme, restrict direct access, rate-limit public endpoints and cap request bodies. Keep the upstream timeout above 60 seconds.
2. In GitHub App settings use your HTTPS origin as the homepage. Append /login/oauth2/code/github for the callback and /api/webhooks/github for the webhook. Subscribe to pull requests. Grant repository metadata read and pull requests read, or pull requests read/write for inline comments. Install only on selected public repositories you personally own.
3. Fill in the GitHub entries in backend/.env.example in your private backend/.env. GITHUB_CLIENT_ID and GITHUB_CLIENT_SECRET are the app's OAuth credentials. GITHUB_APP_ID is numeric. GITHUB_APP_SLUG is the part after github.com/apps/. GITHUB_USER_IDS is an optional comma-separated allowlist of numeric GitHub user IDs; leave it unset or blank to allow any authenticated GitHub user (data remains strictly isolated by owner ID). Use a strong random GITHUB_WEBHOOK_SECRET of at least 32 characters matching GitHub. Provide the app private key as an unencrypted PKCS#8 RSA PEM either inline via GITHUB_PRIVATE_KEY (literal `\n` escapes are supported for PaaS env vars) or as a file path outside the repository via GITHUB_PRIVATE_KEY_PATH (forward slashes on Windows). For a PKCS#1 download, convert it locally in a restricted folder with openssl pkcs8 -topk8 -nocrypt -in app.pem -out app-pkcs8.pem.
4. From backend run java -jar target/PRoff.jar --spring.profiles.active=github --server.port=8080 (or build and run the root Dockerfile with SERVER_ADDRESS=0.0.0.0, PORT, DB_URL, DB_USERNAME, and DB_PASSWORD). Open the HTTPS origin, sign in, visit Repositories and install the app. Only public repositories belonging to the signed-in personal account are eligible. Organization and private repositories are intentionally excluded. Refresh after installation. Choose Dashboard only before trying Inline comments. Off disables future reviews. Sign out and back in if the user token expires.
5. Use a disposable public test repository and synthetic changes. An opened, synchronized, reopened or ready-for-review pull request queues a review for each new head commit. A signed webhook is required. Check History for the result. Automated reviews consume the same Gemini quota. A contributor can trigger calls on enabled repositories. Keep automation off when not needed.

The worker processes at most 25 changed files and 10,000 combined diff characters. Missing patches, private repos, closed or draft PRs, stale commits and unsupported diffs are skipped. History line numbers refer to the combined numbered diff. Inline comments are restricted to mapped additions, up to ten per review. POST_FAILED retains the review. A failure does not cause another automatic publication attempt. Review generated advice before acting on it.

Job states are QUEUED, RUNNING, COMPLETE, SKIPPED, FAILED, INTERRUPTED, POSTED and POST_FAILED. Duplicate events are deduplicated by repository ID, PR number and head SHA. A worker claims the job before generation. It checks current public visibility and head SHA before submitting the diff and checks again before publishing. In-flight calls cannot be recalled. Run one application instance with this setup.

Review Gemini model availability and pricing before enabling automation. The current gemini-3.1-flash-lite model has an earliest announced shutdown date of May 7, 2027. See [Google model lifecycle](https://ai.google.dev/gemini-api/docs/deprecations). Explicitly confirm free-tier eligibility before changing the model. No automated fallback is configured.

GitHub setup references: https://docs.github.com/en/apps/creating-github-apps and https://docs.github.com/en/webhooks/using-webhooks/validating-webhook-deliveries
