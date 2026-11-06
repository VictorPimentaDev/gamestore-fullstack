import type { ProductQuery, ProductSort } from '../api/types';
import { parseMoneyToCents } from './money';

const SORTS: readonly ProductSort[] = ['newest', 'title', 'price_asc', 'price_desc'];
const PAGE_SIZE = 12;

/** Turns the catalog URL into an API query. Hand-edited values fall back to defaults. */
export function parseCatalogQuery(params: URLSearchParams): ProductQuery {
  const query: ProductQuery = { sort: 'newest', page: 0, size: PAGE_SIZE };

  const q = params.get('q')?.trim();
  if (q) query.q = q;
  const genre = params.get('genre');
  if (genre) query.genre = genre;
  const platform = params.get('platform');
  if (platform) query.platform = platform;

  const min = parseMoneyToCents(params.get('min') ?? '');
  if (min !== null) query.minPriceCents = min;
  const max = parseMoneyToCents(params.get('max') ?? '');
  if (max !== null) query.maxPriceCents = max;

  if (params.get('inStock') === 'true') query.inStock = true;

  const sort = SORTS.find((candidate) => candidate === params.get('sort'));
  if (sort) query.sort = sort;

  // The URL counts pages from 1, the API from 0.
  const page = Number(params.get('page'));
  if (Number.isInteger(page) && page > 1) query.page = page - 1;

  return query;
}

/** Copy of `params` with one value changed. Changing a filter returns to the first page. */
export function withParam(params: URLSearchParams, key: string, value: string): URLSearchParams {
  const next = new URLSearchParams(params);
  if (key !== 'page') next.delete('page');
  if (value) next.set(key, value);
  else next.delete(key);
  return next;
}
