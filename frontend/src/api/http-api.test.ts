import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiError } from './errors';
import { createHttpApi } from './http-api';

type FetchStub = ReturnType<typeof vi.fn<typeof fetch>>;

function json(body: unknown, status = 200, type = 'application/json'): Response {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': type } });
}

function problem(status: number, extra: object): Response {
  return json({ status, title: 'Problem', ...extra }, status, 'application/problem+json');
}

describe('http adapter', () => {
  let fetchStub: FetchStub;
  let onUnauthorized: ReturnType<typeof vi.fn<() => void>>;
  let token: string | null;

  const api = () =>
    createHttpApi({
      baseUrl: '/api/v1',
      getToken: () => token,
      onUnauthorized,
      fetch: fetchStub,
    });

  /** Method, URL, headers and parsed body of the only request sent. */
  function sent() {
    expect(fetchStub).toHaveBeenCalledTimes(1);
    const [url, init] = fetchStub.mock.calls[0] ?? [];
    return {
      url,
      method: init?.method ?? 'GET',
      headers: new Headers(init?.headers),
      body: init?.body ? (JSON.parse(String(init.body)) as unknown) : undefined,
      signal: init?.signal,
    };
  }

  beforeEach(() => {
    fetchStub = vi.fn<typeof fetch>();
    onUnauthorized = vi.fn<() => void>();
    token = null;
  });

  describe('requests match the REST contract', () => {
    it('encodes catalog filters, omitting the unset ones', async () => {
      fetchStub.mockResolvedValue(json({ content: [], page: 0, size: 12, totalElements: 0, totalPages: 0 }));
      await api().listProducts({
        q: 'moth & tin',
        genre: 'Strategy',
        minPriceCents: 1000,
        inStock: true,
        sort: 'price_asc',
        page: 2,
        size: 12,
      });
      expect(sent().url).toBe(
        '/api/v1/products?q=moth+%26+tin&genre=Strategy&minPriceCents=1000&inStock=true&sort=price_asc&page=2&size=12',
      );
    });

    it('passes the abort signal so stale searches get cancelled', async () => {
      fetchStub.mockResolvedValue(json({ genres: [], platforms: [] }));
      const { signal } = new AbortController();
      await api().getFacets(signal);
      expect(sent().url).toBe('/api/v1/products/facets');
      expect(sent().signal).toBe(signal);
    });

    it('escapes path segments', async () => {
      fetchStub.mockResolvedValue(json({}));
      await api().getProduct('../admin/x');
      expect(sent().url).toBe('/api/v1/products/..%2Fadmin%2Fx');
    });

    it('sends the bearer token when signed in, and none otherwise', async () => {
      fetchStub.mockImplementation(() => Promise.resolve(json({ items: [], subtotalCents: 0, currency: 'USD' })));
      await api().getCart();
      expect(sent().headers.has('Authorization')).toBe(false);

      fetchStub.mockClear();
      token = 'tok';
      await api().getCart();
      expect(sent().headers.get('Authorization')).toBe('Bearer tok');
    });

    it('logs in with a JSON body', async () => {
      fetchStub.mockResolvedValue(json({ accessToken: 't', user: {} }));
      await api().login({ email: 'a@b.test', password: 'pw' });
      const request = sent();
      expect(request.method).toBe('POST');
      expect(request.url).toBe('/api/v1/auth/login');
      expect(request.headers.get('Content-Type')).toBe('application/json');
      expect(request.body).toEqual({ email: 'a@b.test', password: 'pw' });
    });

    it('writes cart lines with PUT and DELETE', async () => {
      fetchStub.mockImplementation(() => Promise.resolve(json({ items: [], subtotalCents: 0, currency: 'USD' })));
      await api().setCartItem('p/1', 3);
      expect(sent()).toMatchObject({ method: 'PUT', url: '/api/v1/cart/items/p%2F1', body: { quantity: 3 } });

      fetchStub.mockClear();
      await api().removeCartItem('p1');
      expect(sent()).toMatchObject({ method: 'DELETE', url: '/api/v1/cart/items/p1' });
    });

    it('sends the idempotency key on checkout', async () => {
      fetchStub.mockResolvedValue(json({ orderId: 'o1', checkoutUrl: '/x', mode: 'test' }, 201));
      const request = {
        expectedTotalCents: 100,
        customerName: 'Ada',
        email: 'ada@b.test',
        address: { line1: '1 Main', city: 'X', region: 'Y', postalCode: '1', country: 'US' },
      };
      const result = await api().checkout('key-1', request);
      expect(result.orderId).toBe('o1');
      expect(sent()).toMatchObject({ method: 'POST', url: '/api/v1/checkout', body: request });
      expect(sent().headers.get('Idempotency-Key')).toBe('key-1');
    });

    it('reads paged orders', async () => {
      fetchStub.mockResolvedValue(json({ content: [], page: 1, size: 5, totalElements: 0, totalPages: 0 }));
      await api().listOrders({ page: 1, size: 5 });
      expect(sent().url).toBe('/api/v1/orders?page=1&size=5');
    });

    it('covers the admin endpoints', async () => {
      const input = {
        slug: 's', title: 't', summary: 'u', description: 'd', genre: 'g', platform: 'p',
        priceCents: 100, version: 3, stock: 1, coverUrl: null, active: true, releasedOn: '2026-01-01',
      };
      const cases: [() => Promise<unknown>, string, string][] = [
        [() => api().adminListProducts({ q: 'x', page: 0, size: 20 }), 'GET', '/api/v1/admin/products?q=x&page=0&size=20'],
        [() => api().adminGetProduct('p1'), 'GET', '/api/v1/admin/products/p1'],
        [() => api().adminCreateProduct(input), 'POST', '/api/v1/admin/products'],
        [() => api().adminUpdateProduct('p1', input), 'PUT', '/api/v1/admin/products/p1'],
        [() => api().adminListOrders({ status: 'PAID', page: 0, size: 20 }), 'GET', '/api/v1/admin/orders?status=PAID&page=0&size=20'],
        [() => api().cancelOrder('o1'), 'POST', '/api/v1/orders/o1/cancel'],
        [() => api().adminGetOrder('o1'), 'GET', '/api/v1/admin/orders/o1'],
        [() => api().adminSetOrderStatus('o1', 'FULFILLED'), 'PATCH', '/api/v1/admin/orders/o1/status'],
      ];
      for (const [call, method, url] of cases) {
        fetchStub.mockClear();
        fetchStub.mockResolvedValue(json({}));
        await call();
        expect(sent()).toMatchObject({ method, url });
      }
    });

    it('treats 204 as success with no body', async () => {
      fetchStub.mockResolvedValue(new Response(null, { status: 204 }));
      await expect(api().adminDeactivateProduct('p1')).resolves.toBeUndefined();
      expect(sent()).toMatchObject({ method: 'DELETE', url: '/api/v1/admin/products/p1' });
    });
  });

  describe('errors', () => {
    it('maps problem+json to ApiError with code and field errors', async () => {
      fetchStub.mockResolvedValue(
        problem(400, {
          detail: 'Check the form',
          code: 'VALIDATION',
          errors: [{ field: 'email', message: 'Already used' }],
        }),
      );
      const error = await api().register({ name: 'A', email: 'a@b.test', password: 'pw' }).catch((e: unknown) => e);
      expect(error).toBeInstanceOf(ApiError);
      expect(error).toMatchObject({
        status: 400,
        code: 'VALIDATION',
        message: 'Check the form',
        fieldErrors: { email: 'Already used' },
      });
    });

    it('survives an error body that is not JSON', async () => {
      fetchStub.mockResolvedValue(new Response('<html>bad gateway</html>', { status: 502 }));
      await expect(api().getFacets()).rejects.toMatchObject({ status: 502, code: undefined });
    });

    it('reports network failure as status 0', async () => {
      fetchStub.mockRejectedValue(new TypeError('Failed to fetch'));
      await expect(api().getFacets()).rejects.toMatchObject({ status: 0 });
    });

    it('lets aborts through untouched so the router can ignore them', async () => {
      const abort = new DOMException('Aborted', 'AbortError');
      fetchStub.mockRejectedValue(abort);
      await expect(api().getFacets()).rejects.toBe(abort);
    });

    it('reports a 401 so the session ends', async () => {
      token = 'expired';
      fetchStub.mockResolvedValue(problem(401, { detail: 'Expired' }));
      await expect(api().me()).rejects.toMatchObject({ status: 401 });
      expect(onUnauthorized).toHaveBeenCalledOnce();
    });

    it('does not end the session when a login attempt fails', async () => {
      fetchStub.mockResolvedValue(problem(401, { code: 'INVALID_CREDENTIALS', detail: 'Nope' }));
      await expect(api().login({ email: 'a@b.test', password: 'x' })).rejects.toMatchObject({
        code: 'INVALID_CREDENTIALS',
      });
      expect(onUnauthorized).not.toHaveBeenCalled();
    });
  });
});
