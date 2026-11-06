# Carthouse storefront

Original React 19 / Vite 8 / TypeScript storefront for the private GameStore project. MIT, copyright Victor Pimenta.
No reference implementation, source code, assets or history was imported. All games and geometric covers in the local demo were created for this project.

## Run

Use Node 24.14+ and npm. From this directory:

```sh
npm ci
VITE_STORE_MODE=demo npm run dev -- --host 127.0.0.1
```

Open the local Vite URL. The explicit `demo` mode runs entirely in browser memory and never contacts Stripe or a backend.
Use `customer@carthouse.test` or `admin@carthouse.test`, with the demo-only password `carthouse-demo`.
Use invented information. Reloading resets the mock database and signs out the demo account. Guest items remain in local storage.

For the backend, run `npm run dev` with no demo flag. `/api` proxies to `http://localhost:8080`.
Set `API_PROXY_TARGET` on the command line if your local backend uses another address. There are no frontend API secrets.
Never put credentials in a `VITE_` variable: Vite embeds those values in the public bundle.

## Features

- Catalog: URL-backed search, genre/platform/price/stock filters, sorting, pagination, individual game pages.
- Guest cart: prices refreshed from catalog, absolute quantity updates, recoverable merge at login.
- Sign-in and registration; tab-scoped bearer session; order history and bounded pending-payment polling.
- Checkout: subtotal snapshot sent as `expectedTotalCents`; stable idempotency key across ambiguous retries; unsafe redirect rejection.
- Backend Stripe **test** and backend **mock** modes supported. Server mock checkout uses full-page navigation through `/api/`.
- Cancel return calls the server's idempotent cancel endpoint and reloads the restored cart. Order pages can resume pending checkout.
- Admin: product creation, versioned edits, soft deactivation, stock management, filtered orders and permitted status changes.
- Accessible labels, keyboard focus, skip link, pending/error/empty states, responsive layout and reduced-motion support.

The backend enforces authorization, final price, inventory, idempotency and webhook replay defense. Client role checks are navigation aids.
An admin cannot mark a pending order as paid. Refund status records a manual refund; it does not call a payment service.
The browser demo is a test double, not an authentication or payment service. It does not implement expiry scheduling or provider signatures.

## Verify

```sh
npm run lint
npm run typecheck
npm test
npm run build
npm audit --omit=dev
# From repository root, before every push:
gitleaks git --redact --no-banner .
gitleaks dir --redact --no-banner .
```

Tests cover HTTP requests, prices/query parsing, guest merge recovery, checkout retries/redirects, mock rules,
customer/admin flows, cancel restoration and axe structural checks. jsdom cannot measure real color contrast;
its canvas capability warning is expected. Browser contrast checks are recorded in the verification report.
The local pre-push scanner is `scripts/pre-push`; configure it per worktree without replacing existing security hooks.
CI runs checks, both secret scans (including build output) and a container build.

As of 2026-11-06, npm audit reports zero production dependency vulnerabilities and 10 moderate development-tool findings
caused by minimatch GHSA-g3hv-75wg-m249 through ESLint/typescript-eslint. The offered audit fix downgrades major tooling;
no forced downgrade or incompatible transitive override was applied. Recheck when those tools adopt minimatch 11.0.1+.

## Container and deployment preparation

```sh
# From repository root; API mode is the image default.
docker build -t carthouse-frontend frontend
docker run --rm -p 127.0.0.1:5173:8080 \
  -e API_UPSTREAM=http://host.docker.internal:8080 carthouse-frontend
```

The unprivileged nginx process listens on 8080. `/api/` proxies to `API_UPSTREAM` (default `http://backend:8080`).
`/healthz` returns 200; application paths fall back to index.html; hashed assets are cacheable and HTML is not.
Same-origin hosting avoids browser CORS configuration. Terminate HTTPS at the deployment ingress, and configure backend
return URLs to the storefront's public origin. Set the backend payment provider to test or mock only. Never use live Stripe keys.
After both workstreams are integrated, the backend-owned root Compose supports `docker compose --profile full up --build`.
This branch does not modify Compose or deploy any service. Deployments and public release require Victor's later approval.

## Review material

- [Desktop screenshot](../docs/storefront/desktop.png)
- [Mobile screenshot](../docs/storefront/mobile.png)
- [Plan](../docs/storefront/PLAN.md)
- [Verification and remaining checks](../docs/storefront/VERIFICATION.md)

The frontend implements the backend workstream's REST contract. Live Java/PostgreSQL/Stripe integration must be checked
once both branches are integrated. No backend files or shared-main files were changed here.
