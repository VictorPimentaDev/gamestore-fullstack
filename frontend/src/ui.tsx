import { createContext, useContext, useEffect, useRef } from 'react';
import type { InputHTMLAttributes, ReactNode } from 'react';
import { Form, Link, NavLink, Outlet, useActionData, useLocation, useNavigation, useRouteError, useSearchParams } from 'react-router';
import { ApiError } from './api/errors';
import type { Page } from './api/types';
import type { Store } from './lib/store';
import { withParam } from './lib/catalog-query';

export const StoreContext = createContext<Store | null>(null);
export function useStore() {
  const store = useContext(StoreContext);
  if (!store) throw new Error('Store is missing.');
  return store;
}
export interface ActionError { error: string; fields?: Record<string, string> }
export function ActionMessage() {
  const result = useActionData<ActionError | undefined>();
  return result?.error ? <div role="alert" className="notice error"><strong>{result.error}</strong>
    {result.fields && <ul>{Object.entries(result.fields).map(([field, text]) => <li key={field}>{field}: {text}</li>)}</ul>}</div> : null;
}
export function Field({ label, ...props }: InputHTMLAttributes<HTMLInputElement> & { label: string; name: string }) {
  return <label className="field">{label}<input {...props} /></label>;
}
export function Submit({ children, ...props }: { children: ReactNode; name?: string; value?: string }) {
  const busy = useNavigation().state !== 'idle';
  return <button {...props} disabled={busy} type="submit">{busy ? 'Please wait…' : children}</button>;
}
export function Empty({ title, children }: { title: string; children?: ReactNode }) {
  return <div className="empty"><span aria-hidden="true">◇</span><h2>{title}</h2>{children}<Link to="/">Explore the catalog →</Link></div>;
}
export function Pagination({ page }: { page: Pick<Page<unknown>, 'page' | 'totalPages'> }) {
  const [params] = useSearchParams();
  if (page.totalPages < 2) return null;
  return <nav aria-label="Pagination" className="pagination">
    {page.page > 0 && <Link to={`?${withParam(params, 'page', String(page.page))}`}>← Previous</Link>}
    <span>Page {page.page + 1} of {page.totalPages}</span>
    {page.page + 1 < page.totalPages && <Link to={`?${withParam(params, 'page', String(page.page + 2))}`}>Next →</Link>}
  </nav>;
}
export function RouteError() {
  const error = useRouteError();
  const title = error instanceof ApiError && error.status === 403 ? 'This desk is for admins.' : 'We could not open this page.';
  return <section className="empty" role="alert"><h1>{title}</h1><p>{error instanceof Error ? error.message : 'The page may be unavailable.'}</p>
    <button onClick={() => window.location.reload()}>Try again</button> <Link to="/">Back to catalog</Link> <Link to="/login">Sign in</Link></section>;
}
export function Shell() {
  const store = useStore();
  const nav = useNavigation();
  const location = useLocation();
  const main = useRef<HTMLElement>(null);
  useEffect(() => { main.current?.focus({ preventScroll: true }); window.scrollTo(0, 0); }, [location.pathname]);
  return <><a className="skip" href="#main">Skip to content</a>
    <div className="test-strip" role="region" aria-label="Checkout mode"><span className="dot" />TEST MODE · {store.demo ? 'LOCAL DEMO / NO PAYMENTS' : 'TEST / SERVER MOCK CHECKOUT ONLY'}</div>
    <header className="header"><Link className="brand" to="/" aria-label="Carthouse home"><span aria-hidden="true">▦</span> CARTHOUSE<span className="brand-period">✳</span></Link>
      <nav aria-label="Main navigation"><NavLink to="/" end>Discover</NavLink><NavLink to="/orders">Orders</NavLink>
        {store.user?.roles.includes('ADMIN') && <NavLink to="/admin">Admin</NavLink>}
        <NavLink to="/cart">Cart ↗</NavLink>
        {store.user ? <Form action="/logout" method="post"><button className="text-button">Sign out</button></Form> : <NavLink to="/login">Sign in</NavLink>}
      </nav>
    </header>
    <div className="loading" role="status" aria-live="polite">{nav.state !== 'idle' ? 'Loading the store…' : ''}</div>
    <main id="main" ref={main} tabIndex={-1}><Outlet /></main>
    <footer><Link className="brand" to="/">CARTHOUSE</Link><p>Good games. Curious worlds.<br />An original game store demo.</p><span className="mono">BUILT FOR PLAY / TEST MODE</span></footer>
  </>;
}
