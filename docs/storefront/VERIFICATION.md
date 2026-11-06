# Frontend verification — 2026-11-06

**READY for private frontend review. NOT READY for release or a claim of verified backend integration.**

Scope: frontend, frontend CI, storefront docs. Recovered existing commits and untracked demo work, then continued in the assigned branch.
No scaffold reset or sibling code import. Repository privacy confirmed via authenticated metadata (`isPrivate: true`).

## Evidence

Executed locally on Node 24.14.1 / npm 11.11.0:

```text
npm run lint       exit 0, no warnings
npm run typecheck  exit 0, no errors
npm test
  Test Files  6 passed (6)
       Tests  88 passed (88)
npm run build
  vite v8.3.6
  107 modules transformed
  built successfully
npm audit --omit=dev
  found 0 vulnerabilities
git diff --check   exit 0
```

The tests include HTTP request contracts, malformed catalog queries, money parsing, role gates, stale versions,
price/stock checks, order isolation, payment replay, guest cart recovery after ambiguous writes, stable checkout keys,
session restoration, cancel-return cart restoration, customer purchase flow, admin inventory editing and structural axe checks.
The test runner emits a jsdom canvas-not-implemented warning; it does not provide real layout or contrast measurement.

Real Chromium browser, isolated local session, explicit demo mode:

- Catalog checked at 1440 × 1000 and 390 × 844; document width 390 at viewport 390, no horizontal overflow.
- Guest game → cart → demo sign-in → test order → local simulated success → order displays Paid, all through UI.
- axe with browser color contrast enabled: zero violations on desktop/mobile catalog, populated cart and paid order.
- Fixed a label/content mismatch found only by the real browser audit, and focus scrolling that initially hid the header.
- Screenshots: [desktop](desktop.png), [mobile](mobile.png), [catalog](catalog.png).

Container:

```text
docker build --memory=1g -t carthouse-frontend-c621a527 frontend
  Successfully built and tagged
GET /healthz          200, body: ok
HEAD /orders/example  200, HTML fallback, Cache-Control: no-cache
container user        101 (unprivileged)
```

A single container was bounded to 128 MB / 0.5 CPU, bound to loopback, and stopped after verification.
The API upstream in this smoke test was deliberately unreachable; proxy-to-backend integration was not claimed.

Secret checks (gitleaks 8.30.1), repeated before the private branch push:

```text
gitleaks git --redact --no-banner .  no leaks found
gitleaks dir --redact --no-banner .  no leaks found
```

The per-worktree pre-push hook runs both commands, fails closed and preserves shared hooks. CI runs both scans after building.
All commits verified with Victor Pimenta as author and committer, email viktorpimenta2705@gmail.com.

## Pontos para conferir

- Integrate the backend branch non-destructively, then exercise HTTP mode against Java 21/PostgreSQL and the server mock checkout.
- Confirm `GET /admin/products/{id}` (editor requirement) and actual backend admin transition errors. The shared contract records this question.
- Exercise provider timeout/replay, webhook signatures, expiry, late payment and concurrent inventory on the actual backend. Browser mocks cannot prove these properties.
- No real Stripe credentials, card submissions, real payments or deployment were used. Root Compose/README/LICENSE and backend files are outside this workstream.
- Full npm audit reports 10 moderate development-only findings in ESLint's minimatch chain (GHSA-g3hv-75wg-m249). No compatible patch was offered; no forced downgrade applied.
- CI definition is prepared; remote execution/results are separate from local results and must be checked on the pushed branch.
- Runtime bearer session and pending checkout metadata are tab-scoped session storage; guest cart contains only identifiers and quantities. Backend role checks remain mandatory.

## What did not work, and the correction

- First recovery test command ran at repository root: ENOENT for package.json. Re-ran with `npm --prefix frontend`.
- New regression tests exposed zero/negative/fractional quantities and double restocking in the preserved mock; fixed and made tests pass.
- The original frontend proposal differed from the later backend contract; adapted types, requests, fixtures and UI in a separate commit.
- A browser action overlapped a development HMR refresh and timed out; repeated the demo flow after the page settled.
- GitHub connector metadata lookup returned 404. PR creation outcome is recorded in the external RESULT handoff; no alternate PR write channel is permitted after refusal.

## Next exact step

Review the private branch and frontend CI, resolve the backend endpoint question, integrate both workstreams, then run the HTTP checkout/cancellation/admin flow against the combined local stack. Public release remains deferred to Victor.
