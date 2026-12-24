import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { createBrowserRouter, RouterProvider } from 'react-router';
import '@fontsource-variable/anybody';
import '@fontsource-variable/atkinson-hyperlegible-next';
import '@fontsource-variable/martian-mono';
import './style.css';
import { Store } from './lib/store';
import { createRoutes } from './routes';

async function start() {
  const store = new Store(localStorage, sessionStorage);
  if (import.meta.env.VITE_STORE_MODE === 'demo') {
    store.signOut();
    const { createMockApi } = await import('./api/mock-api');
    const mock = createMockApi({ getToken: () => store.token, storage: null, latencyMs: 180 });
    store.api = mock; store.demo = true; store.simulatePayment = mock.simulatePayment.bind(mock);
  }
  const root = document.getElementById('root');
  if (!root) throw new Error('Root element is missing.');
  createRoot(root).render(<StrictMode><RouterProvider router={createBrowserRouter(createRoutes(store))} /></StrictMode>);
}
void start();
