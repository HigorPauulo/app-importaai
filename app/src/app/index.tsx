import { Redirect } from 'expo-router';

import { useSession } from '@/features/acesso/data/SessionProvider';

export default function Index() {
  const { loaded, session } = useSession();
  if (!loaded) return null;
  if (!session) return <Redirect href="/entrar" />;
  return <Redirect href={session.user.role === 'ADMIN' ? '/contas' : '/compras'} />;
}
