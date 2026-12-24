import { beforeEach, describe, expect, it } from 'vitest';
import { createMockApi, DEMO_PASSWORD, type MockApi } from './mock-api';
import type { CheckoutRequest, ProductInput, ProductQuery } from './types';

const CUSTOMER = 'customer@carthouse.test';
const ADMIN = 'admin@carthouse.test';
const FORM: CheckoutRequest = {
  expectedTotalCents: 2998,
  customerName: 'Ada Example',
  email: CUSTOMER,
  address: { line1: '1 Main St', city: 'Springfield', region: 'IL', postalCode: '62701', country: 'US' },
};
const ALL: ProductQuery = { sort: 'title', page: 0, size: 100 };

describe('mock store enforces the same rules as the server', () => {
  let token: string | null;
  let api: MockApi;

  const signIn = async (email: string) => {
    token = (await api.login({ email, password: DEMO_PASSWORD })).accessToken;
  };
  const productIn = async (slug: string) => api.getProduct(slug);

  beforeEach(() => {
    token = null;
    api = createMockApi({ getToken: () => token, storage: null, latencyMs: 0 });
  });

  describe('auth', () => {
    it('rejects a wrong password with INVALID_CREDENTIALS', async () => {
      await expect(api.login({ email: CUSTOMER, password: 'nope' })).rejects.toMatchObject({
        status: 401,
        code: 'INVALID_CREDENTIALS',
      });
    });

    it('registers a customer and refuses a repeated email', async () => {
      const { user } = await api.register({ name: 'New', email: 'new@carthouse.test', password: 'long-enough-1' });
      expect(user.roles).toEqual(['CUSTOMER']);
      await expect(
        api.register({ name: 'Again', email: 'NEW@carthouse.test', password: 'long-enough-1' }),
      ).rejects.toMatchObject({ status: 409, code: 'EMAIL_TAKEN' });
    });

    it('answers me() only with a valid token', async () => {
      await expect(api.me()).rejects.toMatchObject({ status: 401 });
      await signIn(CUSTOMER);
      await expect(api.me()).resolves.toMatchObject({ email: CUSTOMER });
    });
  });

  it('rejects invalid cart quantities and inactive products', async () => {
    await signIn(CUSTOMER);
    for (const quantity of [0, -1, 1.5, NaN]) {
      await expect(api.setCartItem('p-004', quantity)).rejects.toMatchObject({ status: 400 });
    }
    await expect(api.setCartItem('p-021', 1)).rejects.toMatchObject({ status: 404 });
  });

  it('does not restock twice when a failed order is cancelled', async () => {
    await signIn(CUSTOMER);
    const before = await productIn('tin-harvest');
    await api.setCartItem(before.id, 1);
    const { orderId } = await api.checkout('restock', { ...FORM, expectedTotalCents: 1499 });
    await api.simulatePayment(orderId, 'PAYMENT_FAILED');
    await signIn(ADMIN);
    await expect(api.adminSetOrderStatus(orderId, 'CANCELLED')).rejects.toMatchObject({ status: 409 });
    expect((await productIn('tin-harvest')).stock).toBe(before.stock);
  });

  describe('catalog', () => {
    it('hides inactive products from the public catalog and facets', async () => {
      const page = await api.listProducts(ALL);
      expect(page.content.every((p) => p.active)).toBe(true);
      await expect(api.getProduct('paper-comet')).rejects.toMatchObject({ status: 404 });
    });

    it('searches title and summary, case-insensitively', async () => {
      const page = await api.listProducts({ ...ALL, q: 'MOTH' });
      expect(page.content.map((p) => p.slug)).toEqual(['moth-parliament']);
    });

    it('filters by genre, platform, price and stock together', async () => {
      const page = await api.listProducts({
        ...ALL,
        genre: 'Strategy',
        platform: 'Desktop',
        minPriceCents: 2000,
        maxPriceCents: 3000,
      });
      expect(page.content.map((p) => p.slug)).toEqual(['copper-tide']);
      const inStock = await api.listProducts({ ...ALL, genre: 'Strategy', platform: 'Desktop', inStock: true });
      expect(inStock.content.map((p) => p.slug)).toEqual(['moth-parliament']);
    });

    it('sorts by price and paginates', async () => {
      const first = await api.listProducts({ sort: 'price_asc', page: 0, size: 2 });
      const second = await api.listProducts({ sort: 'price_asc', page: 1, size: 2 });
      expect(first.content).toHaveLength(2);
      expect(first.content[0]?.priceCents).toBeLessThanOrEqual(first.content[1]?.priceCents ?? 0);
      expect(first.content[1]?.priceCents).toBeLessThanOrEqual(second.content[0]?.priceCents ?? 0);
      expect(first.totalPages).toBe(Math.ceil(first.totalElements / 2));
    });
  });

  describe('cart', () => {
    it('requires sign-in', async () => {
      await expect(api.getCart()).rejects.toMatchObject({ status: 401 });
    });

    it('totals lines on the server side', async () => {
      await signIn(CUSTOMER);
      const tin = await productIn('tin-harvest');
      const cart = await api.setCartItem(tin.id, 2);
      expect(cart.items[0]).toMatchObject({ quantity: 2, lineTotalCents: tin.priceCents * 2, availableStock: tin.stock });
      expect(cart.subtotalCents).toBe(tin.priceCents * 2);
    });

    it('refuses more than the available stock', async () => {
      await signIn(CUSTOMER);
      const scarce = await productIn('glasshouse-derby');
      await expect(api.setCartItem(scarce.id, scarce.stock + 1)).rejects.toMatchObject({
        status: 409,
        code: 'OUT_OF_STOCK',
      });
    });

    it('removes a line', async () => {
      await signIn(CUSTOMER);
      const tin = await productIn('tin-harvest');
      await api.setCartItem(tin.id, 1);
      await expect(api.removeCartItem(tin.id)).resolves.toMatchObject({ items: [], subtotalCents: 0 });
    });
  });

  describe('checkout', () => {
    const fillCart = async () => {
      await signIn(CUSTOMER);
      const tin = await productIn('tin-harvest');
      await api.setCartItem(tin.id, 2);
      return tin;
    };

    it('refuses an empty cart', async () => {
      await signIn(CUSTOMER);
      await expect(api.checkout('k1', FORM)).rejects.toMatchObject({ status: 400, code: 'CART_EMPTY' });
    });

    it('creates a pending order in test mode, reserves stock and empties the cart', async () => {
      const tin = await fillCart();
      const result = await api.checkout('k1', FORM);
      expect(result).toMatchObject({
        status: 'PENDING_PAYMENT',
        mode: 'test',
        totalCents: tin.priceCents * 2,
        checkoutUrl: `/test-checkout/${result.orderId}`,
      });
      expect((await productIn('tin-harvest')).stock).toBe(tin.stock - 2);
      expect((await api.getCart()).items).toEqual([]);
    });

    it('replays the same order for a repeated key, without touching stock twice', async () => {
      const tin = await fillCart();
      const first = await api.checkout('k1', FORM);
      const second = await api.checkout('k1', FORM);
      expect(second).toEqual(first);
      expect((await productIn('tin-harvest')).stock).toBe(tin.stock - 2);
      expect((await api.listOrders({ page: 0, size: 10 })).totalElements).toBe(1);
    });

    it('refuses a repeated key with a different body', async () => {
      await fillCart();
      await api.checkout('k1', FORM);
      await expect(api.checkout('k1', { ...FORM, customerName: 'Someone Else' })).rejects.toMatchObject({
        status: 422,
        code: 'IDEMPOTENCY_MISMATCH',
      });
    });

    it('catches a price change, reprices the cart, then lets the retry through', async () => {
      const tin = await fillCart();
      await signIn(ADMIN);
      await api.adminUpdateProduct(tin.id, { ...tin, priceCents: tin.priceCents + 500 });
      await signIn(CUSTOMER);

      await expect(api.checkout('k1', FORM)).rejects.toMatchObject({ status: 409, code: 'PRICE_CHANGED' });
      const repriced = await api.getCart();
      expect(repriced.items[0]?.unitPriceCents).toBe(tin.priceCents + 500);
      await expect(api.checkout('k2', { ...FORM, expectedTotalCents: repriced.subtotalCents })).resolves.toMatchObject({ totalCents: (tin.priceCents + 500) * 2 });
    });

    it('catches stock sold out after the item went into the cart', async () => {
      const tin = await fillCart();
      await signIn(ADMIN);
      await api.adminUpdateProduct(tin.id, { ...tin, stock: 1 });
      await signIn(CUSTOMER);
      await expect(api.checkout('k1', FORM)).rejects.toMatchObject({ status: 409, code: 'OUT_OF_STOCK' });
    });

    it('settles a test payment only once', async () => {
      await fillCart();
      const { orderId } = await api.checkout('k1', FORM);
      await api.simulatePayment(orderId, 'PAID');
      await api.simulatePayment(orderId, 'PAYMENT_FAILED');
      expect((await api.getOrder(orderId)).status).toBe('PAID');
    });

    it('releases reserved stock when the test payment fails', async () => {
      const tin = await fillCart();
      const { orderId } = await api.checkout('k1', FORM);
      await api.simulatePayment(orderId, 'PAYMENT_FAILED');
      expect((await api.getOrder(orderId)).status).toBe('PAYMENT_FAILED');
      expect((await productIn('tin-harvest')).stock).toBe(tin.stock);
    });
  });

  it('cancels and restores an order exactly once', async () => {
    await signIn(CUSTOMER);
    await api.setCartItem('p-004', 2);
    const { orderId } = await api.checkout('cancel-order', FORM);
    await api.cancelOrder(orderId);
    await api.cancelOrder(orderId);
    expect((await api.getCart()).items[0]?.quantity).toBe(2);
    expect((await productIn('tin-harvest')).stock).toBe(64);
  });

  it('rejects an old product version', async () => {
    await signIn(ADMIN);
    const p = await api.adminGetProduct('p-004');
    await api.adminUpdateProduct(p.id, { ...p, stock: 4 });
    await expect(api.adminUpdateProduct(p.id, { ...p, stock: 8 })).rejects.toMatchObject({ code: 'STALE_VERSION' });
  });

  describe('orders', () => {
    it('never shows one customer the orders of another', async () => {
      await signIn(CUSTOMER);
      const tin = await productIn('tin-harvest');
      await api.setCartItem(tin.id, 1);
      const { orderId } = await api.checkout('k1', { ...FORM, expectedTotalCents: 1499 });

      const other = await api.register({ name: 'Other', email: 'other@carthouse.test', password: 'long-enough-1' });
      token = other.accessToken;
      await expect(api.getOrder(orderId)).rejects.toMatchObject({ status: 404 });
      await expect(api.listOrders({ page: 0, size: 10 })).resolves.toMatchObject({ totalElements: 0 });
    });
  });

  describe('admin', () => {
    const draft: ProductInput = {
      slug: 'new-game',
      title: 'New Game',
      summary: 'Short',
      description: 'Long',
      genre: 'Puzzle',
      platform: 'Desktop',
      priceCents: 1000,
      stock: 5,
      coverUrl: null,
      active: true,
      releasedOn: '2026-01-01',
    };

    it('gates every admin call by role', async () => {
      await expect(api.adminListProducts({ page: 0, size: 10 })).rejects.toMatchObject({ status: 401 });
      await signIn(CUSTOMER);
      await expect(api.adminListProducts({ page: 0, size: 10 })).rejects.toMatchObject({ status: 403 });
      await expect(api.adminListOrders({ page: 0, size: 10 })).rejects.toMatchObject({ status: 403 });
      await expect(api.adminCreateProduct(draft)).rejects.toMatchObject({ status: 403 });
    });

    it('lists inactive products too', async () => {
      await signIn(ADMIN);
      const page = await api.adminListProducts({ q: 'paper comet', page: 0, size: 10 });
      expect(page.content.map((p) => p.active)).toEqual([false]);
    });

    it('validates input with field errors', async () => {
      await signIn(ADMIN);
      await expect(
        api.adminCreateProduct({ ...draft, slug: 'tin-harvest', title: ' ', priceCents: -1, stock: 1.5 }),
      ).rejects.toMatchObject({
        status: 400,
        fieldErrors: {
          slug: expect.any(String) as string,
          title: expect.any(String) as string,
          priceCents: expect.any(String) as string,
          stock: expect.any(String) as string,
        },
      });
    });

    it('creates, updates and soft-deletes a product', async () => {
      await signIn(ADMIN);
      const created = await api.adminCreateProduct(draft);
      await expect(api.getProduct('new-game')).resolves.toMatchObject({ id: created.id });

      await api.adminUpdateProduct(created.id, { ...draft, version: created.version, title: 'Renamed' });
      await expect(api.adminGetProduct(created.id)).resolves.toMatchObject({ title: 'Renamed' });

      await api.adminDeactivateProduct(created.id);
      await expect(api.getProduct('new-game')).rejects.toMatchObject({ status: 404 });
      await expect(api.adminGetProduct(created.id)).resolves.toMatchObject({ active: false });
    });

    it('allows only legal status changes', async () => {
      await signIn(CUSTOMER);
      const tin = await productIn('tin-harvest');
      await api.setCartItem(tin.id, 1);
      const { orderId } = await api.checkout('k1', { ...FORM, expectedTotalCents: 1499 });

      await signIn(ADMIN);
      await expect(api.adminSetOrderStatus(orderId, 'FULFILLED')).rejects.toMatchObject({ status: 409 });
      await expect(api.adminSetOrderStatus(orderId, 'PAID')).rejects.toMatchObject({ status: 409 });
      await signIn(CUSTOMER);
      await api.simulatePayment(orderId, 'PAID');
      await signIn(ADMIN);
      await expect(api.adminSetOrderStatus(orderId, 'FULFILLED')).resolves.toMatchObject({ status: 'FULFILLED' });

      const listed = await api.adminListOrders({ status: 'FULFILLED', page: 0, size: 10 });
      expect(listed.content[0]).toMatchObject({ id: orderId, email: CUSTOMER });
    });
  });

  it('keeps its state across reloads when given storage', async () => {
    const reload = () => createMockApi({ getToken: () => token, storage: localStorage, latencyMs: 0 });
    api = reload();
    await signIn(CUSTOMER);
    const tin = await productIn('tin-harvest');
    await api.setCartItem(tin.id, 3);
    api = reload();
    expect((await api.getCart()).items[0]?.quantity).toBe(3);
  });
});
