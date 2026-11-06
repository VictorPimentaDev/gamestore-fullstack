import { useEffect } from 'react';
import { Form, Link, useLoaderData, useSearchParams, useRevalidator } from 'react-router';
import type { Cart, Order, OrderSummary, Page } from '../api/types';
import { formatMoney } from '../lib/money';
import { checkoutTarget } from '../lib/store';
import { STATUS_LABEL } from '../lib/order-status';
import { ActionMessage, Empty, Field, Pagination, Submit, useStore } from '../ui';

export function AuthPage({ register = false }: { register?: boolean }) {
  const store = useStore();
  return <section className="auth-layout section"><div className="auth-story"><p className="eyebrow">YOUR NEXT CHAPTER</p><h1>{register ? 'Make yourself at home.' : 'Welcome back'}</h1><p>Your shelf, your orders, your next adventure.</p><div className="giant-star" aria-hidden="true">✳</div></div>
    <div className="panel"><h2>{register ? 'Create an account' : 'Sign in'}</h2><ActionMessage /><Form method="post" className="stack">
      {register && <Field label="Name" name="name" required autoComplete="name" maxLength={100} />}
      <Field label="Email" name="email" type="email" required autoComplete="email" maxLength={254} />
      <Field label="Password" name="password" type="password" required minLength={register ? 10 : undefined} autoComplete={register ? 'new-password' : 'current-password'} maxLength={72} />
      <Submit>{register ? 'Create account' : 'Sign in'}</Submit></Form>
      <p>{register ? <Link to="/login">Already a member? Sign in</Link> : <Link to="/register">New here? Create an account</Link>}</p>
      {store.demo && <aside className="notice"><strong>Local demo accounts</strong><p>customer@carthouse.test<br />admin@carthouse.test</p><p>Password for both: <code>carthouse-demo</code></p><small>Use invented information only. Demo state resets when you reload.</small></aside>}
    </div></section>;
}
export function CartPage() {
  const cart = useLoaderData<Cart>();
  const store = useStore();
  const [params] = useSearchParams();
  return <section className="section"><p className="eyebrow">YOUR NEXT ADVENTURES</p><h1>Your cart</h1><ActionMessage />
    {params.get('checkout') === 'cancelled' && <p className="notice">Checkout was cancelled. Check your orders before starting again.</p>}
    {store.user && store.hasGuest() && <div className="notice"><p>Some guest items could not be synced. They are still saved on this browser.</p><Form method="post"><Submit name="intent" value="merge">Retry guest sync</Submit> <Submit name="intent" value="discard">Discard saved guest items</Submit></Form></div>}
    {cart.items.length ? <div className="cart-layout"><div>{cart.items.map((item) => <article className="cart-line" key={item.productId}>
      <div><Link to={`/games/${item.slug}`}><h2>{item.title}</h2></Link><p>{formatMoney(item.unitPriceCents, cart.currency)} each</p>
        {item.quantity > item.availableStock && <p className="error">Only {item.availableStock} available. Update or remove this item.</p>}</div>
      <Form method="post" className="quantity-form"><input type="hidden" name="id" value={item.productId} /><input type="hidden" name="slug" value={item.slug} />
        <Field label={`Quantity for ${item.title}`} aria-label={`Quantity for ${item.title}`} name="quantity" type="number" min="1" max={Math.max(1, Math.min(20, item.availableStock))} required defaultValue={item.quantity} key={item.quantity} />
        <Submit name="intent" value="update">Update</Submit><button name="intent" value="remove" className="text-button" formNoValidate>Remove</button></Form><strong>{formatMoney(item.lineTotalCents, cart.currency)}</strong>
    </article>)}</div><aside className="panel summary"><p className="eyebrow">THE TALLY</p><h2>Order summary</h2><div className="total"><span>Subtotal</span><strong>{formatMoney(cart.subtotalCents, cart.currency)}</strong></div><p>Final prices and inventory are checked by the store at checkout.</p>
      {store.user ? <Link className="button" to="/checkout">Continue to test checkout</Link> : <Link className="button" to="/login">Sign in to checkout</Link>}<small>Test mode · No real payments</small></aside></div> : <Empty title="Your next adventure is still out there."><p>Add a game to start your collection.</p></Empty>}
  </section>;
}
export function CheckoutPage() {
  const cart = useLoaderData<Cart>();
  const store = useStore();
  return <section className="section narrow"><p className="eyebrow">TEST MODE / CHECKOUT</p><h1>One step closer.</h1><p>No card details are collected here. {store.demo ? 'This demo simulates payment locally.' : 'The next step opens Stripe test checkout.'}</p>
    <ActionMessage /><p><Link to="/cart">← Review cart or resolve a stock / price change</Link></p><Form method="post" className="panel stack">
      <input type="hidden" name="expectedTotalCents" value={cart.subtotalCents} /><Field label="Full name" name="customerName" required autoComplete="name" defaultValue={store.user?.name} maxLength={100} />
      <Field label="Email" name="email" type="email" required autoComplete="email" defaultValue={store.user?.email} />
      <Field label="Street address" name="line1" required autoComplete="address-line1" maxLength={200} />
      <div className="field-pair"><Field label="City" name="city" required autoComplete="address-level2" maxLength={100} /><Field label="State / region" name="region" required autoComplete="address-level1" maxLength={100} /></div>
      <div className="field-pair"><Field label="Postal code" name="postalCode" required autoComplete="postal-code" maxLength={20} /><Field label="Country code" name="country" required autoComplete="country" pattern="[A-Za-z]{2}" placeholder="US" maxLength={2} /></div>
      <div className="total"><span>Current subtotal</span><strong>{formatMoney(cart.subtotalCents, cart.currency)}</strong></div><Submit>Create test order</Submit><small>If a connection fails, retry with the same details to avoid a duplicate order.</small>
    </Form></section>;
}
export function OrderList() {
  const page = useLoaderData<Page<OrderSummary>>();
  return <section className="section"><p className="eyebrow">YOUR PLAY HISTORY</p><h1>Your orders</h1>{page.content.length ? <div className="order-list">{page.content.map((order) => <Link className="order-row" key={order.id} to={`/orders/${order.id}`}><div><strong>{order.id}</strong><p>{new Date(order.createdAt).toLocaleDateString()} · {order.itemCount} items</p></div><span className="badge">{STATUS_LABEL[order.status]}</span><strong>{formatMoney(order.totalCents, order.currency)} →</strong></Link>)}</div> : <Empty title="A fresh page."><p>Your orders will appear here after checkout.</p></Empty>}<Pagination page={page} /></section>;
}
export function OrderDetail() {
  const order = useLoaderData<Order>();
  const store = useStore();
  const { revalidate } = useRevalidator();
  useEffect(() => {
    if (order.status !== 'PENDING_PAYMENT') return;
    let count = 0;
    const timer = setInterval(() => { if (++count <= 5) void revalidate(); else clearInterval(timer); }, 3000);
    return () => clearInterval(timer);
  }, [order.id, order.status, revalidate]);
  let resume: string | undefined;
  try { if (order.checkoutUrl) resume = checkoutTarget(order.checkoutUrl, window.location.origin); } catch { /* Unsafe links are never rendered. */ }

  return <section className="section narrow"><Link to="/orders">← All orders</Link><p className="eyebrow">TEST ORDER / {order.id}</p><h1>Your adventure, on record.</h1><span className="badge">{STATUS_LABEL[order.status]}</span>
    <p>{resume && (store.demo ? <Link className="button" to={new URL(resume).pathname}>Resume test checkout</Link> : <a className="button" href={resume}>Resume test checkout</a>)}</p><p>Payment status comes from the store. Returning from checkout does not confirm payment.</p><Form method="get"><Submit>Refresh status</Submit></Form>
    <div className="panel">{order.items.map((item) => <div className="total" key={item.productId}><span>{item.title} × {item.quantity}</span><strong>{formatMoney(item.lineTotalCents, order.currency)}</strong></div>)}<div className="total"><strong>Total</strong><strong>{formatMoney(order.totalCents, order.currency)}</strong></div></div><p>For {order.customerName} · {order.email}</p><Link to="/">Keep exploring →</Link></section>;
}
export function TestPayment() {
  return <section className="section narrow"><p className="eyebrow">LOCAL SIMULATION</p><h1>Test the next chapter.</h1><p>No payment service is called. Choose an outcome for this demo order.</p><ActionMessage /><Form method="post" className="panel stack"><Submit name="outcome" value="PAID">Simulate success</Submit><Submit name="outcome" value="PAYMENT_FAILED">Simulate failure</Submit><Submit name="outcome" value="CANCELLED">Cancel test order</Submit></Form><Link to="/orders">Leave pending and view orders</Link></section>;
}
