# Gamestore

A full-stack game store: catalog with search and filters, cart, checkout, order history and an admin panel.
The React + Vite storefront is in [`frontend/`](frontend/README.md). The API is Java 21, Spring Boot 3,
PostgreSQL and Flyway, in [`backend/`](backend/). The REST API is specified in [`CONTRACT.md`](CONTRACT.md).

**No real payments, by design.** Checkout uses a local mock or Stripe in test mode. The backend refuses to
start with a live Stripe key, and refuses live-mode responses and events.

## Run it

You need Docker with Compose.

```bash
cp .env.example .env     # then set POSTGRES_PASSWORD, APP_JWT_SECRET and, for the admin panel, APP_ADMIN_*
docker compose --profile full up --build
```

The store is at <http://localhost:5173>, seeded with invented demo games. The default mock payment provider
shows a page that simulates success, failure or cancel, so no account or card is involved.

`docker compose up --build` without the profile starts only PostgreSQL and the API, on
<http://localhost:8080/api/v1>.

## Develop

The tests need Java 21 and a running Docker daemon: integration tests start a real PostgreSQL with Testcontainers.

```bash
cd backend
./mvnw verify
```

Set `DOCKER_HOST` if you use Colima or similar. To run the API on your machine, point `DATABASE_URL`,
`DATABASE_USERNAME` and `DATABASE_PASSWORD` at a PostgreSQL and set `APP_JWT_SECRET`.

## Configuration

| Variable | Required | Purpose |
|---|---|---|
| `DATABASE_URL`, `DATABASE_USERNAME`, `DATABASE_PASSWORD` | Yes | PostgreSQL connection. Compose sets these |
| `APP_JWT_SECRET` | Yes | Token signing key, 32 bytes or more. The app will not start without it |
| `APP_PUBLIC_BASE_URL` | In deployment | Public store URL. Payment return URLs are built from it |
| `APP_ADMIN_EMAIL`, `APP_ADMIN_PASSWORD` | No | Creates the first admin at startup if that email does not exist yet. Admins cannot be created through the API |
| `APP_DEMO_SEED` | No | `true` seeds the demo catalog. Re-runs leave existing products alone |
| `APP_PAYMENT_PROVIDER` | No | `mock` (default) or `stripe` |
| `STRIPE_SECRET_KEY`, `STRIPE_WEBHOOK_SECRET` | With `stripe` | Must be test-mode values |

Compose reads `POSTGRES_PASSWORD` for the database too.

## Stripe test mode

1. Copy a test-mode secret key (`sk_test_...`) from the Stripe dashboard.
2. Forward events to your machine with the [Stripe CLI](https://docs.stripe.com/stripe-cli):
   `stripe listen --forward-to localhost:8080/api/v1/webhooks/stripe`. It prints the webhook secret.
3. In `.env`, set `APP_PAYMENT_PROVIDER=stripe`, `STRIPE_SECRET_KEY` and `STRIPE_WEBHOOK_SECRET`, then restart.
4. Pay with one of Stripe's [test cards](https://docs.stripe.com/testing).

A deployed store needs a webhook endpoint for `checkout.session.completed` and `checkout.session.expired`,
pointing at `/api/v1/webhooks/stripe`.

## How checkout stays correct

| Risk | Defense |
|---|---|
| A tampered price | The client never sends a price. It sends the total it showed the customer, and the server answers 409 `PRICE_CHANGED` if that differs from its own total |
| Overselling | Product rows are locked in id order, so stock is checked and taken atomically without deadlocks. A database `CHECK (stock >= 0)` backs this up |
| A double click or retry | `Idempotency-Key` replays the same order. Each customer's checkouts run one at a time, so a duplicate waits for the first and then finds its order |
| A slow or failing provider | The order commits first and the payment session opens outside the transaction. Replaying the key retries it. Only the session attached to the order is ever handed out, so an extra one cannot be paid, and an order cancelled in the meantime gets none |
| An abandoned checkout | Orders expire after 35 minutes and release their stock. Safe on several instances |
| A forged or replayed webhook | Signature and timestamp are verified first, and each event id applies once, in the same transaction as the status change |
| A payment arriving after expiry | Honoured if the stock is still there. Otherwise the order goes to `NEEDS_REVIEW` for an admin, and nothing is oversold |
| A stale admin edit | Every stock change bumps the product version, so an edit made from old data gets 409 instead of overwriting stock |

## Deploy

The repository builds two images and deploys nowhere by itself: `backend/Dockerfile` and `frontend/Dockerfile`.
The frontend's nginx proxies `/api/` to `API_UPSTREAM`, so the browser sees one origin and the API needs no CORS.

Before exposing it:

- Use `APP_PAYMENT_PROVIDER=stripe`. **Mock mode lets anyone mark their order as paid.** The Compose ports bind
  to localhost for that reason.
- Terminate HTTPS in front of the frontend, and set `APP_PUBLIC_BASE_URL` to the public URL.
- Generate fresh secrets, and set `APP_DEMO_SEED=false`: Compose turns the demo catalog on by default.
- Add rate limits for `/api/v1/auth/` and a request size limit at the proxy. The API has neither.
- Point the readiness probe at `/actuator/health/readiness`. No other actuator endpoint is exposed.
- Back up PostgreSQL. Migrations run automatically at startup.

## Known limits

- Spring Boot 3.5 is the last 3.x line and its open-source support ended on 2026-06-30. Moving to 4.x is the
  next step before any real use.
- Access tokens last one hour with no refresh or revocation. Customers sign in again, and a role change takes
  effect at the next login.
- Refunds are recorded by hand: `REFUNDED` does not call Stripe or restock.
- Search scans the table, which suits a store-sized catalog.

## License

[MIT](LICENSE)
