import { useState } from 'react';
import { Alert } from 'react-native';

import { useSession } from '@/features/acesso/data/SessionProvider';
import { useAdminResource } from '@/features/admin/data/useAdminResource';
import { ApiError } from '@/shared/api/client';
import { Button, Card, Header, Screen, Text, TextField } from '@/shared/ui';

type Account = { id: number; name: string; email: string; role: 'BUYER' | 'ADMIN';
  blocked: boolean; blockedAt: string | null; blockedBy: string | null };

export default function AccountsScreen() {
  const { signOut, request } = useSession();
  const [query, setQuery] = useState('');
  const [filter, setFilter] = useState('');
  const [busy, setBusy] = useState<number | null>(null);
  const [message, setMessage] = useState('');
  const { data, status, reload } = useAdminResource<Account[]>(
    `/admin/users?query=${encodeURIComponent(filter)}`,
  );

  async function change(account: Account) {
    setBusy(account.id);
    setMessage('');
    try {
      await request(`/admin/users/${account.id}/${account.blocked ? 'unblock' : 'block'}`, { method: 'POST' });
      await reload();
    } catch (error) {
      setMessage(error instanceof ApiError ? error.message : 'Não foi possível alterar a conta.');
    } finally {
      setBusy(null);
    }
  }

  return (
    <Screen
      header={<Header title="Contas" subtitle="Administração" />}
      status={status === 'content' && !data?.length ? 'empty' : status}
      onRetry={reload}
      toolbar={<>
        <TextField label="Buscar por nome ou e-mail" value={query} onChangeText={setQuery} autoCapitalize="none"
          returnKeyType="search" onSubmitEditing={() => setFilter(query.trim())} />
        <Button label="Buscar" variant="secondary" onPress={() => setFilter(query.trim())} />
        <Button label="Sair da administração" variant="text" onPress={() => {
          void signOut().catch(() => setMessage('Não foi possível sair. Tente novamente.'));
        }} />
        {!!message && <Text accessibilityRole="alert">{message}</Text>}
      </>}
      empty={{
        icon: 'users',
        title: 'Nenhuma conta encontrada',
        description: 'Confira os termos da busca.',
      }}
    >
      {data?.map((account) => (
        <Card key={account.id} title={account.name} subtitle={account.email}>
          <Text color="textMuted">{account.role === 'ADMIN' ? 'Administrador' : account.blocked ? 'Bloqueada' : 'Ativa'}</Text>
          {account.blockedAt && <Text color="textMuted">
            {new Date(account.blockedAt).toLocaleString('pt-BR')}{account.blockedBy ? ` · ${account.blockedBy}` : ''}
          </Text>}
          {account.role === 'BUYER' && <Button
            label={account.blocked ? 'Reativar conta' : 'Bloquear conta'} variant="secondary"
            isLoading={busy === account.id} disabled={busy !== null}
            onPress={() => {
              if (account.blocked) void change(account);
              else Alert.alert('Bloquear conta?', 'A conta perderá acesso ao renovar a sessão.', [
                { text: 'Cancelar', style: 'cancel' },
                { text: 'Bloquear', style: 'destructive', onPress: () => { void change(account); } },
              ]);
            }}
          />}
        </Card>
      ))}
    </Screen>
  );
}
