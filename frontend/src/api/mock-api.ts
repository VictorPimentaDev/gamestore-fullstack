import { NEXT_STATUSES } from '../lib/order-status';
import { ApiError, type FieldErrors } from './errors';
import { seedProducts } from './mock-data';
import type {
  AdminOrderSummary,
  AuthResult,
  Cart,
  CheckoutRequest,
  CheckoutResult,
  Credentials,
  Facets,
  Order,
  OrderStatus,
  OrderSummary,
  Page,
  PageRequest,
  Product,
  ProductInput,
  ProductQuery,
  Registration,
  StoreApi,
  User,
} from './types';

/** The password of the demo accounts. It only exists in this browser-only mock. */
export const DEMO_PASSWORD = 'carthouse-demo';

const STORAGE_KEY = 'carthouse.mock.v1';
const CURRENCY = 'USD';

interface StoredUser extends User {
  password: string;
}

interface CartLine {
  productId: string;
  quantity: number;
  /** Price when the line was last confirmed, so checkout can spot a change. */
  unitPriceCents: number;
}

interface StoredOrder extends Order {
  userId: string;
}

interface IdempotentReplay {
  fingerprint: string;
  result: CheckoutResult;
}

interface State {
  products: Product[];
  users: StoredUser[];
  carts: Record<string, CartLine[]>;
  orders: StoredOrder[];
  replays: Record<string, IdempotentReplay>;
  nextId: number;
}

export interface MockApiOptions {
  getToken: () => string | null;
  /** Where state survives reloads. Null keeps it in memory. */
  storage: Pick<Storage, 'getItem' | 'setItem'> | null;
  latencyMs: number;
}

export interface MockApi extends StoreApi {
  /** Stands in for the payment provider's webhook. No card data is involved. */
  simulatePayment(orderId: string, outcome: 'PAID' | 'PAYMENT_FAILED'): Promise<void>;
}

function initialState(): State {
  return {
    products: seedProducts(),
    users: [
      { id: 'u-customer', name: 'Demo Customer', email: 'customer@carthouse.test', roles: ['CUSTOMER'], password: DEMO_PASSWORD },
      { id: 'u-admin', name: 'Demo Admin', email: 'admin@carthouse.test', roles: ['CUSTOMER', 'ADMIN'], password: DEMO_PASSWORD },
    ],
    carts: {},
    orders: [],
    replays: {},
    nextId: 1001,
  };
}

function paginate<T>(items: T[], { page, size }: PageRequest): Page<T> {
  return {
    content: items.slice(page * size, (page + 1) * size),
    page,
    size,
    totalElements: items.length,
    totalPages: Math.ceil(items.length / size),
  };
}

function matchesText(product: Product, q: string | undefined): boolean {
  if (!q) return true;
  return `${product.title} ${product.summary}`.toLowerCase().includes(q.toLowerCase());
}

function matchesQuery(product: Product, query: ProductQuery): boolean {
  return (
    matchesText(product, query.q) &&
    (!query.genre || product.genre === query.genre) &&
    (!query.platform || product.platform === query.platform) &&
    product.priceCents >= (query.minPriceCents ?? 0) &&
    product.priceCents <= (query.maxPriceCents ?? Number.MAX_SAFE_INTEGER) &&
    (!query.inStock || product.stock > 0)
  );
}

const SORTERS: Record<ProductQuery['sort'], (a: Product, b: Product) => number> = {
  newest: (a, b) => b.releasedOn.localeCompare(a.releasedOn),
  title: (a, b) => a.title.localeCompare(b.title),
  price_asc: (a, b) => a.priceCents - b.priceCents,
  price_desc: (a, b) => b.priceCents - a.priceCents,
};

function toSummary(order: StoredOrder): OrderSummary {
  const { id, status, totalCents, currency, createdAt, itemCount } = order;
  return { id, status, totalCents, currency, createdAt, itemCount };
}

function publicUser({ id, name, email, roles }: StoredUser): User {
  return { id, name, email, roles };
}

function notFound(what: string): ApiError {
  return new ApiError(404, `${what} was not found.`);
}

class MockStore implements MockApi {
  private state: State;
  private readonly options: MockApiOptions;

  constructor(options: MockApiOptions) {
    this.options = options;
    const saved = options.storage?.getItem(STORAGE_KEY);
    this.state = saved ? (JSON.parse(saved) as State) : initialState();
  }

