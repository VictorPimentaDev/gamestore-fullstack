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
