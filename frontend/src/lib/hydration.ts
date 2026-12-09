import { useSyncExternalStore } from 'react';

const subscribe = () => () => {};

/**
 * False on the server and while React hydrates server-rendered HTML; true right after, and from the start in
 * pages rendered only in the browser. Anything read from browser storage (signed-in user in mock mode, language)
 * must wait for this, or the first browser render would differ from the server's HTML.
 */
export const useHydrated = () =>
  useSyncExternalStore(
    subscribe,
    () => true,
    () => false,
  );
