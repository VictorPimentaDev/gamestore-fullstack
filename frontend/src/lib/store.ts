import { ApiError } from '../api/errors';
import { createHttpApi } from '../api/http-api';
import type { Cart, CheckoutRequest, Credentials, Registration, StoreApi, User } from '../api/types';

interface GuestLine { id: string; slug: string; quantity: number; target?: number; userId?: string }
const GUEST = 'carthouse.guest';
const ATTEMPT = 'carthouse.checkout';

export function checkoutTarget(target: string, origin: string): string {
  const url = new URL(target, origin);
  if (url.username || url.password || !['https:', 'http:'].includes(url.protocol) ||
    (url.origin !== origin && url.origin !== 'https://checkout.stripe.com')) {
    throw new Error('The store returned an unsafe checkout link. Please contact support.');
  }
  return url.href;
}

export class Store {
  token: string | null = null;
  user: User | null = null;
  api: StoreApi;
  demo = false;
  simulatePayment?: (id: string, outcome: 'PAID' | 'PAYMENT_FAILED') => Promise<void>;

  constructor(private readonly local: Storage, private readonly session: Storage) {
    this.token = session.getItem('carthouse.session');
    this.api = createHttpApi({ baseUrl: '/api/v1', getToken: () => this.token, onUnauthorized: () => this.signOut() });
  }

  private guest(): GuestLine[] {
    try {
      const parsed: unknown = JSON.parse(this.local.getItem(GUEST) ?? '[]');
      if (!Array.isArray(parsed)) return [];
      return parsed.filter((line): line is GuestLine => line !== null && typeof line === 'object' &&
        typeof line.id === 'string' && typeof line.slug === 'string' &&
        Number.isSafeInteger(line.quantity) && line.quantity > 0 && line.quantity <= 20 &&
        (line.target === undefined || (Number.isSafeInteger(line.target) && line.target > 0)) &&
        (line.userId === undefined || typeof line.userId === 'string'));
    } catch { return []; }
  }

  async signIn(input: Credentials | Registration): Promise<void> {
    const result = 'name' in input ? await this.api.register(input) : await this.api.login(input);
    this.token = result.accessToken;
    this.session.setItem('carthouse.session', result.accessToken);
    this.user = await this.api.me();
    await this.mergeGuest();
  }

  signOut(): void { this.token = null; this.user = null; this.session.removeItem('carthouse.session'); }

  async mergeGuest(): Promise<void> {
    if (!this.user) return;
    for (const line of this.guest()) {
      const lines = this.guest();
      const cart = await this.api.getCart();
      const target = line.userId === this.user.id && line.target !== undefined ? line.target :
        (cart.items.find((item) => item.productId === line.id)?.quantity ?? 0) + line.quantity;
      this.local.setItem(GUEST, JSON.stringify(lines.map((item) => item.id === line.id ?
        { ...item, target, userId: this.user?.id } : item)));
      await this.api.setCartItem(line.id, target);
      this.local.setItem(GUEST, JSON.stringify(this.guest().filter((item) => item.id !== line.id)));
    }
  }

  hasGuest(): boolean { return this.guest().length > 0; }
  discardGuest(): void { this.local.setItem(GUEST, '[]'); }

  async cart(): Promise<Cart> {
    if (this.token) return this.api.getCart();
    const items = await Promise.all(this.guest().map(async (line) => {
      try {
        const p = await this.api.getProduct(line.slug);
        return { productId: p.id, slug: p.slug, title: p.title, coverUrl: p.coverUrl, quantity: line.quantity,
          unitPriceCents: p.priceCents, lineTotalCents: p.priceCents * line.quantity, availableStock: p.stock };
      } catch (error) {
        if (!(error instanceof ApiError) || error.status !== 404) throw error;
        return { productId: line.id, slug: line.slug, title: `${line.slug} (unavailable)`, coverUrl: null,
          quantity: line.quantity, unitPriceCents: 0, lineTotalCents: 0, availableStock: 0 };
      }
    }));
    return { items, subtotalCents: items.reduce((sum, item) => sum + item.lineTotalCents, 0), currency: 'USD' };
  }

  async setQuantity(id: string, slug: string, quantity: number): Promise<void> {
    if (!Number.isSafeInteger(quantity) || quantity < 0 || quantity > 20) throw new Error('Enter a whole quantity from 0 to 20.');
    if (this.token) {
      if (quantity === 0) await this.api.removeCartItem(id);
      else await this.api.setCartItem(id, quantity);
    } else {
      if (quantity > 0) {
        const p = await this.api.getProduct(slug);
        if (p.stock < quantity || p.id !== id) throw new Error('That quantity is no longer available.');
      }
      const lines = this.guest().filter((item) => item.id !== id);
      if (quantity > 0) lines.push({ id, slug, quantity });
      this.local.setItem(GUEST, JSON.stringify(lines));
    }
  }

  async checkout(body: CheckoutRequest) {
    if (!this.user) throw new ApiError(401, 'Please sign in.');
    const storageKey = `${ATTEMPT}.${this.user.id}`;
    const fingerprint = JSON.stringify(body);
    const saved: unknown = JSON.parse(this.session.getItem(storageKey) ?? 'null');
    let key: string = crypto.randomUUID();
    if (saved && typeof saved === 'object' && 'key' in saved && typeof saved.key === 'string' && 'fingerprint' in saved) {
      if (saved.fingerprint !== fingerprint) throw new Error('Retry with the same details first, then check your order history.');
      key = saved.key;
    }
    this.session.setItem(storageKey, JSON.stringify({ key, fingerprint }));
    try {
      const result = await this.api.checkout(key, body);
      if (!['test', 'mock'].includes(result.mode)) throw new Error('Only test checkout is enabled.');
      this.session.setItem(storageKey, JSON.stringify({ key, fingerprint, orderId: result.orderId }));
      return result;
    } catch (error) {
      // Explicit validation failures did not create an order; ambiguous failures keep the key.
      if (error instanceof ApiError && [400, 409, 422].includes(error.status)) this.session.removeItem(storageKey);
      throw error;
    }
  }

  finishCheckout(orderId: string): void {
    if (!this.user) return;
    const key = `${ATTEMPT}.${this.user.id}`;
    const saved: unknown = JSON.parse(this.session.getItem(key) ?? 'null');
    if (saved && typeof saved === 'object' && 'orderId' in saved && saved.orderId === orderId) this.session.removeItem(key);
  }
}
