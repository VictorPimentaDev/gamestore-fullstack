import { Form, Link, useLoaderData, useSearchParams } from 'react-router';
import type { Facets, Page, Product } from '../api/types';
import { formatMoney } from '../lib/money';
import { ActionMessage, Empty, Field, Pagination, Submit } from '../ui';

export function Cover({ product, large = false }: { product: Pick<Product, 'title' | 'slug' | 'genre' | 'coverUrl'>; large?: boolean }) {
  return <div className={`cover ${large ? 'large' : ''}`}>
    <img src={product.coverUrl ?? '/covers/fallback.svg'} alt="" loading={large ? 'eager' : 'lazy'} />
    <span className="cover-category">{product.genre}</span><span className="cover-title">{product.title}</span><span className="cover-mark" aria-hidden="true">CH / ORIGINAL SERIES</span>
  </div>;
}
export function Catalog() {
  const { page, facets } = useLoaderData<{ page: Page<Product>; facets: Facets }>();
  const [params] = useSearchParams();
  return <><section className="hero"><div><p className="eyebrow">THE INDEPENDENT PLAY SHELF / VOL. 01</p>
    <h1>Find your<br />next <em>elsewhere.</em></h1><p className="hero-copy">Strange little worlds. Big late-night adventures.<br />A collection for the curious player.</p>
    <a className="button" href="#catalog">Browse the collection <span>↘</span></a></div>
    <div className="hero-art" aria-label="Original geometric illustration of an orbital game world" role="img"><div className="orbit orbit-one" /><div className="orbit orbit-two" /><div className="planet" /><span className="orbit-cross">+</span><span className="art-caption">NEW WORLDS<br />WAIT INSIDE.</span><span className="art-coordinate">CH—026 / 01</span></div>
  </section><div className="ticker"><span>INDEPENDENT SPIRIT</span><span>✳</span><span>ORIGINAL WORLDS</span><span>✳</span><span>ONE MORE LEVEL</span><span>✳</span><span>PLAY SOMETHING DIFFERENT</span></div>
  <section id="catalog" className="section"><div className="section-title"><div><p className="eyebrow">PICK YOUR NEXT OBSESSION</p><h2>The collection<span className="small-count"> / {page.totalElements}</span></h2></div><span className="mono">CURATED, NEVER ORDINARY.</span></div>
    <Form role="search" className="filters" key={params.toString()}>
      <Field label="Search games" name="q" type="search" placeholder="A title, a world, an idea…" defaultValue={params.get('q') ?? ''} />
      <label className="field">Genre<select name="genre" defaultValue={params.get('genre') ?? ''}><option value="">All genres</option>{facets.genres.map((v) => <option key={v}>{v}</option>)}</select></label>
      <label className="field">Platform<select name="platform" defaultValue={params.get('platform') ?? ''}><option value="">All platforms</option>{facets.platforms.map((v) => <option key={v}>{v}</option>)}</select></label>
      <label className="field">Sort by<select name="sort" defaultValue={params.get('sort') ?? 'newest'}><option value="newest">Newest releases</option><option value="title">Title A–Z</option><option value="price_asc">Price: low to high</option><option value="price_desc">Price: high to low</option></select></label>
      <Field label="Min price ($)" name="min" type="number" min="0" step="0.01" defaultValue={params.get('min') ?? ''} />
      <Field label="Max price ($)" name="max" type="number" min="0" step="0.01" defaultValue={params.get('max') ?? ''} />
      <label className="check"><input type="checkbox" name="inStock" value="true" defaultChecked={params.get('inStock') === 'true'} />In stock only</label>
      <button>Search</button><Link to="/#catalog">Reset</Link>
    </Form>
    {page.content.length ? <div className="game-grid">{page.content.map((p) => <article className="game" key={p.id}>
      <Link to={`/games/${p.slug}`} className="game-art" aria-label={`View ${p.title}`}><Cover product={p} /></Link>
      <div className="game-meta"><span>{p.platform} / {p.genre}</span><span>{p.stock > 0 ? 'IN STOCK' : 'SOLD OUT'}</span></div>
      <div className="game-title"><h3><Link to={`/games/${p.slug}`}>{p.title}</Link></h3><strong>{formatMoney(p.priceCents, p.currency)}</strong></div><p>{p.summary}</p>
    </article>)}</div> : <Empty title="No games on this shelf."><p>Try a different search or clear your filters.</p></Empty>}
    <Pagination page={page} />
  </section></>;
}
export function ProductPage() {
  const p = useLoaderData<Product>();
  return <section className="section"><Link to="/">← Back to the collection</Link><div className="product-layout"><Cover product={p} large />
    <div className="product-info"><p className="eyebrow">{p.platform} / {p.genre}</p><h1>{p.title}</h1><p className="lead">{p.summary}</p><p>{p.description}</p>
      <div className="purchase"><strong className="price">{formatMoney(p.priceCents, p.currency)}</strong><p>{p.stock > 0 ? `${p.stock} available` : 'Currently sold out'}</p><ActionMessage />
      <Form method="post" action="/cart"><input type="hidden" name="id" value={p.id} /><input type="hidden" name="slug" value={p.slug} /><input type="hidden" name="intent" value="add" />
        {p.stock > 0 ? <Submit>Add to cart</Submit> : <button disabled>Sold out</button>}</Form><small>Test checkout only. No real purchase is made.</small></div>
      <dl className="specs"><div><dt>Platform</dt><dd>{p.platform}</dd></div><div><dt>Released</dt><dd>{p.releasedOn}</dd></div><div><dt>Genre</dt><dd>{p.genre}</dd></div></dl>
    </div></div></section>;
}
