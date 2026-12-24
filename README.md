# Gamestore (Carthouse) — Full-Stack Storefront

![React + TypeScript](https://img.shields.io/badge/Frontend-React%20%2B%20TypeScript%20%2B%20Vite-61DAFB?logo=react&logoColor=black)
![Java 21 + Spring Boot](https://img.shields.io/badge/Backend-Java%2021%20%2B%20Spring%20Boot%203-6DB33F?logo=springboot&logoColor=white)
![PostgreSQL + Flyway](https://img.shields.io/badge/Database-PostgreSQL%20%2B%20Flyway-4169E1?logo=postgresql&logoColor=white)
![Frontend Tests](https://img.shields.io/badge/Vitest-88%2F88%20passing-brightgreen)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue)](LICENSE)

A clean-room, full-stack digital game storefront (**Carthouse**) featuring catalog search & facets, guest-to-user cart merging, idempotent checkout, order history, role-based admin management, and **safe test-mode payments** (local mock checkout or Stripe test mode with signed webhooks).

> **Safety by design:** the backend refuses to start with any live Stripe key (`sk_live_*`, `rk_live_*`) and rejects live-mode webhook events.

---

## Architecture & Checkout Flow

```mermaid
flowchart LR
    UI[React + TypeScript Storefront<br/>Vite · Accessible UI<br/>frontend/] -->|REST /api/v1 + JWT| API[Spring Boot 3 API<br/>Catalog · Cart · Checkout<br/>Orders · Admin<br/>backend/]
    API --> DB[(PostgreSQL + Flyway<br/>Inventory & Idempotency Keys)]
    API -->|APP_PAYMENT_PROVIDER=mock| MOCK[Local Mock Checkout<br/>/api/v1/mock-checkout]
    API -->|APP_PAYMENT_PROVIDER=stripe| STRIPE[Stripe Test Mode<br/>sk_test_* Only]
    STRIPE -->|Signed Webhook| WH[/api/v1/webhooks/stripe]
    WH --> API
```

---

## REST API Surface (`CONTRACT.md`)

| Domain | Endpoints |
| :--- | :--- |
| **Auth** | `POST /api/v1/auth/register`, `POST /api/v1/auth/login`, `GET /api/v1/auth/me` |
| **Catalog** | `GET /api/v1/products`, `GET /api/v1/products/facets`, `GET /api/v1/products/{slug}` |
| **Cart** | `GET /api/v1/cart`, `PUT /api/v1/cart/items/{productId}`, `DELETE /api/v1/cart/items/{productId}` |
| **Checkout & Orders** | `POST /api/v1/checkout`, `GET /api/v1/orders`, `GET /api/v1/orders/{id}`, `POST /api/v1/orders/{id}/cancel` |
| **Payments** | `GET/POST /api/v1/mock-checkout/{sessionId}`, `POST /api/v1/webhooks/stripe` |
| **Admin (RBAC)** | `GET/POST/PUT/DELETE /api/v1/admin/products/*`, `GET /api/v1/admin/orders/*`, `PATCH /api/v1/admin/orders/{id}/status` |

---

## Verified Test Output

Running the frontend test suite and TypeScript production build (`cd frontend && npx vitest run && npm run build`):

```text
 Test Files  6 passed (6)
      Tests  88 passed (88)
   Duration  1.67s

> carthouse-storefront@0.1.0 build
> tsc --noEmit && vite build
✓ 107 modules transformed.
✓ built in 194ms
```

Backend integration tests run against real PostgreSQL with Testcontainers via `cd backend && ./mvnw verify`.

---

## What Was Learned

- **Contract-first full-stack development** driven by a shared `CONTRACT.md` specification between the React/TypeScript client and Spring Boot API.
- **Idempotent checkout & race-condition prevention** protecting inventory reservations, concurrent cancel/checkout flows, and stable payment expiry across retries.
- **Payment gateway hardening**: enforcing test-mode-only keys at startup, verifying Stripe webhook signatures, and offering a zero-credential local mock checkout provider.
- **Security & RBAC**: JWT authentication, customer vs. admin role boundaries, and ignoring stale bearer tokens on public routes so expired sessions can still browse and sign in.
- **Frontend testing discipline** with 88 Vitest unit/component/store tests covering guest carts, checkout attempts, and admin flows.

---

## Project Structure

```text
gamestore-fullstack/
├── CONTRACT.md             # Formal REST API specification
├── compose.yaml            # Full-stack Docker Compose (DB + API + Frontend)
├── .env.example            # Required environment variables (no secrets committed)
├── backend/                # Java 21 + Spring Boot 3 + Flyway + Testcontainers
│   └── src/main/java/dev/victorpimenta/gamestore/
│       ├── auth/           # JWT, SecurityConfig, Role, AdminBootstrap
│       ├── catalog/        # Products, facets, DemoCatalog, AdminProductController
│       ├── cart/           # Server-side catalog-priced cart
│       ├── order/          # Idempotent checkout, orders, cancellation, admin orders
│       └── payment/        # StripePaymentGateway (test-only), webhooks, MockCheckout
└── frontend/               # React + TypeScript + Vite + Vitest (88 tests)
    └── src/                # Accessible storefront, cart, checkout, orders & admin UI
```

---

## How to Run Locally

### Full stack with Docker Compose

```sh
cp .env.example .env
# Set POSTGRES_PASSWORD, APP_JWT_SECRET, and optional APP_ADMIN_EMAIL / APP_ADMIN_PASSWORD
docker compose --profile full up --build
```

- Storefront: `http://localhost:5173`
- REST API: `http://localhost:8080/api/v1`

### Backend & Frontend tests separately

```sh
# Backend (Java 21 + Docker for Testcontainers)
cd backend && ./mvnw verify

# Frontend (Node.js 18+)
cd frontend && npm install && npx vitest run && npm run build
```
