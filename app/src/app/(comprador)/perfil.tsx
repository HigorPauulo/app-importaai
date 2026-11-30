import { router, useFocusEffect } from 'expo-router';
import { useSQLiteContext } from 'expo-sqlite';
import { useCallback, useState } from 'react';
import { Alert, Platform, View } from 'react-native';

import { useSession, type Profile } from '@/features/acesso/data/SessionProvider';
import { cancelTaxReminders, enableTaxReminders, reconcileTaxReminders } from '@/features/alertas/data/taxReminders';
import { ApiError } from '@/shared/api/client';
import { useSync } from '@/shared/sync/SyncProvider';
import { listSyncIssues, resolveSyncIssue, type SyncIssue } from '@/shared/sync/syncRepository';
import { Button, Card, Header, Screen, Text, TextField } from '@/shared/ui';

const issueLabel: Record<string, string> = {
  SYNC_CONFLICT: 'Alterado em outro aparelho.',
  STORE_NAME_TAKEN: 'Uma loja com este nome já existe.',
  TRACKING_CODE_DUPLICATED: 'Já existe uma compra com este código.',
  DEPENDENCY_REJECTED: 'O cadastro associado está indisponível. Confira os vínculos.',
  NOT_FOUND: 'Este cadastro foi removido de outro aparelho.',
  PURCHASE_CONCLUDED: 'A compra foi concluída e tem campos protegidos.',
};

export default function ProfileRoute() {
  const { session, request, updateProfile, signOut } = useSession();
  const sync = useSync();
  const db = useSQLiteContext();
  const [name, setName] = useState(session?.user.name ?? '');
  const [email, setEmail] = useState(session?.user.email ?? '');
  const [issues, setIssues] = useState<SyncIssue[]>([]);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState('');
  const reloadIssues = useCallback(async () => { setIssues(await listSyncIssues(db)); }, [db]);

  useFocusEffect(useCallback(() => {
    if (sync.version >= 0) void reloadIssues().catch(() => setIssues([]));
  }, [reloadIssues, sync.version]));

  async function action(work: () => Promise<void>) {
    setBusy(true);
    setMessage('');
    try {
      await work();
    } catch (error) {
      setMessage(error instanceof ApiError ? error.message : 'Não foi possível concluir. Tente novamente.');
    } finally {
      setBusy(false);
    }
  }

  async function leave(deleteAccount: boolean) {
    if (!session) return;
    if (deleteAccount) await request('/me', { method: 'DELETE' });
    await sync.stop();
    if (Platform.OS !== 'web') await cancelTaxReminders(session.user.id).catch(() => undefined);
    await db.withExclusiveTransactionAsync((txn) => txn.execAsync(`
      delete from notifications;
      delete from offers;
      delete from purchases;
      delete from product_groups;
      delete from stores;
      delete from exchange_rates;
      delete from tax_parameters;
      delete from sync_state;
    `));
    await signOut();
  }

  return (
    <Screen header={<Header title="Perfil" />} status="content"
      empty={{ icon: 'users', title: 'Perfil indisponível', description: 'Entre novamente para ver seu perfil.' }}>
      <Button label="Voltar para compras" variant="text" onPress={() => router.replace('/compras')} />
      <View style={{ gap: 12 }}>
        <TextField label="Nome" value={name} onChangeText={setName} autoComplete="name" />
        <TextField label="E-mail" value={email} onChangeText={setEmail} autoCapitalize="none" keyboardType="email-address" />
        <Button label="Salvar perfil" isLoading={busy} onPress={() => { void action(async () => {
          const profile = await request<Profile>('/me', { method: 'PATCH', body: JSON.stringify({ name: name.trim(), email: email.trim() }) });
          await updateProfile(profile);
          setMessage('Perfil atualizado.');
        }); }} />
      </View>
      <Button label="Minhas lojas" variant="secondary" onPress={() => router.push('/lojas')} />
      <Card>
        <Text variant="body16Medium">Sincronização</Text>
        <Text color="textMuted">{sync.offline ? 'Sem conexão. As alterações ficam no aparelho.' : sync.error
          ? 'Não foi possível conectar à API.' : sync.lastSuccess
            ? `Última sincronização em ${new Date(sync.lastSuccess).toLocaleString('pt-BR')}`
            : 'Aguardando a primeira sincronização.'}</Text>
        <Button label="Sincronizar agora" variant="text" disabled={sync.offline} isLoading={sync.running}
          onPress={() => { void sync.run(); }} />
      </Card>
      {issues.map((issue) => (
        <Card key={`${issue.entity}-${issue.id}`}>
          <Text variant="body16Medium">{issue.label} · {issue.name}</Text>
          <Text color="textMuted">{issueLabel[issue.code] ?? 'A API recusou esta alteração. Confira os dados.'}</Text>
          {issue.canResolve && (
            <>
              <Button label="Manter minha edição" variant="text" onPress={() => { void action(async () => {
                await resolveSyncIssue(db, issue, true);
                await reloadIssues();
                await sync.run();
              }); }} />
              <Button label="Usar dados do servidor" variant="text" onPress={() => { void action(async () => {
                await resolveSyncIssue(db, issue, false);
                await reloadIssues();
              }); }} />
            </>
          )}
        </Card>
      ))}
      <Button label="Ativar lembretes de taxa" variant="secondary" onPress={() => { void action(async () => {
        if (!session || !(await enableTaxReminders())) {
          setMessage('Permita notificações nas configurações do aparelho.');
          return;
        }
        await reconcileTaxReminders(db, session.user.id);
        setMessage('Lembretes ativados.');
      }); }} />
      <Button label="Sair da conta" variant="secondary" disabled={busy} onPress={() => {
        Alert.alert('Sair da conta?', 'As alterações ainda pendentes serão removidas deste aparelho.', [
          { text: 'Cancelar', style: 'cancel' },
          { text: 'Sair', onPress: () => { void action(() => leave(false)); } },
        ]);
      }} />
      <Button label="Excluir conta" variant="text" disabled={busy} onPress={() => {
        Alert.alert('Excluir conta?', 'Seu acervo e suas sessões serão apagados.', [
          { text: 'Cancelar', style: 'cancel' },
          { text: 'Excluir', style: 'destructive', onPress: () => { void action(() => leave(true)); } },
        ]);
      }} />
      {!!message && <Text accessibilityRole="alert">{message}</Text>}
    </Screen>
  );
}