  /** Runs one request the way a server would: after a delay, and all or nothing. */
  private async respond<T>(handler: () => T): Promise<T> {
    if (this.options.latencyMs > 0) {
      await new Promise((resolve) => setTimeout(resolve, this.options.latencyMs));
    }
    const result = handler();
    this.options.storage?.setItem(STORAGE_KEY, JSON.stringify(this.state));
    return structuredClone(result);
  }

  private currentUser(): StoredUser {
    const token = this.options.getToken();
    const user = this.state.users.find((candidate) => `mock-session-${candidate.id}` === token);
    if (!user) throw new ApiError(401, 'Please sign in to continue.');
    return user;
  }

  private requireAdmin(): StoredUser {
    const user = this.currentUser();
    if (!user.roles.includes('ADMIN')) throw new ApiError(403, 'This area is for store admins.');
    return user;
  }

  private productById(id: string): Product {
    const product = this.state.products.find((candidate) => candidate.id === id);
    if (!product) throw notFound('That game');
    return product;
  }

  private cartLines(userId: string): CartLine[] {
    return (this.state.carts[userId] ??= []);
  }

  private cartView(userId: string): Cart {
    const items = this.cartLines(userId).map((line) => {
      const product = this.productById(line.productId);
      return {
        productId: product.id,
        slug: product.slug,
        title: product.title,
        coverUrl: product.coverUrl,
        quantity: line.quantity,
        unitPriceCents: product.priceCents,
        lineTotalCents: product.priceCents * line.quantity,
        availableStock: product.active ? product.stock : 0,
      };
    });
    return {
      items,
      subtotalCents: items.reduce((sum, item) => sum + item.lineTotalCents, 0),
      currency: CURRENCY,
    };
  }

  private authResult(user: StoredUser): AuthResult {
    return { accessToken: `mock-session-${user.id}`, user: publicUser(user) };
  }

  register(input: Registration): Promise<AuthResult> {
    return this.respond(() => {
      const email = input.email.trim().toLowerCase();
      if (this.state.users.some((user) => user.email === email)) {
        throw new ApiError(409, 'That email already has an account.', 'EMAIL_TAKEN', {
          email: 'That email already has an account.',
        });
      }
      const user: StoredUser = {
        id: `u-${String(this.state.nextId++)}`,
        name: input.name.trim(),
        email,
        roles: ['CUSTOMER'],
        password: input.password,
      };
      this.state.users.push(user);
      return this.authResult(user);
    });
  }

  login({ email, password }: Credentials): Promise<AuthResult> {
    return this.respond(() => {
      const user = this.state.users.find((candidate) => candidate.email === email.trim().toLowerCase());
      if (user?.password !== password) {
        throw new ApiError(401, 'Wrong email or password.', 'INVALID_CREDENTIALS');
      }
      return this.authResult(user);
    });
  }

  me(): Promise<User> {
    return this.respond(() => publicUser(this.currentUser()));
  }

  listProducts(query: ProductQuery): Promise<Page<Product>> {
    return this.respond(() =>
      paginate(
        this.state.products
          .filter((product) => product.active && matchesQuery(product, query))
          .sort(SORTERS[query.sort]),
        query,
      ),
    );
  }

  getProduct(slug: string): Promise<Product> {
    return this.respond(() => {
      const product = this.state.products.find((candidate) => candidate.slug === slug && candidate.active);
      if (!product) throw notFound('That game');
      return product;
    });
  }

  getFacets(): Promise<Facets> {
    return this.respond(() => {
      const active = this.state.products.filter((product) => product.active);
      const distinct = (values: string[]) => [...new Set(values)].sort();
      return {
        genres: distinct(active.map((product) => product.genre)),
        platforms: distinct(active.map((product) => product.platform)),
      };
    });
  }

  getCart(): Promise<Cart> {
    return this.respond(() => this.cartView(this.currentUser().id));
  }

  setCartItem(productId: string, quantity: number): Promise<Cart> {
    return this.respond(() => {
      const { id: userId } = this.currentUser();
      const product = this.productById(productId);
      if (!product.active) throw notFound('That game');
      if (!Number.isSafeInteger(quantity) || quantity < 1 || quantity > 20) throw new ApiError(400, 'Quantity must be a positive whole number.');
      if (quantity > product.stock) {
        throw new ApiError(409, `Only ${String(product.stock)} left of ${product.title}.`, 'OUT_OF_STOCK');
      }
      const lines = this.cartLines(userId);
      const line = lines.find((candidate) => candidate.productId === productId);
      if (line) line.quantity = quantity;
      else lines.push({ productId, quantity, unitPriceCents: product.priceCents });
      return this.cartView(userId);
    });
  }

