import { describe, expect, it } from 'vitest';
import { parseCatalogQuery, withParam } from './catalog-query';

const parse = (search: string) => parseCatalogQuery(new URLSearchParams(search));

describe('parseCatalogQuery', () => {
  it('uses defaults for an empty URL', () => {
    expect(parse('')).toEqual({ sort: 'newest', page: 0, size: 12 });
  });

  it('reads every filter and converts prices to cents', () => {
    expect(parse('q=moth&genre=Strategy&platform=Desktop&min=10&max=59.99&inStock=true&sort=price_asc&page=3')).toEqual({
      q: 'moth',
      genre: 'Strategy',
      platform: 'Desktop',
      minPriceCents: 1000,
      maxPriceCents: 5999,
      inStock: true,
      sort: 'price_asc',
      page: 2,
      size: 12,
    });
  });

  it('ignores hand-edited garbage instead of failing', () => {
    expect(parse('q=%20%20&min=abc&max=-4&sort=hax&page=-2&inStock=maybe')).toEqual({
      sort: 'newest',
      page: 0,
      size: 12,
    });
    expect(parse('page=1.5').page).toBe(0);
  });
});

describe('withParam', () => {
  it('sets a value and resets pagination', () => {
    const next = withParam(new URLSearchParams('q=a&page=4'), 'genre', 'Puzzle');
    expect(next.toString()).toBe('q=a&genre=Puzzle');
  });

  it('removes a param on empty value', () => {
    expect(withParam(new URLSearchParams('genre=Puzzle&q=a'), 'genre', '').toString()).toBe('q=a');
  });

  it('keeps other filters when only the page changes', () => {
    expect(withParam(new URLSearchParams('q=a'), 'page', '2').toString()).toBe('q=a&page=2');
  });
});
