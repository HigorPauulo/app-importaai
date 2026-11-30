import { useNetworkState } from 'expo-network';
import { addDatabaseChangeListener, useSQLiteContext } from 'expo-sqlite';
import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { AppState } from 'react-native';

import { useSession } from '@/features/acesso/data/SessionProvider';

import { synchronize, syncStatus } from './syncRepository';

type SyncState = { version: number; lastSuccess: string | null; running: boolean; error: boolean };
type SyncContextValue = SyncState & { run: () => Promise<void>; offline: boolean; stop: () => Promise<void> };
const initial: SyncState = { version: 0, lastSuccess: null, running: false, error: false };
const SyncContext = createContext<SyncContextValue>({ ...initial, offline: false, run: async () => {}, stop: async () => {} });
const watched = new Set(['stores', 'purchases', 'product_groups', 'offers', 'notifications']);

export function SyncProvider({ owner, children }: { owner: number; children: ReactNode }) {
  const db = useSQLiteContext();
  const { request } = useSession();
  const { isConnected, isInternetReachable } = useNetworkState();
  const offline = isConnected === false || isInternetReachable === false;
  const [state, setState] = useState(initial);
  const inFlight = useRef<Promise<void> | null>(null);
  const stopped = useRef(false);
  const retry = useRef(0);

  const run = useCallback(async () => {
    if (stopped.current || offline) return;
    if (inFlight.current) return inFlight.current;
    setState((current) => ({ ...current, running: true, error: false }));
    inFlight.current = synchronize(db, request, owner).then((lastSuccess) => {
      retry.current = 0;
      setState((current) => ({ version: current.version + 1, lastSuccess, running: false, error: false }));
    }).catch(() => {
      retry.current += 1;
      setState((current) => ({ ...current, running: false, error: true }));
    }).finally(() => { inFlight.current = null; });
    return inFlight.current;
  }, [db, offline, owner, request]);

  const stop = useCallback(async () => {
    stopped.current = true;
    await inFlight.current;
  }, []);

  useEffect(() => {
    let mounted = true;
    void syncStatus(db).then((status) => {
      if (mounted && status) {
        setState((current) => ({ ...current, lastSuccess: current.lastSuccess ?? status.last_success_at }));
      }
    }).catch(() => undefined);
    return () => { mounted = false; };
  }, [db]);

  useEffect(() => {
    void run();
    const interval = setInterval(() => { void run(); }, 15 * 60_000);
    const foreground = AppState.addEventListener('change', (value) => {
      if (value === 'active') void run();
    });
    let debounce: ReturnType<typeof setTimeout> | undefined;
    const changes = addDatabaseChangeListener(({ tableName }) => {
      if (!watched.has(tableName) || inFlight.current) return;
      clearTimeout(debounce);
      debounce = setTimeout(() => { void run(); }, 2000);
    });
    return () => {
      clearTimeout(debounce);
      clearInterval(interval);
      foreground.remove();
      changes.remove();
    };
  }, [run]);

  useEffect(() => {
    if (!state.error || offline) return;
    const delay = Math.min(900_000, 30_000 * 2 ** Math.min(5, retry.current - 1));
    const timer = setTimeout(() => { void run(); }, delay);
    return () => clearTimeout(timer);
  }, [offline, run, state.error]);

  const context = useMemo(() => ({ ...state, run, offline, stop }), [state, run, offline, stop]);
  return <SyncContext value={context}>{children}</SyncContext>;
}

export function useSync(): SyncContextValue {
  return useContext(SyncContext);
}