  removeCartItem(productId: string): Promise<Cart> {
    return this.respond(() => {
      const { id: userId } = this.currentUser();
      this.state.carts[userId] = this.cartLines(userId).filter((line) => line.productId !== productId);
      return this.cartView(userId);
    });
  }

  /** Re-checks every line against the live catalog, as the real checkout must. */
  private assertCartStillValid(userId: string): void {
    const lines = this.cartLines(userId);
    if (lines.length === 0) throw new ApiError(400, 'Your cart is empty.', 'CART_EMPTY');

    const short = lines.find((line) => !this.productById(line.productId).active || line.quantity > this.productById(line.productId).stock);
    if (short) {
      const product = this.productById(short.productId);
      throw new ApiError(409, `Only ${String(product.stock)} left of ${product.title}.`, 'OUT_OF_STOCK');
    }

    const stale = lines.filter((line) => line.unitPriceCents !== this.productById(line.productId).priceCents);
    if (stale.length > 0) {
      for (const line of stale) line.unitPriceCents = this.productById(line.productId).priceCents;
      throw new ApiError(409, 'A price changed since you added it. Please review your cart.', 'PRICE_CHANGED');
    }
  }

  private createOrder(user: StoredUser, request: CheckoutRequest): StoredOrder {
    const cart = this.cartView(user.id);
    for (const item of cart.items) { const p = this.productById(item.productId); p.stock -= item.quantity; p.version++; }
    this.state.carts[user.id] = [];
    const order: StoredOrder = {
      id: `ord-${String(this.state.nextId++)}`,
      userId: user.id,
      status: 'PENDING_PAYMENT',
      checkoutUrl: null,
      expiresAt: new Date(Date.now() + 35 * 60_000).toISOString(),
      totalCents: cart.subtotalCents,
      currency: cart.currency,
      createdAt: new Date().toISOString(),
      itemCount: cart.items.reduce((sum, item) => sum + item.quantity, 0),
      items: cart.items.map(({ productId, title, quantity, unitPriceCents, lineTotalCents }) => ({
        productId,
        title,
        quantity,
        unitPriceCents,
        lineTotalCents,
      })),
      ...request,
    };
    order.checkoutUrl = `/test-checkout/${order.id}`;
    this.state.orders.unshift(order);
    return order;
  }

  checkout(idempotencyKey: string, request: CheckoutRequest): Promise<CheckoutResult> {
    return this.respond(() => {
      const user = this.currentUser();
      const fingerprint = JSON.stringify(request);
      const replayKey = `${user.id}:${idempotencyKey}`;
      const replay = this.state.replays[replayKey];
      if (replay) {
        if (replay.fingerprint !== fingerprint) {
          throw new ApiError(422, 'This checkout was already submitted with other details.', 'IDEMPOTENCY_MISMATCH');
        }
        const order = this.ownOrder(replay.result.orderId);
        return { ...replay.result, checkoutUrl: order.status === 'PENDING_PAYMENT' ? order.checkoutUrl : null };
      }
      this.assertCartStillValid(user.id);
      if (request.expectedTotalCents !== this.cartView(user.id).subtotalCents) throw new ApiError(409, 'A price changed. Review your cart.', 'PRICE_CHANGED');
      const order = this.createOrder(user, request);
      const result: CheckoutResult = {
        orderId: order.id,
        status: order.status,
        totalCents: order.totalCents,
        currency: order.currency,
        checkoutUrl: `/test-checkout/${order.id}`,
        mode: 'test',
      };
      this.state.replays[replayKey] = { fingerprint, result };
      return result;
    });
  }

  simulatePayment(orderId: string, outcome: 'PAID' | 'PAYMENT_FAILED'): Promise<void> {
    return this.respond(() => {
      const order = this.ownOrder(orderId);
      // A replayed webhook must not settle an order twice.
      if (order.status !== 'PENDING_PAYMENT') return;
      order.status = outcome;
      order.checkoutUrl = null;
      if (outcome === 'PAYMENT_FAILED') this.releaseStock(order);
    });
  }

  private releaseStock(order: StoredOrder): void {
    for (const item of order.items) { const p = this.productById(item.productId); p.stock += item.quantity; p.version++; }
  }

  private ownOrder(id: string): StoredOrder {
    const user = this.currentUser();
    const order = this.state.orders.find((candidate) => candidate.id === id && candidate.userId === user.id);
    if (!order) throw notFound('That order');
    return order;
  }

  listOrders(request: PageRequest): Promise<Page<OrderSummary>> {
    return this.respond(() => {
      const user = this.currentUser();
      return paginate(this.state.orders.filter((order) => order.userId === user.id).map(toSummary), request);
    });
  }

