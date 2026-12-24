import { beforeEach, expect, it, vi } from 'vitest';
import { createMockApi, DEMO_PASSWORD } from '../api/mock-api';
import { Store, checkoutTarget } from './store';
import type { CheckoutRequest } from '../api/types';
let store: Store;
beforeEach(() => {
  store = new Store(localStorage, sessionStorage);
  store.api = createMockApi({ getToken: () => store.token, storage: null, latencyMs: 0 });
});
it('keeps a guest cart across reloads and merges it exactly once', async () => {
  const product = await store.api.getProduct('tin-harvest');
  await store.setQuantity(product.id, product.slug, 2);
  expect((await store.cart()).items[0]?.quantity).toBe(2);
  await store.signIn({ email: 'customer@carthouse.test', password: DEMO_PASSWORD });
  await store.mergeGuest();
  expect((await store.cart()).items[0]?.quantity).toBe(2);
  expect(localStorage.getItem('carthouse.guest')).toBe('[]');
});
it('retries an ambiguous merge without adding the quantity twice', async () => {
  await store.setQuantity('p-004', 'tin-harvest', 2);
  const real = store.api.setCartItem;
  vi.spyOn(store.api, 'setCartItem').mockImplementationOnce(async (...args) => {
    await real(...args);
    throw new Error('Connection lost after server accepted');
  });
  await expect(store.signIn({ email: 'customer@carthouse.test', password: DEMO_PASSWORD })).rejects.toThrow();
  await store.mergeGuest();
  expect((await store.cart()).items[0]?.quantity).toBe(2);
});
it('ignores malformed persisted guest data', async () => {
  localStorage.setItem('carthouse.guest', '{');
  expect((await store.cart()).items).toEqual([]);
});
it('reuses checkout keys after network errors and refuses changed details', async () => {
  await store.signIn({ email: 'customer@carthouse.test', password: DEMO_PASSWORD });
  const form: CheckoutRequest = { expectedTotalCents: 1499, customerName: 'Demo', email: 'demo@example.test', address: { line1: '1 Test', city: 'Test', region: 'CA', postalCode: '12345', country: 'US' } };
  const send = vi.spyOn(store.api, 'checkout').mockRejectedValue(new Error('Offline'));
  await expect(store.checkout(form)).rejects.toThrow('Offline');
  await expect(store.checkout(form)).rejects.toThrow('Offline');
  expect(send.mock.calls[0]?.[0]).toBe(send.mock.calls[1]?.[0]);
  await expect(store.checkout({ ...form, customerName: 'Changed' })).rejects.toThrow('same details');
  expect(send).toHaveBeenCalledTimes(2);
});
it('only permits same-origin or Stripe HTTPS checkout targets', () => {
  expect(checkoutTarget('/orders/1', 'https://store.test')).toBe('https://store.test/orders/1');
  expect(checkoutTarget('https://checkout.stripe.com/c/pay/test', 'https://store.test')).toContain('stripe.com');
  for (const target of ['javascript:alert(1)', '//evil.test', 'https://checkout.stripe.com.evil.test', 'https://name@checkout.stripe.com']) {
    expect(() => checkoutTarget(target, 'https://store.test')).toThrow();
  }
});
it('restores tab-scoped authorization after a provider redirect', async () => {
  await store.signIn({ email: 'customer@carthouse.test', password: DEMO_PASSWORD });
  const reloaded = new Store(localStorage, sessionStorage);
  expect(reloaded.token).toBe(store.token);
  store.signOut();
  expect(new Store(localStorage, sessionStorage).token).toBeNull();
});
