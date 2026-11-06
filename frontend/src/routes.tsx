import { redirect, redirectDocument } from 'react-router';
import type { ActionFunctionArgs, RouteObject } from 'react-router';
import { ApiError } from './api/errors';
import { parseCatalogQuery } from './lib/catalog-query';
import { parseMoneyToCents } from './lib/money';
import { ORDER_STATUSES } from './lib/order-status';
import { checkoutTarget, type Store } from './lib/store';
import { Shell, StoreContext, RouteError, Empty } from './ui';
import { Catalog, ProductPage } from './pages/catalog';
import { AuthPage, CartPage, CheckoutPage, OrderDetail, OrderList, TestPayment } from './pages/account';
import { AdminOrders, AdminProduct, AdminProducts } from './pages/admin';

const text = (form: FormData, name: string) => String(form.get(name) ?? '').trim();
const query = (request: Request) => parseCatalogQuery(new URL(request.url).searchParams);
function action(run: (args: ActionFunctionArgs, form: FormData) => Promise<unknown>) {
  return async (args: ActionFunctionArgs) => {
    try { return await run(args, await args.request.formData()); }
    catch (error) {
      if (error instanceof Response) throw error;
      return { error: error instanceof Error ? error.message : 'Something went wrong. Please try again.',
        fields: error instanceof ApiError ? error.fieldErrors : undefined };
    }
  };
}

