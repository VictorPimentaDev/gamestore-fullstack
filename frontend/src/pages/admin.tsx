import { Form, Link, useLoaderData, useSearchParams } from 'react-router';
import type { AdminOrderSummary, Page, Product } from '../api/types';
import { centsToInput, formatMoney } from '../lib/money';
import { NEXT_STATUSES, ORDER_STATUSES, STATUS_LABEL } from '../lib/order-status';
import { ActionMessage, Empty, Field, Pagination, Submit } from '../ui';

function AdminNav() { return <nav className="tabs" aria-label="Admin navigation"><Link to="/admin">Games & inventory</Link><Link to="/admin/orders">Orders</Link><Link to="/admin/products/new">+ Add game</Link></nav>; }
export function AdminProducts() {
  const page = useLoaderData<Page<Product>>();
  const [params] = useSearchParams();
  return <section className="section"><p className="eyebrow">ADMIN / CATALOG</p><h1>Store desk</h1><AdminNav /><ActionMessage /><Form className="inline-form"><Field label="Find a game" name="q" defaultValue={params.get('q') ?? ''} /><button>Search</button></Form>
    {page.content.length ? <div className="table-scroll"><table><caption>Games and inventory, including inactive games</caption><thead><tr><th>Game</th><th>Price</th><th>Stock</th><th>Status</th><th>Manage</th></tr></thead><tbody>{page.content.map((p) => <tr key={p.id}><td>{p.title}</td><td>{formatMoney(p.priceCents, p.currency)}</td><td>{p.stock}</td><td>{p.active ? 'Active' : 'Inactive'}</td><td><Link to={`/admin/products/${p.id}`}>Edit <span className="sr-only">{p.title}</span></Link></td></tr>)}</tbody></table></div> : <Empty title="No matching games." />}<Pagination page={page} /></section>;
}
export function AdminProduct() {
  const p = useLoaderData<Product | null>();
  return <section className="section narrow"><p className="eyebrow">ADMIN / GAME EDITOR</p><h1>{p ? 'Edit game' : 'Add a new world.'}</h1><AdminNav /><ActionMessage /><p><Link to="." reloadDocument>Reload current version</Link> if another edit changed this game.</p><Form method="post" className="panel stack">
    <input type="hidden" name="version" value={p?.version ?? 0} /><Field label="Title" name="title" required defaultValue={p?.title} maxLength={120} /><Field label="Slug" name="slug" required pattern="[a-z0-9]+(-[a-z0-9]+)*" defaultValue={p?.slug} />
    <Field label="Summary" name="summary" required defaultValue={p?.summary} maxLength={300} /><label className="field">Description<textarea name="description" required rows={5} defaultValue={p?.description} /></label>
    <div className="field-pair"><Field label="Genre" name="genre" required defaultValue={p?.genre} /><Field label="Platform" name="platform" required defaultValue={p?.platform} /></div>
    <div className="field-pair"><Field label="Price (USD)" name="price" type="number" required min="0.50" max="999.99" step="0.01" defaultValue={p ? centsToInput(p.priceCents) : ''} /><Field label="Stock" name="stock" type="number" required min="0" step="1" defaultValue={p?.stock ?? 0} /></div>
    <Field label="Release date" name="releasedOn" type="date" required defaultValue={p?.releasedOn} /><Field label="Cover URL (optional)" name="coverUrl" defaultValue={p?.coverUrl ?? ''} placeholder="/covers/original.svg" />
    <label className="check"><input name="active" type="checkbox" defaultChecked={p?.active ?? true} />Available in catalog</label><Submit name="intent" value="save">Save game</Submit>
    {p?.active && <button className="secondary" name="intent" value="deactivate" formNoValidate>Deactivate game</button>}<small>Deactivation hides the game from the public catalog and preserves its order history.</small>
  </Form></section>;
}
export function AdminOrders() {
  const page = useLoaderData<Page<AdminOrderSummary>>();
  return <section className="section"><p className="eyebrow">ADMIN / ORDERS</p><h1>Order desk</h1><AdminNav /><ActionMessage /><Form className="inline-form"><label className="field">Status<select name="status"><option value="">All statuses</option>{ORDER_STATUSES.map((s) => <option value={s} key={s}>{STATUS_LABEL[s]}</option>)}</select></label><button>Filter</button></Form>
    {page.content.length ? <div className="order-list">{page.content.map((o) => <article className="order-row" key={`${o.id}-${o.status}`}><div><h2>{o.id}</h2><p>{o.email}</p><p>{formatMoney(o.totalCents, o.currency)} · {STATUS_LABEL[o.status]}</p></div>
      {NEXT_STATUSES[o.status].length > 0 && <Form method="post" className="inline-form"><input name="id" type="hidden" value={o.id} /><label className="field">New status for {o.id}<select name="status">{NEXT_STATUSES[o.status].map((s) => <option key={s} value={s}>{STATUS_LABEL[s]}</option>)}</select></label><Submit>Update status</Submit></Form>}</article>)}</div> : <Empty title="No orders here yet." />}<Pagination page={page} /></section>;
}
