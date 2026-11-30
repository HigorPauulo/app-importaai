import { useState } from 'react';

import { useSession } from '@/features/acesso/data/SessionProvider';
import { useAdminResource } from '@/features/admin/data/useAdminResource';
import { ApiError } from '@/shared/api/client';
import { toIsoDate } from '@/shared/date';
import { Button, Card, Chip, Header, Screen, Text, TextField } from '@/shared/ui';

type Rate = { currency: string; rateDate: string; rate: string; source: 'API' | 'MANUAL' };
type Tax = { id: number; validFrom: string; thresholdUsd: string; icmsRate: string };

const taxFields = [
  ['validFrom', 'Vigência (AAAA-MM-DD)'],
  ['thresholdUsd', 'Limite em dólares'],
  ['rateUpToThreshold', 'Alíquota até o limite (0 a 1)'],
  ['rateAboveThreshold', 'Alíquota acima do limite (0 a 1)'],
  ['deductionUsd', 'Dedução em dólares'],
  ['icmsRate', 'Alíquota de ICMS (0 a 1)'],
] as const;

export default function ExchangeRatesScreen() {
  const { request } = useSession();
  const rates = useAdminResource<Rate[]>('/admin/exchange-rates');
  const taxes = useAdminResource<Tax[]>('/admin/tax-parameters');
  const [tab, setTab] = useState<'rate' | 'tax'>('rate');
  const [currency, setCurrency] = useState('USD');
  const [date, setDate] = useState(() => toIsoDate(new Date()));
  const [rate, setRate] = useState('');
  const [tax, setTax] = useState<Record<string, string>>(() => ({ validFrom: toIsoDate(new Date()) }));
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState('');
  const source = tab === 'rate' ? rates : taxes;

  async function save() {
    setBusy(true);
    setMessage('');
    try {
      const body = tab === 'rate'
        ? { currency: currency.trim().toUpperCase(), rateDate: date.trim(), rate: rate.trim().replace(',', '.') }
        : Object.fromEntries(Object.entries(tax).map(([key, value]) => [key, value.trim().replace(',', '.')]));
      await request(tab === 'rate' ? '/admin/exchange-rates' : '/admin/tax-parameters', {
        method: 'POST', body: JSON.stringify(body),
      });
      await source.reload();
      setMessage(tab === 'rate' ? 'Cotação salva.' : 'Parâmetros publicados.');
    } catch (error) {
      setMessage(error instanceof ApiError ? error.message : 'Não foi possível salvar.');
    } finally {
      setBusy(false);
    }
  }

  return (
    <Screen
      header={<Header title="Câmbio e impostos" />}
      status={source.status}
      onRetry={source.reload}
      empty={{
        icon: 'dollar',
        title: 'Nenhum registro ainda',
        description: 'Cadastre os primeiros dados para sincronizar com os compradores.',
      }}
    >
      <Chip label="Cotações" isActive={tab === 'rate'} onPress={() => { setTab('rate'); setMessage(''); }} />
      <Chip label="Parâmetros fiscais" isActive={tab === 'tax'} onPress={() => { setTab('tax'); setMessage(''); }} />
      <Card title={tab === 'rate' ? 'Cotação manual' : 'Publicar parâmetros'}>
        {tab === 'rate' ? <>
          <TextField label="Moeda (USD, CNY ou EUR)" autoCapitalize="characters" value={currency} onChangeText={setCurrency} />
          <TextField label="Data da cotação (AAAA-MM-DD)" value={date} onChangeText={setDate} />
          <TextField label="Valor em reais por unidade" keyboardType="decimal-pad" value={rate} onChangeText={setRate} />
        </> : taxFields.map(([key, label]) => (
          <TextField key={key} label={label} value={tax[key] ?? ''}
            keyboardType={key === 'validFrom' ? 'default' : 'decimal-pad'}
            onChangeText={(value) => setTax((current) => ({ ...current, [key]: value }))} />
        ))}
        <Button label={tab === 'rate' ? 'Salvar cotação' : 'Publicar versão'} isLoading={busy} onPress={() => { void save(); }} />
        {!!message && <Text accessibilityRole="alert">{message}</Text>}
      </Card>
      {tab === 'rate' ? rates.data?.slice(0, 18).map((item) => (
        <Card key={`${item.currency}-${item.rateDate}-${item.source}`} title={`${item.currency} · R$ ${item.rate.replace('.', ',')}`}>
          <Text color="textMuted">{item.rateDate} · {item.source === 'MANUAL' ? 'Manual' : 'Automática'}</Text>
        </Card>
      )) : taxes.data?.map((item) => (
        <Card key={item.id} title={`Vigência ${item.validFrom}`}>
          <Text color="textMuted">Limite US$ {item.thresholdUsd} · ICMS {Number(item.icmsRate) * 100}%</Text>
        </Card>
      ))}
    </Screen>
  );
}
