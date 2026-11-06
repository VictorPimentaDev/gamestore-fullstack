# REST contract

Owned by the backend. Base path `/api/v1`, JSON, money in integer cents, currency `USD`,
timestamps ISO-8601 UTC. Auth is `Authorization: Bearer <jwt>` (1 hour, no refresh token).
Public routes ignore the header, so a token that expired mid-session does not break browsing or signing in.

## Errors

RFC 9457 `application/problem+json`:

```json
{ "status": 409, "title": "Conflict", "detail": "...", "code": "OUT_OF_STOCK", "errors": [{ "field": "email", "message": "..." }] }
```

| Status | `code` | Extra fields |
|---|---|---|
| 400 | `VALIDATION_FAILED` | `errors[]` |
| 400 | `CART_EMPTY`, `IDEMPOTENCY_KEY_REQUIRED` | |
| 401 | `UNAUTHENTICATED` (session ended), `INVALID_CREDENTIALS` (login form) | |
| 403 | `FORBIDDEN` | |
| 404 | `NOT_FOUND` (also someone else's order) | |
| 409 | `EMAIL_TAKEN`, `SLUG_TAKEN`, `ILLEGAL_TRANSITION`, `CART_TOO_LARGE` | |
| 409 | `STALE_VERSION` (product changed since you loaded it; reload) | |
| 409 | `OUT_OF_STOCK` | `items: [{ productId, title, requested, available }]` |
| 409 | `PRICE_CHANGED` | `expectedTotalCents`, `currentTotalCents` |
| 422 | `IDEMPOTENCY_KEY_REUSED` (same key, different body) | |
| 502 | `PAYMENT_PROVIDER_ERROR` (retry with the same key; if it keeps failing, `POST /orders/{orderId}/cancel` returns the items to the cart) | `orderId` |

## Shared shapes

```ts
Page<T>     = { content: T[], page: number /* 0-based */, size: number, totalElements: number, totalPages: number }
User        = { id, name, email, roles: ("CUSTOMER"|"ADMIN")[] }
Product     = { id, slug, title, summary, description, genre, platform, priceCents, currency, stock,
                coverUrl: string|null, active, releasedOn /* yyyy-MM-dd */, version: number }
Cart        = { items: CartItem[], subtotalCents, currency }
CartItem    = { productId, slug, title, coverUrl, quantity, unitPriceCents, lineTotalCents, availableStock }
OrderStatus = "PENDING_PAYMENT"|"PAID"|"PAYMENT_FAILED"|"CANCELLED"|"FULFILLED"|"REFUNDED"|"NEEDS_REVIEW"
OrderSummary= { id, status, totalCents, currency, createdAt, itemCount, email }
Order       = OrderSummary & { items: OrderItem[], customerName, email, address: Address,
                               checkoutUrl: string|null, expiresAt }
OrderItem   = { productId, title, quantity, unitPriceCents, lineTotalCents }
Address     = { line1, city, region, postalCode, country /* ISO alpha-2 */ }
```

`availableStock` is `0` for a product that was deactivated after it entered the cart.
`NEEDS_REVIEW` means money arrived but the order could not be honoured automatically (late payment with
no stock left, or an amount mismatch). An admin resolves it.

## Auth

| Request | Response |
|---|---|
| `POST /auth/register` `{ name, email, password }` (password 10+ chars, at most 72 bytes) | 201 `{ accessToken, user }`, 409 `EMAIL_TAKEN` |
| `POST /auth/login` `{ email, password }` | 200 `{ accessToken, user }`, 401 `INVALID_CREDENTIALS` |
| `GET /auth/me` | 200 `User` |

## Catalog (public)

| Request | Response |
|---|---|
| `GET /products?q=&genre=&platform=&minPriceCents=&maxPriceCents=&inStock=true&sort=&page=&size=` | 200 `Page<Product>` |
| `GET /products/{slug}` | 200 `Product`, 404 when unknown or inactive |
| `GET /products/facets` | 200 `{ genres: string[], platforms: string[] }` |

`sort` is `newest` (default, by `releasedOn`), `title`, `price_asc` or `price_desc`. `size` is 1 to 100, default 12.

## Cart (authenticated)

| Request | Response |
|---|---|
| `GET /cart` | 200 `Cart` |
| `PUT /cart/items/{productId}` `{ quantity }` (1 to 20, sets the absolute quantity) | 200 `Cart`, 409 `OUT_OF_STOCK`, 404 inactive product, 409 `CART_TOO_LARGE` over 50 lines |
| `DELETE /cart/items/{productId}` | 200 `Cart` (no error if the line is absent) |

## Checkout (authenticated)

`POST /checkout` with header `Idempotency-Key` (8 to 128 chars of `A-Za-z0-9_-`):

```json
{
  "customerName": "Ada Example",
  "email": "ada@example.com",
  "address": { "line1": "1 Example St", "city": "Springfield", "region": "IL", "postalCode": "62701", "country": "US" },
  "expectedTotalCents": 4998
}
```

`expectedTotalCents` is required and is the `subtotalCents` the customer was shown. The server computes the
total from current prices and answers 409 `PRICE_CHANGED` if they differ. It never takes a price from the client.

```json
{ "orderId": "uuid", "status": "PENDING_PAYMENT", "totalCents": 4998, "currency": "USD",
  "checkoutUrl": "https://checkout.stripe.com/c/pay/...", "mode": "test" }
```

- 201 on first success. 200 with header `Idempotency-Replayed: true` when the same key and body replay the same
  order. `checkoutUrl` is `null` once the order has left `PENDING_PAYMENT`.
- A failed attempt (`CART_EMPTY`, `OUT_OF_STOCK`, `PRICE_CHANGED`) has no side effects and does not consume the key.
- Success reserves the stock and **empties the cart**.
- 409 `CART_TOO_LARGE` if the cart holds over 50 lines, which restoring a cancelled order can cause. Remove some lines.
- `mode` is `"test"` (Stripe test mode) or `"mock"` (no provider configured). Show it in the UI.
- Mock mode needs no frontend logic: `checkoutUrl` is the same-origin page `/api/v1/mock-checkout/{sessionId}`,
  which offers success, failure and cancel, and redirects to the URLs below just as Stripe does.

### Return URLs

| Outcome | Browser lands on | Frontend does |
|---|---|---|
| Success | `/orders/{orderId}?checkout=success` | Poll `GET /orders/{id}`: the status is still `PENDING_PAYMENT` until the webhook lands |
| Cancelled | `/cart?checkout=cancelled&orderId={orderId}` | Call `POST /orders/{orderId}/cancel`, then refetch the cart: the items come back |
| Mock failure only | `/orders/{orderId}?checkout=failed` | Show the status (`PAYMENT_FAILED`) |

A `PENDING_PAYMENT` order expires after 35 minutes: it becomes `CANCELLED` and its stock is released.
If an order is cancelled while its session is still opening, checkout answers with status `CANCELLED` and a `null` `checkoutUrl`.

## Orders (authenticated, own orders only)

| Request | Response |
|---|---|
| `GET /orders?page=&size=` | 200 `Page<OrderSummary>`, newest first |
| `GET /orders/{id}` | 200 `Order`, 404 if it is not yours. `checkoutUrl` lets the customer resume payment while pending |
| `POST /orders/{id}/cancel` | 200 `Order`: stock released, items back in the cart. Repeating it is harmless. An order that already expired also answers 200, but its items do not come back. 409 `ILLEGAL_TRANSITION` for any other status |

## Admin (role `ADMIN`, otherwise 403)

| Request | Response |
|---|---|
| `GET /admin/products?q=&page=&size=` | 200 `Page<Product>`, inactive included |
| `GET /admin/products/{id}` | 200 `Product`, inactive included |
| `POST /admin/products` body: `Product` without `id`, `version`, `currency` | 201 `Product`, 400 `errors[]`, 409 `SLUG_TAKEN` |
| `PUT /admin/products/{id}` same body plus required `version` | 200 `Product`, 409 `STALE_VERSION` |
| `DELETE /admin/products/{id}` | 204, soft delete (`active=false`) |
| `GET /admin/orders?status=&page=&size=` | 200 `Page<OrderSummary>` |
| `GET /admin/orders/{id}` | 200 `Order` |
| `PATCH /admin/orders/{id}/status` `{ status }` | 200 `Order`, 409 `ILLEGAL_TRANSITION`, 409 `OUT_OF_STOCK` |

Validation: `slug` is `^[a-z0-9]+(-[a-z0-9]+)*$` and cannot be `facets`. `priceCents` is 50 to 99999.
`stock` is 0 or more. `coverUrl` is `null`, an `https://` URL or a root-relative path.

Every checkout changes a product's stock and `version`, so a stale edit gets 409 instead of overwriting stock.

Allowed status changes. An admin can never mark a pending order as paid.

| From | To |
|---|---|
| `PENDING_PAYMENT` | `CANCELLED` (releases stock) |
| `PAID` | `FULFILLED`, `REFUNDED` |
| `FULFILLED` | `REFUNDED` |
| `NEEDS_REVIEW` | `PAID` (re-reserves stock, else 409 `OUT_OF_STOCK`), `REFUNDED` |

`REFUNDED` only records a refund made by hand in the Stripe dashboard. It does not call Stripe or restock.

## Provider-facing routes

| Request | Notes |
|---|---|
| `POST /webhooks/stripe` | Stripe mode only, otherwise 404. Authenticated by the `Stripe-Signature` header. 400 `INVALID_SIGNATURE`, `INVALID_PAYLOAD` or `LIVE_MODE_REFUSED` |
| `GET` / `POST /mock-checkout/{sessionId}` | HTML page and its form post. Mock mode only, otherwise 404 |

## Demo data

With `APP_DEMO_SEED=true` the backend seeds invented products whose `coverUrl` is `/covers/<slug>.svg`:
`ember-circuit`, `tidewarden`, `lanternfall`, `orchard-of-gears`, `quiet-meridian`, `salt-and-static`,
`moth-cartographer`, `paper-comet`, `granite-choir`, `velvet-reactor`, `thistle-protocol`, `harbor-nine`.
