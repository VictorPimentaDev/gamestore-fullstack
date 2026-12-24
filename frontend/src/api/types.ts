/** Shapes of the REST API, money in integer minor units. The shared contract is the source of these. */

export type Role = 'CUSTOMER' | 'ADMIN';

export interface User {
  id: string;
  name: string;
  email: string;
  roles: Role[];
}

export interface AuthResult {
  accessToken: string;
  user: User;
}

export interface Registration {
  name: string;
  email: string;
  password: string;
}

export interface Credentials {
  email: string;
  password: string;
}

export interface Product {
  id: string;
  slug: string;
  title: string;
  summary: string;
  description: string;
  genre: string;
  platform: string;
  priceCents: number;
  currency: string;
  stock: number;
  coverUrl: string | null;
  active: boolean;
  releasedOn: string;
  version: number;
}

export type ProductInput = Omit<Product, 'id' | 'version' | 'currency'> & { version?: number };

export type ProductSort = 'newest' | 'title' | 'price_asc' | 'price_desc';

export interface ProductQuery {
  q?: string;
  genre?: string;
  platform?: string;
  minPriceCents?: number;
  maxPriceCents?: number;
  inStock?: boolean;
  sort: ProductSort;
  page: number;
  size: number;
}

export interface Page<T> {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export interface Facets {
  genres: string[];
  platforms: string[];
}

export interface CartItem {
  productId: string;
  slug: string;
  title: string;
  coverUrl: string | null;
  quantity: number;
  unitPriceCents: number;
  lineTotalCents: number;
  availableStock: number;
}

export interface Cart {
  items: CartItem[];
  subtotalCents: number;
  currency: string;
}

export interface Address {
  line1: string;
  city: string;
  region: string;
  postalCode: string;
  country: string;
}

export interface CheckoutRequest {
  expectedTotalCents: number;
  customerName: string;
  email: string;
  address: Address;
}

export interface CheckoutResult {
  orderId: string;
  status: OrderStatus;
  totalCents: number;
  currency: string;
  checkoutUrl: string | null;
  mode: 'test' | 'mock';
}

export type OrderStatus =
  | 'PENDING_PAYMENT'
  | 'PAID'
  | 'PAYMENT_FAILED'
  | 'CANCELLED'
  | 'FULFILLED'
  | 'REFUNDED'
  | 'NEEDS_REVIEW';

export interface OrderSummary {
  id: string;
  status: OrderStatus;
  totalCents: number;
  currency: string;
  createdAt: string;
  itemCount: number;
}

export interface AdminOrderSummary extends OrderSummary {
  email: string;
}

export interface OrderItem {
  productId: string;
  title: string;
  quantity: number;
  unitPriceCents: number;
  lineTotalCents: number;
}

export interface Order extends OrderSummary {
  checkoutUrl: string | null;
  expiresAt: string;
  items: OrderItem[];
  customerName: string;
  email: string;
  address: Address;
}

export interface PageRequest {
  page: number;
  size: number;
}

/** Everything the UI needs from a store, implemented by the HTTP and the mock adapter. */
export interface StoreApi {
  register(input: Registration): Promise<AuthResult>;
  login(input: Credentials): Promise<AuthResult>;
  me(signal?: AbortSignal): Promise<User>;

  listProducts(query: ProductQuery, signal?: AbortSignal): Promise<Page<Product>>;
  getProduct(slug: string, signal?: AbortSignal): Promise<Product>;
  getFacets(signal?: AbortSignal): Promise<Facets>;

  getCart(signal?: AbortSignal): Promise<Cart>;
  setCartItem(productId: string, quantity: number): Promise<Cart>;
  removeCartItem(productId: string): Promise<Cart>;

  checkout(idempotencyKey: string, request: CheckoutRequest): Promise<CheckoutResult>;

  listOrders(request: PageRequest, signal?: AbortSignal): Promise<Page<OrderSummary>>;
  getOrder(id: string, signal?: AbortSignal): Promise<Order>;
  cancelOrder(id: string): Promise<Order>;
  adminGetOrder(id: string, signal?: AbortSignal): Promise<Order>;

  adminListProducts(
    query: PageRequest & { q?: string },
    signal?: AbortSignal,
  ): Promise<Page<Product>>;
  adminGetProduct(id: string, signal?: AbortSignal): Promise<Product>;
  adminCreateProduct(input: ProductInput): Promise<Product>;
  adminUpdateProduct(id: string, input: ProductInput): Promise<Product>;
  adminDeactivateProduct(id: string): Promise<void>;
  adminListOrders(
    query: PageRequest & { status?: OrderStatus },
    signal?: AbortSignal,
  ): Promise<Page<AdminOrderSummary>>;
  adminSetOrderStatus(id: string, status: OrderStatus): Promise<Order>;
}
