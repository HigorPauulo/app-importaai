import { useAdminResource } from '@/features/admin/data/useAdminResource';
import { Button, Card, Header, Screen, Text } from '@/shared/ui';

type IntegrationRun = { integration: 'TRACKING' | 'EXCHANGE_RATE'; source: string; status: string; startedAt: string;
  itemsChecked: number; itemsImported: number; failures: number; errorSummary: string | null };
type Health = { runs: IntegrationRun[]; staleTrackingCount: number };

const labels: Record<string, string> = { SUCCESS: 'Concluída', PARTIAL: 'Parcial', FAILED: 'Falhou', RUNNING: 'Em execução' };

export default function IntegrationScreen() {
  const { data, status, reload } = useAdminResource<Health>('/admin/integration-health');
  return (
    <Screen
      header={<Header title="Integração" subtitle="Fonte de rastreio e cotação" />}
      status={status}
      onRetry={reload}
      empty={{
        icon: 'activity',
        title: 'Nenhuma execução ainda',
        description: 'As execuções das rotinas de rastreio e cotação aparecem aqui assim que rodarem.',
      }}
    >
      <Card title="Rastreio sem consulta recente">
        <Text>{data?.staleTrackingCount ?? 0} compras em andamento</Text>
        <Button label="Atualizar" variant="text" onPress={reload} />
      </Card>
      {data?.runs.length === 0 && <Text color="textMuted">Nenhuma rotina executada ainda.</Text>}
      {data?.runs.map((run) => (
        <Card key={`${run.integration}-${run.startedAt}`}
          title={run.integration === 'TRACKING' ? 'Rastreio' : 'Cotação'}
          subtitle={`${run.source} · ${new Date(run.startedAt).toLocaleString('pt-BR')}`} aside={labels[run.status]}>
          <Text>{run.itemsChecked} consultados · {run.itemsImported} importados · {run.failures} falhas</Text>
          {run.errorSummary && <Text color="textMuted">{run.errorSummary}</Text>}
        </Card>
      ))}
    </Screen>
  );
}
