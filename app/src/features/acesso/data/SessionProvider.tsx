import { useNetworkState } from 'expo-network';
import * as SecureStore from 'expo-secure-store';
import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState, type ReactNode } from 'react';

import { ApiError, requestApi, type RequestApi } from '@/shared/api/client';

const SESSION_KEY = 'importaai.session';
const LOGOUT_KEY = 'importaai.pending-logout';

export type Profile = { id: number; name: string; email: string; role: 'BUYER' | 'ADMIN' };
export type Session = { user: Profile; accessToken: string; refreshToken: string; expiresIn: number };

type SessionContextValue = {
  loaded: boolean;
  session: Session | null;
  save: (session: Session) => Promise<void>;
  updateProfile: (profile: Profile) => Promise<void>;
  signOut: () => Promise<void>;
  request: RequestApi;
};

const SessionContext = createContext<SessionContextValue | null>(null);

export function SessionProvider({ children }: { children: ReactNode }) {
  const [loaded, setLoaded] = useState(false);
  const [session, setSession] = useState<Session | null>(null);
  const current = useRef<Session | null>(null);
  const refreshJob = useRef<Promise<Session> | null>(null);
  const flushing = useRef(false);
  const { isConnected } = useNetworkState();

  useEffect(() => {
    let mounted = true;
    async function restore() {
      try {
        const saved = await SecureStore.getItemAsync(SESSION_KEY);
        if (mounted && saved) {
          const value = JSON.parse(saved) as Session;
          current.current = value;
          setSession(value);
        }
      } catch {
        if (mounted) await SecureStore.deleteItemAsync(SESSION_KEY).catch(() => undefined);
      } finally {
        if (mounted) setLoaded(true);
      }
    }
    void restore();
    return () => { mounted = false; };
  }, []);

  const flushLogout = useCallback(async () => {
    if (flushing.current) return;
    flushing.current = true;
    try {
      const raw = await SecureStore.getItemAsync(LOGOUT_KEY);
      if (!raw) return;
      const pending = JSON.parse(raw) as string[];
      for (const refreshToken of pending) {
        await requestApi('/auth/logout', { method: 'POST', body: JSON.stringify({ refreshToken }) });
        const active = await SecureStore.getItemAsync(LOGOUT_KEY);
        const remaining = (active ? JSON.parse(active) as string[] : []).filter((token) => token !== refreshToken);
        await SecureStore.setItemAsync(LOGOUT_KEY, JSON.stringify(remaining));
      }
    } catch {
      // A próxima conexão completa a revogação.
    } finally {
      flushing.current = false;
    }
  }, []);

  useEffect(() => {
    if (isConnected) void flushLogout();
  }, [isConnected, flushLogout]);

  const save = useCallback(async (next: Session) => {
    if (!next.user?.id || !next.accessToken || !next.refreshToken) {
      throw new ApiError(0, 'UNAVAILABLE', 'A sessão devolvida é inválida.');
    }
    await SecureStore.setItemAsync(SESSION_KEY, JSON.stringify(next));
    current.current = next;
    setSession(next);
  }, []);

  const clear = useCallback(async () => {
    current.current = null;
    setSession(null);
    await SecureStore.deleteItemAsync(SESSION_KEY);
  }, []);

  const updateProfile = useCallback(async (profile: Profile) => {
    if (current.current) await save({ ...current.current, user: profile });
  }, [save]);

  const signOut = useCallback(async () => {
    const active = current.current;
    if (!active) return;
    const raw = await SecureStore.getItemAsync(LOGOUT_KEY);
    const pending = raw ? JSON.parse(raw) as string[] : [];
    await SecureStore.setItemAsync(LOGOUT_KEY, JSON.stringify([...new Set([...pending, active.refreshToken])]));
    await clear();
    void flushLogout();
  }, [clear, flushLogout]);

  const request = useCallback<RequestApi>(async (path, options) => {
    const active = current.current;
    if (!active) throw new ApiError(401, 'SESSION_EXPIRED', 'Entre novamente.');
    try {
      return await requestApi(path, options, active.accessToken);
    } catch (error) {
      if (!(error instanceof ApiError) || error.status !== 401) throw error;
    }
    if (current.current?.user.id !== active.user.id) {
      throw new ApiError(401, 'SESSION_EXPIRED', 'Entre novamente.');
    }
    if (active.refreshToken !== current.current.refreshToken) {
      return requestApi(path, options, current.current.accessToken);
    }
    if (!refreshJob.current) {
      refreshJob.current = requestApi<Session>('/auth/refresh', {
        method: 'POST',
        body: JSON.stringify({ refreshToken: active.refreshToken }),
      }).then(async (next) => {
        if (current.current?.refreshToken !== active.refreshToken) {
          throw new ApiError(401, 'SESSION_EXPIRED', 'Entre novamente.');
        }
        await save(next);
        return next;
      }).catch(async (error: unknown) => {
        if (error instanceof ApiError && error.status === 410 && current.current?.refreshToken === active.refreshToken) {
          await clear();
        }
        throw error;
      }).finally(() => { refreshJob.current = null; });
    }
    const renewed = await refreshJob.current;
    return requestApi(path, options, renewed.accessToken);
  }, [clear, save]);

  const value = useMemo(() => ({ loaded, session, save, updateProfile, signOut, request }),
    [loaded, session, save, updateProfile, signOut, request]);
  return <SessionContext value={value}>{children}</SessionContext>;
}

export function useSession(): SessionContextValue {
  const context = useContext(SessionContext);
  if (!context) throw new Error('A sessão precisa de um SessionProvider.');
  return context;
}
