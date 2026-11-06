import { expect, it } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { createMemoryRouter, RouterProvider } from 'react-router';
import axe from 'axe-core';
import { createRoutes } from './routes';
import { Store } from './lib/store';
import { createMockApi, DEMO_PASSWORD } from './api/mock-api';

async function start(path = '/', admin = false) {
  const store = new Store(localStorage, sessionStorage);
  const mock = createMockApi({ getToken: () => store.token, storage: null, latencyMs: 0 });
  store.api = mock; store.demo = true;
  store.simulatePayment = mock.simulatePayment.bind(mock);
  if (admin) await store.signIn({ email: 'admin@carthouse.test', password: DEMO_PASSWORD });
  const router = createMemoryRouter(createRoutes(store), { initialEntries: [path] });
  render(<RouterProvider router={router} />);
  await screen.findByRole('main');
  return { store, router, user: userEvent.setup() };
}

it('searches the catalog through URL state and shows an empty result', async () => {
  const { user } = await start();
  await user.type(await screen.findByLabelText('Search games'), 'No such game');
  await user.click(screen.getByRole('button', { name: 'Search' }));
  expect(await screen.findByText('No games on this shelf.')).toBeVisible();
});

it('adds a guest game, signs in, checks out and records a simulated order', async () => {
  const { user } = await start('/games/tin-harvest');
  await user.click(await screen.findByRole('button', { name: 'Add to cart' }));
  expect(await screen.findByRole('heading', { name: 'Your cart' })).toBeVisible();
  await user.click(screen.getByRole('link', { name: 'Sign in to checkout' }));
  await user.type(await screen.findByLabelText('Email'), 'customer@carthouse.test');
  await user.type(screen.getByLabelText('Password'), DEMO_PASSWORD);
  await user.click(screen.getByRole('button', { name: 'Sign in' }));
  await user.click(await screen.findByRole('link', { name: 'Continue to test checkout' }));
  for (const [label, value] of [['Street address', '1 Test Road'], ['City', 'Demo'], ['State / region', 'CA'], ['Postal code', '12345'], ['Country code', 'US']]) {
    await user.type(await screen.findByLabelText(label ?? ''), value ?? '');
  }
  await user.click(screen.getByRole('button', { name: 'Create test order' }));
  await user.click(await screen.findByRole('button', { name: 'Simulate success' }));
  expect(await screen.findByText('Paid')).toBeVisible();
  expect(screen.getByText('Tin Harvest × 1')).toBeVisible();
});

it('requires sign-in for admin routes and never shows admin navigation to guests', async () => {
  await start('/admin');
  expect(await screen.findByRole('heading', { name: 'Welcome back' })).toBeVisible();
  expect(screen.queryByRole('link', { name: 'Admin' })).toBeNull();
});

it('edits inventory with an authorized admin account', async () => {
  const { user, store } = await start('/admin/products/p-004', true);
  const stock = await screen.findByLabelText('Stock');
  await user.clear(stock); await user.type(stock, '7');
  await user.click(screen.getByRole('button', { name: 'Save game' }));
  await screen.findByRole('heading', { name: 'Store desk' });
  expect((await store.api.getProduct('tin-harvest')).stock).toBe(7);
});

it.each(['/', '/games/tin-harvest', '/cart', '/login', '/register', '/orders', '/admin', '/admin/products/new', '/admin/orders'])('has accessible structure at %s', async (path) => {
  await start(path, path.startsWith('/admin') || path === '/orders');
  await waitFor(() => expect(screen.queryByText('Loading the store…')).toBeNull());
  const result = await axe.run(document.body, { rules: { 'color-contrast': { enabled: false } } });
  expect(result.violations.map((v) => `${v.id}: ${v.nodes.map((n) => n.html).join(' ')}`)).toEqual([]);
});

it('restores the cart when the provider returns a cancelled order', async () => {
  const { store, router } = await start('/', true);
  await store.api.setCartItem('p-004', 1);
  const result = await store.api.checkout('cancel-return', { expectedTotalCents: 1499, customerName: 'Demo', email: 'demo@example.test', address: { line1: '1 Test', city: 'Demo', region: 'CA', postalCode: '12345', country: 'US' } });
  await router.navigate(`/cart?checkout=cancelled&orderId=${result.orderId}`);
  expect(await screen.findByRole('heading', { name: 'Tin Harvest', level: 2 })).toBeVisible();
  expect((await store.api.getOrder(result.orderId)).status).toBe('CANCELLED');
});
