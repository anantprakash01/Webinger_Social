import { I18nProvider } from '@/lib/i18n';
import { QueryClientProvider } from '@tanstack/react-query';
import { useState, type ReactNode } from 'react';
import { BrowserRouter } from 'react-router-dom';
import { Toaster } from '@/components/feedback';
import { AuthProvider, useAuth } from './AuthContext';
import { makeQueryClient, queryClient } from './queryClient';
import { AppRoutes } from './routes';

/** Shared by the server-rendered root (src/root.tsx) and <App /> (page-level tests). */
export function Providers({ children }: { children: ReactNode }) {
  // One cache per server render, so data never leaks between visitors; the browser keeps its single cache.
  const [client] = useState(() => (typeof window === 'undefined' ? makeQueryClient() : queryClient));
  return (
    <QueryClientProvider client={client}>
      <I18nProvider>
        <AuthProvider>{children}</AuthProvider>
      </I18nProvider>
    </QueryClientProvider>
  );
}

export function Gate() {
  const { ready } = useAuth();
  // http mode: wait for the refresh-cookie check so guards don't bounce a signed-in user to /login.
  if (!ready) return <div className="splash" aria-busy="true" aria-label="Loading" />;
  return <AppRoutes />;
}

/** The whole app rendered in the browser only, as before framework mode. Page-level tests render this. */
export function App() {
  return (
    <Providers>
      <BrowserRouter>
        <Gate />
        <Toaster />
      </BrowserRouter>
    </Providers>
  );
}