  getOrder(id: string): Promise<Order> {
    return this.respond(() => {
      const { userId: _userId, ...order } = this.ownOrder(id);
      void _userId;
      return order;
    });
  }

  cancelOrder(id: string): Promise<Order> {
    return this.respond(() => {
      const order = this.ownOrder(id);
      if (order.status === 'CANCELLED') return order;
      if (order.status !== 'PENDING_PAYMENT') throw new ApiError(409, 'This order cannot be cancelled.');
      this.releaseStock(order);
      for (const item of order.items) {
        const lines = this.cartLines(order.userId);
        const existing = lines.find((line) => line.productId === item.productId);
        if (existing) existing.quantity += item.quantity;
        else lines.push({ productId: item.productId, quantity: item.quantity, unitPriceCents: item.unitPriceCents });
      }
      order.status = 'CANCELLED'; order.checkoutUrl = null;
      return order;
    });
  }

  adminGetOrder(id: string): Promise<Order> {
    return this.respond(() => {
      this.requireAdmin();
      const order = this.state.orders.find((item) => item.id === id);
      if (!order) throw notFound('Order');
      return order;
    });
  }

  adminListProducts(query: PageRequest & { q?: string }): Promise<Page<Product>> {
    return this.respond(() => {
      this.requireAdmin();
      const found = this.state.products.filter((product) => matchesText(product, query.q));
      return paginate(found.sort(SORTERS.title), query);
    });
  }

  adminGetProduct(id: string): Promise<Product> {
    return this.respond(() => {
      this.requireAdmin();
      return this.productById(id);
    });
  }

  private validate(input: ProductInput, ownId?: string): void {
    const errors: FieldErrors = {};
    if (!input.title.trim()) errors.title = 'Enter a title.';
    if (!/^[a-z0-9]+(?:-[a-z0-9]+)*$/.test(input.slug)) errors.slug = 'Use lowercase letters, numbers and hyphens.';
    else if (this.state.products.some((product) => product.slug === input.slug && product.id !== ownId)) {
      errors.slug = 'Another game already uses this slug.';
    }
    if (!Number.isInteger(input.priceCents) || input.priceCents < 50 || input.priceCents > 99999) errors.priceCents = 'Enter a valid price.';
    if (!Number.isInteger(input.stock) || input.stock < 0) errors.stock = 'Enter a whole number, 0 or more.';
    if (Object.keys(errors).length > 0) {
      throw new ApiError(400, 'Please check the highlighted fields.', 'VALIDATION', errors);
    }
  }

  adminCreateProduct(input: ProductInput): Promise<Product> {
    return this.respond(() => {
      this.requireAdmin();
      this.validate(input);
      const product: Product = { ...input, currency: CURRENCY, version: 0, id: `p-${String(this.state.nextId++)}` };
      this.state.products.push(product);
      return product;
    });
  }

  adminUpdateProduct(id: string, input: ProductInput): Promise<Product> {
    return this.respond(() => {
      this.requireAdmin();
      const existing = this.productById(id);
      if (input.version !== existing.version) throw new ApiError(409, 'This game changed. Reload before saving.', 'STALE_VERSION');
      this.validate(input, id);
      Object.assign(existing, input, { id, version: existing.version + 1 });
      return existing;
    });
  }

  adminDeactivateProduct(id: string): Promise<void> {
    return this.respond(() => {
      this.requireAdmin();
      this.productById(id).active = false;
    });
  }

  adminListOrders(query: PageRequest & { status?: OrderStatus }): Promise<Page<AdminOrderSummary>> {
    return this.respond(() => {
      this.requireAdmin();
      const found = this.state.orders.filter((order) => !query.status || order.status === query.status);
      return paginate(found.map((order) => ({ ...toSummary(order), email: order.email })), query);
    });
  }

  adminSetOrderStatus(id: string, status: OrderStatus): Promise<Order> {
    return this.respond(() => {
      this.requireAdmin();
      const order = this.state.orders.find((candidate) => candidate.id === id);
      if (!order) throw notFound('That order');
      if (!NEXT_STATUSES[order.status].includes(status)) {
        throw new ApiError(409, `An order that is ${order.status} cannot become ${status}.`);
      }
      if (order.status === 'PENDING_PAYMENT' && (status === 'PAYMENT_FAILED' || status === 'CANCELLED')) this.releaseStock(order);
      order.status = status;
      order.checkoutUrl = null;
      const { userId: _userId, ...view } = order;
      void _userId;
      return view;
    });
  }
}

export function createMockApi(options: MockApiOptions): MockApi {
  return new MockStore(options);
}