export function createRoutes(store: Store): RouteObject[] {
  const api = store.api;
  async function requireUser(admin = false, next = '/cart') {
    if (!store.token) throw redirect(`/login?next=${encodeURIComponent(next)}`);
    try { store.user = await api.me(); }
    catch (error) {
      if (error instanceof ApiError && error.status === 401) { store.signOut(); throw redirect('/login'); }
      throw error;
    }
    if (admin && !store.user.roles.includes('ADMIN')) throw new ApiError(403, 'Your account does not have the admin role.');
  }
  const signIn = action(async ({ request }, f) => {
    const credentials = { email: text(f, 'email'), password: String(f.get('password') ?? '') };
    await store.signIn(f.has('name') ? { ...credentials, name: text(f, 'name') } : credentials);
    const next = new URL(request.url).searchParams.get('next');
    return redirect(next?.startsWith('/') && !next.startsWith('//') && !next.includes('\\') ? next : '/cart');
  });
  return [{ loader: async () => {
    if (store.token) { try { store.user = await api.me(); } catch (error) { if (error instanceof ApiError && error.status === 401) store.signOut(); else throw error; } }
    return null;
  }, errorElement: <RouteError />, element: <StoreContext value={store}><Shell /></StoreContext>, hydrateFallbackElement: <p role="status">Loading the store…</p>, children: [
    { errorElement: <RouteError />, children: [
      { index: true, element: <Catalog />, loader: async ({ request }) => {
        const [page, facets] = await Promise.all([api.listProducts(query(request), request.signal), api.getFacets(request.signal)]);
        return { page, facets };
      } },
      { path: 'games/:slug', element: <ProductPage />, loader: ({ params, request }) => api.getProduct(params.slug ?? '', request.signal) },
      { path: 'login', element: <AuthPage />, action: signIn },
      { path: 'register', element: <AuthPage register />, action: signIn },
      { path: 'logout', action: () => { store.signOut(); return redirect('/'); } },
      { path: 'cart', element: <CartPage />, loader: async ({ request }) => {
        const params = new URL(request.url).searchParams;
        if (params.get('checkout') === 'cancelled' && params.get('orderId')) {
          await requireUser(false, `${new URL(request.url).pathname}${new URL(request.url).search}`);
          await api.cancelOrder(params.get('orderId') ?? ''); store.finishCheckout(params.get('orderId') ?? '');
        }
        return store.cart();
      }, action: action(async (_, f) => {
        const intent = text(f, 'intent');
        if (intent === 'merge') await store.mergeGuest();
        else if (intent === 'discard') store.discardGuest();
        else {
          const id = text(f, 'id');
          const current = intent === 'add' ? (await store.cart()).items.find((item) => item.productId === id)?.quantity ?? 0 : 0;
          const quantity = intent === 'add' ? current + 1 : intent === 'remove' ? 0 : Number(text(f, 'quantity'));
          await store.setQuantity(id, text(f, 'slug'), quantity);
        }
        return redirect('/cart');
      }) },
      { path: 'checkout', element: <CheckoutPage />, shouldRevalidate: ({ actionResult, defaultShouldRevalidate }) => actionResult?.error ? false : defaultShouldRevalidate, loader: async () => {
        await requireUser(); const cart = await store.cart();
        if (!cart.items.length) throw redirect('/cart'); return cart;
      }, action: action(async ({ request }, f) => {
        await requireUser();
        const body = { expectedTotalCents: Number(text(f, 'expectedTotalCents')), customerName: text(f, 'customerName'), email: text(f, 'email'), address: {
          line1: text(f, 'line1'), city: text(f, 'city'), region: text(f, 'region'), postalCode: text(f, 'postalCode'), country: text(f, 'country').toUpperCase() } };
        if (!body.customerName || !body.email || Object.values(body.address).some((v) => !v)) throw new Error('Complete every checkout field.');
        const result = await store.checkout(body);
        if (!result.checkoutUrl) return redirect(`/orders/${encodeURIComponent(result.orderId)}`);
        const origin = new URL(request.url).origin;
        const target = new URL(checkoutTarget(result.checkoutUrl, origin));
        return target.origin === origin && !target.pathname.startsWith('/api/') ? redirect(`${target.pathname}${target.search}`) : redirectDocument(target.href);
      }) },
      { path: 'orders', element: <OrderList />, loader: async ({ request }) => { await requireUser(); return api.listOrders(query(request), request.signal); } },
      { path: 'orders/:id', element: <OrderDetail />, loader: async ({ params, request }) => {
        await requireUser(false, `${new URL(request.url).pathname}${new URL(request.url).search}`); const order = await api.getOrder(params.id ?? '', request.signal); store.finishCheckout(order.id); return order;
      } },
      { path: 'test-checkout/:id', element: <TestPayment />, loader: async ({ params }) => {
        await requireUser(); if (!store.demo) throw new ApiError(404, 'Local simulation is disabled.'); return api.getOrder(params.id ?? '');
      }, action: action(async ({ params }, f) => {
        await requireUser(); const outcome = text(f, 'outcome');
        if (!store.demo || !store.simulatePayment || !['PAID', 'PAYMENT_FAILED', 'CANCELLED'].includes(outcome)) throw new Error('Invalid demo action.');
        if (outcome === 'CANCELLED') { await api.cancelOrder(params.id ?? ''); store.finishCheckout(params.id ?? ''); return redirect('/cart'); }
        await store.simulatePayment(params.id ?? '', outcome === 'PAID' ? 'PAID' : 'PAYMENT_FAILED');
        return redirect(`/orders/${encodeURIComponent(params.id ?? '')}`);
      }) },
      { path: 'admin', element: <AdminProducts />, loader: async ({ request }) => { await requireUser(true); return api.adminListProducts(query(request), request.signal); } },
      { path: 'admin/products/:id', element: <AdminProduct />, shouldRevalidate: ({ actionResult, defaultShouldRevalidate }) => actionResult?.error ? false : defaultShouldRevalidate, loader: async ({ params, request }) => {
        await requireUser(true); return params.id === 'new' ? null : api.adminGetProduct(params.id ?? '', request.signal);
      }, action: action(async ({ params }, f) => {
        await requireUser(true);
        if (text(f, 'intent') === 'deactivate') { await api.adminDeactivateProduct(params.id ?? ''); return redirect('/admin'); }
        const priceCents = parseMoneyToCents(text(f, 'price')); const stock = Number(text(f, 'stock'));
        if (priceCents === null || !Number.isSafeInteger(stock) || stock < 0) throw new Error('Enter a valid price and whole stock quantity.');
        const coverUrl = text(f, 'coverUrl');
        if (coverUrl && !(coverUrl.startsWith('/') && !coverUrl.startsWith('//')) && !coverUrl.startsWith('https://')) throw new Error('Cover must be a local path or HTTPS URL.');
        const product = { title: text(f, 'title'), slug: text(f, 'slug'), summary: text(f, 'summary'), description: text(f, 'description'),
          genre: text(f, 'genre'), platform: text(f, 'platform'), priceCents, stock, ...(params.id === 'new' ? {} : { version: Number(text(f, 'version')) }), coverUrl: coverUrl || null,
          active: f.has('active'), releasedOn: text(f, 'releasedOn') };
        if (params.id === 'new') await api.adminCreateProduct(product); else await api.adminUpdateProduct(params.id ?? '', product);
        return redirect('/admin');
      }) },
      { path: 'admin/orders', element: <AdminOrders />, loader: async ({ request }) => {
        await requireUser(true); const status = ORDER_STATUSES.find((s) => s === new URL(request.url).searchParams.get('status'));
        return api.adminListOrders({ ...query(request), ...(status ? { status } : {}) }, request.signal);
      }, action: action(async (_, f) => {
        await requireUser(true); const status = ORDER_STATUSES.find((s) => s === text(f, 'status'));
        if (!status) throw new Error('Select a valid status.'); await api.adminSetOrderStatus(text(f, 'id'), status); return null;
      }) },
      { path: '*', element: <Empty title="This world is off the map."><p>The page could not be found.</p></Empty> },
    ] },
  ] }];
}
