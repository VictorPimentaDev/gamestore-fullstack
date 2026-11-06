import { ApiError, type FieldErrors } from './errors';
import type {
  AdminOrderSummary,
  AuthResult,
  Cart,
  CheckoutResult,
  Facets,
  Order,
  OrderSummary,
  Page,
  Product,
  StoreApi,
  User,
} from './types';

export interface HttpApiOptions {
  baseUrl: string;
  getToken: () => string | null;
  onUnauthorized: () => void;
  fetch?: typeof fetch;
}

interface RequestOptions {
  method?: string;
  query?: object;
  body?: unknown;
  headers?: Record<string, string>;
  signal?: AbortSignal | undefined;
}

interface ProblemBody {
  title?: string;
  detail?: string;
  code?: string;
  errors?: { field: string; message: string }[];
}

const seg = encodeURIComponent;

function toQueryString(query: object | undefined): string {
  const params = new URLSearchParams();
  for (const [key, value] of Object.entries(query ?? {})) {
    if (value !== undefined && value !== null && value !== '') params.set(key, String(value));
  }
  const text = params.toString();
  return text ? `?${text}` : '';
}

async function toApiError(response: Response): Promise<ApiError> {
  const problem = (await response.json().catch(() => ({}))) as ProblemBody;
  const fieldErrors: FieldErrors = {};
  for (const { field, message } of problem.errors ?? []) fieldErrors[field] = message;
  return new ApiError(
    response.status,
    problem.detail ?? problem.title ?? `The store answered with an error (${String(response.status)}).`,
    problem.code,
    fieldErrors,
  );
}

export function createHttpApi(options: HttpApiOptions): StoreApi {
  const { baseUrl, getToken, onUnauthorized } = options;

  async function request<T>(path: string, init: RequestOptions = {}): Promise<T> {
    const headers = new Headers(init.headers);
    const token = getToken();
    if (token) headers.set('Authorization', `Bearer ${token}`);
    if (init.body !== undefined) headers.set('Content-Type', 'application/json');

    const send = options.fetch ?? globalThis.fetch;
    let response: Response;
    try {
      response = await send(`${baseUrl}${path}${toQueryString(init.query)}`, {
        method: init.method ?? 'GET',
        headers,
        ...(init.body === undefined ? {} : { body: JSON.stringify(init.body) }),
        ...(init.signal ? { signal: init.signal } : {}),
      });
    } catch (error) {
      if (error instanceof DOMException && error.name === 'AbortError') throw error;
      throw new ApiError(0, 'We could not reach the store. Check your connection and try again.');
    }

    if (!response.ok) {
      // A failed login is a wrong password, not an expired session.
      if (response.status === 401 && path !== '/auth/login' && path !== '/auth/register') onUnauthorized();
      throw await toApiError(response);
    }
    if (response.status === 204) return undefined as T;
    return (await response.json()) as T;
  }

  return {
    register: (body) => request<AuthResult>('/auth/register', { method: 'POST', body }),
    login: (body) => request<AuthResult>('/auth/login', { method: 'POST', body }),
    me: (signal) => request<User>('/auth/me', { signal }),

    listProducts: (query, signal) => request<Page<Product>>('/products', { query, signal }),
    getProduct: (slug, signal) => request<Product>(`/products/${seg(slug)}`, { signal }),
    getFacets: (signal) => request<Facets>('/products/facets', { signal }),

    getCart: (signal) => request<Cart>('/cart', { signal }),
    setCartItem: (id, quantity) => request<Cart>(`/cart/items/${seg(id)}`, { method: 'PUT', body: { quantity } }),
    removeCartItem: (id) => request<Cart>(`/cart/items/${seg(id)}`, { method: 'DELETE' }),

    checkout: (idempotencyKey, body) =>
      request<CheckoutResult>('/checkout', {
        method: 'POST',
        body,
        headers: { 'Idempotency-Key': idempotencyKey },
      }),

    listOrders: (query, signal) => request<Page<OrderSummary>>('/orders', { query, signal }),
    getOrder: (id, signal) => request<Order>(`/orders/${seg(id)}`, { signal }),

    cancelOrder: (id) => request<Order>(`/orders/${seg(id)}/cancel`, { method: 'POST' }),
    adminGetOrder: (id, signal) => request<Order>(`/admin/orders/${seg(id)}`, { signal }),

    adminListProducts: (query, signal) => request<Page<Product>>('/admin/products', { query, signal }),
    adminGetProduct: (id, signal) => request<Product>(`/admin/products/${seg(id)}`, { signal }),
    adminCreateProduct: (body) => request<Product>('/admin/products', { method: 'POST', body }),
    adminUpdateProduct: (id, body) => request<Product>(`/admin/products/${seg(id)}`, { method: 'PUT', body }),
    adminDeactivateProduct: (id) => request<undefined>(`/admin/products/${seg(id)}`, { method: 'DELETE' }),
    adminListOrders: (query, signal) => request<Page<AdminOrderSummary>>('/admin/orders', { query, signal }),
    adminSetOrderStatus: (id, status) =>
      request<Order>(`/admin/orders/${seg(id)}/status`, { method: 'PATCH', body: { status } }),
  };
}
