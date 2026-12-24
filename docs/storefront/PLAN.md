# Storefront plan

Scope: `frontend/**`, `.github/workflows/frontend.yml`, `docs/storefront/**`. Clean-room build, nothing reused.

## Stack (versions checked on 2026-11-06)

| Need | Choice | Why |
| --- | --- | --- |
| UI | React 19.3, TypeScript 6.0 | typescript-eslint supports TS below 6.1, so not TS 7 yet |
| Build | Vite 8 | |
| Routing and data | React Router 8, data mode | Loaders, actions, fetchers, pending and error states replace a data-fetching library |
| Styling | Plain CSS with custom properties | No framework needed |
| Tests | Vitest 5, Testing Library, jsdom 29, axe-core | jsdom 30+ needs Node 24.15 |
| Lint | ESLint 10, typescript-eslint, react-hooks | jsx-a11y has no ESLint 10 support, axe-core covers a11y at runtime |

## Slices, each one test-first and its own commit

1. Tooling, money and catalog-query helpers.
2. `StoreApi` types and HTTP adapter, with consumer tests pinned to the REST contract.
3. Mock adapter enforcing the same server rules: price and stock checks, idempotent checkout, roles.
4. App shell, catalog with search, filters, sort and pagination, product page.
5. Cart, including the guest cart and its merge at login.
6. Auth, checkout in test mode, order history.
7. Admin panel with role gate: products, stock, order status.
8. Axe-core checks on every route, responsive polish, README, screenshots, Dockerfile, CI, secret scans.

## Non-negotiables

- No card fields and no Stripe key in the frontend. Test mode is always visible.
- The redirect target from checkout is allowlisted: same origin or `https://checkout.stripe.com`.
- One idempotency key per checkout attempt, so double submits and retries replay the same order.
- The server is the authority on price, stock and roles. The UI only reflects what it answers.
- Empty, loading and error states on every data view. Keyboard and screen reader flows work. Motion respects `prefers-reduced-motion`.

## Recovery — 2026-11-06

Recovered HEAD `dda4772`; slices 1–2 committed, mock files preserved untracked. Baseline: 64 tests pass, typecheck passes.
Scope reaches adapters/types/fixtures, router actions/loaders, pages/CSS/assets, consumer tests, frontend container/docs and frontend CI only.
Execution: sequential recovery → one frontend track in this assigned worktree → verification/integration.
1. Finish mock validation and commit existing mock with its tests.
2. Test guest-cart merge, safe checkout redirect/retries, then implement shared session/cart services.
3. Test navigation and purchase/admin flows, implement data-router pages with accessible pending/error/empty states.
4. Add original SVG covers, responsive styles, Docker/nginx, documentation and CI secret scans.
5. Run lint/typecheck/tests/build, browser review, both gitleaks scans; commit, private branch push and private PR.
Risk boundaries: API authorization is server-owned; no card fields, real keys/payments, deployment, visibility changes or sibling edits.
Current contract has only frontend proposal; backend integration remains unverified until backend confirms it.
Docs rechecked: https://react.dev/reference/react, https://vite.dev/guide/, https://vitest.dev/guide/,
https://reactrouter.com/start/data/routing and https://reactrouter.com/start/data/actions (React Router 8.5.1).

## Completed evidence

Slices 1–8 implemented and locally verified: 88 passing tests, lint/typecheck/build, browser demo flow,
real-browser axe checks, original SVGs/screenshots, Docker build and non-root nginx smoke checks.
Backend final deltas adopted in the adapter and consumer tests; no backend source imported.
See VERIFICATION.md for checks, failed attempts, dependency advisory and integration prerequisites.
Private push and connector PR outcome are recorded in the external RESULT handoff.
