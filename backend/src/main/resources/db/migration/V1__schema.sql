CREATE TABLE users (
  id            uuid PRIMARY KEY,
  name          text NOT NULL,
  email         text NOT NULL UNIQUE, -- stored lowercase
  password_hash text NOT NULL,
  role          text NOT NULL CHECK (role IN ('CUSTOMER', 'ADMIN')),
  created_at    timestamptz NOT NULL DEFAULT now()
);

-- The price and quantity caps keep any cart total inside Stripe's 8-digit amount limit:
-- 50 lines x 20 units x 99999 cents = 99,999,000.
CREATE TABLE products (
  id          uuid PRIMARY KEY,
  slug        text NOT NULL UNIQUE,
  title       text NOT NULL,
  summary     text NOT NULL,
  description text NOT NULL,
  genre       text NOT NULL,
  platform    text NOT NULL,
  price_cents integer NOT NULL CHECK (price_cents BETWEEN 50 AND 99999),
  stock       integer NOT NULL CHECK (stock >= 0),
  cover_url   text,
  active      boolean NOT NULL DEFAULT true,
  released_on date NOT NULL,
  version     bigint NOT NULL DEFAULT 0,
  created_at  timestamptz NOT NULL DEFAULT now(),
  updated_at  timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE cart_items (
  user_id    uuid NOT NULL REFERENCES users (id),
  product_id uuid NOT NULL REFERENCES products (id),
  quantity   integer NOT NULL CHECK (quantity BETWEEN 1 AND 20),
  added_at   timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (user_id, product_id)
);

CREATE TABLE orders (
  id                  uuid PRIMARY KEY,
  user_id             uuid NOT NULL REFERENCES users (id),
  status              text NOT NULL CHECK (status IN (
    'PENDING_PAYMENT', 'PAID', 'PAYMENT_FAILED', 'CANCELLED', 'FULFILLED', 'REFUNDED', 'NEEDS_REVIEW')),
  total_cents         bigint NOT NULL CHECK (total_cents > 0),
  currency            text NOT NULL,
  item_count          integer NOT NULL CHECK (item_count > 0),
  idempotency_key     text NOT NULL,
  request_hash        text NOT NULL,
  customer_name       text NOT NULL,
  email               text NOT NULL,
  address_line1       text NOT NULL,
  address_city        text NOT NULL,
  address_region      text NOT NULL,
  address_postal_code text NOT NULL,
  address_country     text NOT NULL,
  payment_session_id  text UNIQUE,
  checkout_url        text,
  expires_at          timestamptz NOT NULL,
  paid_at             timestamptz,
  created_at          timestamptz NOT NULL DEFAULT now(),
  updated_at          timestamptz NOT NULL DEFAULT now(),
  UNIQUE (user_id, idempotency_key)
);
CREATE INDEX orders_by_user ON orders (user_id, created_at DESC);
CREATE INDEX orders_by_status ON orders (status, created_at DESC);
CREATE INDEX orders_awaiting_payment ON orders (expires_at) WHERE status = 'PENDING_PAYMENT';

-- Price and title are snapshots: later catalog edits must not rewrite order history.
CREATE TABLE order_items (
  order_id         uuid NOT NULL REFERENCES orders (id),
  product_id       uuid NOT NULL REFERENCES products (id),
  title            text NOT NULL,
  unit_price_cents integer NOT NULL,
  quantity         integer NOT NULL CHECK (quantity > 0),
  PRIMARY KEY (order_id, product_id)
);

-- One row per provider event ever applied; this primary key is the webhook replay defense.
CREATE TABLE payment_events (
  event_id    text PRIMARY KEY,
  type        text NOT NULL,
  order_id    uuid,
  received_at timestamptz NOT NULL DEFAULT now()
);
