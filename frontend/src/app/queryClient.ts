import { QueryClient } from '@tanstack/react-query';
import { ApiError } from '@/types';

export const makeQueryClient = () =>
  new QueryClient({
    defaultOptions: {
      queries: {
        staleTime: 30_000,
        refetchOnWindowFocus: false,
        // Retrying a 4xx never helps; retry network/5xx once.
        retry: (count, error) => !(error instanceof ApiError && error.status >= 400 && error.status < 500) && count < 1,
      },
    },
  });

/** The browser's cache. The server makes a fresh one per request (see Providers), so visitors never share data. */
export const queryClient = makeQueryClient();
