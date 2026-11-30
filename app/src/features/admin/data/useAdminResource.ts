import { useFocusEffect } from 'expo-router';
import { useCallback, useState } from 'react';

import { useSession } from '@/features/acesso/data/SessionProvider';

export function useAdminResource<T>(path: string) {
  const { request } = useSession();
  const [data, setData] = useState<T | null>(null);
  const [status, setStatus] = useState<'loading' | 'error' | 'content'>('loading');
  const reload = useCallback(async () => {
    setStatus('loading');
    try {
      setData(await request<T>(path));
      setStatus('content');
    } catch {
      setStatus('error');
    }
  }, [path, request]);

  useFocusEffect(useCallback(() => { void reload(); }, [reload]));
  return { data, status, reload };
}
