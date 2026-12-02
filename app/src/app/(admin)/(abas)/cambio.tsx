import { useState } from 'react';
import { StyleSheet, View } from 'react-native';

import { useSession } from '@/features/acesso/data/SessionProvider';
import { useAdminResource } from '@/features/admin/data/useAdminResource';
import { findLatestRate, type ExchangeRate } from '@/features/referencia/domain/currencyConverter';
import { findTaxParameters, type TaxParameters } from '@/features/referencia/domain/taxParameters';
import { ApiError } from '@/shared/api/client';
import { toIsoDate } from '@/shared/date';
import { Button, Card, Header, Screen, Text, TextField, colors, radius } from '@/shared/ui';

type Tax = TaxParameters & { id: number };

const taxFields = [
  ['validFrom', 'Vigência (AAAA-MM-DD)'],
  ['thresholdUsd', 'Limite em dólares'],
  ['rateUpToThreshold', 'Alíquota até o limite (0 a 1)'],
  ['rateAboveThreshold', 'Alíquota acima do limite (0 a 1)'],
  ['deductionUsd', 'Dedução em dólares'],
  ['icmsRate', 'ICMS da UF de destino (0 a 1)'],
] as const;

const remessaConforme = { thresholdUsd: '50', rateUpToThreshold: '0', rateAboveThreshold: '0.60', deductionUsd: '30' };
const percent = (rate: string) => `${Number((Number(rate) * 100).toFixed(2)).toLocaleString('pt-BR')}%`;

export default function ExchangeRatesScreen() {
  const { request } = useSession();
  const rates = useAdminResource<ExchangeRate[]>('/admin/exchange-rates');
  const taxes = useAdminResource<Tax[]>('/admin/tax-parameters');
  const [form, setForm] = useState<'rate' | 'tax' | null>(null);
  const [currency, setCurrency] = useState('USD');
  const [date, setDate] = useState(() => toIsoDate(new Date()));
  const [rate, setRate] = useState('');
  const [tax, setTax] = useState<Record<string, string>>(() => ({ validFrom: toIsoDate(new Date()) }));
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState('');
  const today = toIsoDate(new Date());
  const activeTax = findTaxParameters(taxes.data ?? [], today);
  const latestRates = ['USD', 'CNY', 'EUR'].map((code) => findLatestRate(rates.data ?? [], code, today))
    .filter((item) => item !== null);
  const scheduledTaxes = taxes.data?.filter((item) => item.validFrom > today) ?? [];
  const status = rates.status === 'loading' && taxes.status === 'loading' ? 'loading' : 'content';

  async function save(kind: 'rate' | 'tax') {
    setBusy(true);
    setMessage('');
    try {
      const body = kind === 'rate'
        ? { currency: currency.trim().toUpperCase(), rateDate: date.trim(), rate: rate.trim().replace(',', '.') }
        : Object.fromEntries(Object.entries(tax).map(([key, value]) => [key, value.trim().replace(',', '.')]));
      await request(kind === 'rate' ? '/admin/exchange-rates' : '/admin/tax-parameters', {
        method: 'POST', body: JSON.stringify(body),
      });
      await (kind === 'rate' ? rates : taxes).reload();
      setForm(null);
      setMessage(kind === 'rate' ? 'Cotação salva.' : 'Parâmetros publicados.');
    } catch (error) {
      setMessage(error instanceof ApiError ? error.message : 'Não foi possível salvar.');
    } finally {
      setBusy(false);
    }
  }

  return (
    <Screen
      header={<Header title="Câmbio e impostos" subtitle="Base de todas as simulações" />}
      status={status}
      empty={{
        icon: 'dollar',
        title: 'Nenhum registro ainda',
        description: 'Cadastre os primeiros dados para sincronizar com os compradores.',
      }}
    >
      {!!message && form === null && <Text accessibilityRole="alert">{message}</Text>}
      <Card title="Cotações mais recentes" aside="em reais" isCompact>
        {latestRates.map((item) => (
          <View key={item.currency} style={styles.rateRow}>
            <Text variant="caption12Bold" style={styles.currency}>{item.currency}</Text>
            <View style={styles.rateValue}>
              <Text variant="body16Medium">R$ {item.rate.replace('.', ',')}</Text>
              <Text variant="caption12" color="textMuted">{item.rateDate}</Text>
            </View>
            <Text variant="caption11Bold" color={item.source === 'MANUAL' ? 'warningDark' : 'primaryDark'}>
              {item.source === 'MANUAL' ? 'MANUAL' : 'API'}
            </Text>
          </View>
        ))}
        {rates.status === 'error' && <Button label="Recarregar cotações" variant="text" onPress={rates.reload} />}
        {rates.status === 'content' && latestRates.length === 0 && <Text color="textMuted">Nenhuma cotação disponível.</Text>}
        {form === 'rate' ? <>
          <TextField label="Moeda (USD, CNY ou EUR)" autoCapitalize="characters" value={currency} onChangeText={setCurrency} />
          <TextField label="Data da cotação (AAAA-MM-DD)" value={date} onChangeText={setDate} />
          <TextField label="Valor em reais por unidade" keyboardType="decimal-pad" value={rate} onChangeText={setRate} />
          {!!message && <Text accessibilityRole="alert">{message}</Text>}
          <Button label="Salvar cotação" isLoading={busy} onPress={() => { void save('rate'); }} />
          <Button label="Cancelar" variant="text" disabled={busy} onPress={() => { setForm(null); setMessage(''); }} />
        </> : (
          <Button label="Definir cotação manual" variant="text" disabled={busy}
            onPress={() => { setForm('rate'); setMessage(''); }} />
        )}
      </Card>
      <Card title="Parâmetros fiscais" aside={activeTax ? 'VIGENTE' : undefined} isCompact>
        {activeTax && <>
          <Text variant="caption12" color="textMuted">Em vigor desde {activeTax.validFrom}</Text>
          <View style={styles.metrics}>
            {[
              ['Limite da faixa', `US$ ${activeTax.thresholdUsd.replace('.', ',')}`],
              ['Até o limite', percent(activeTax.rateUpToThreshold)],
              ['Acima do limite', percent(activeTax.rateAboveThreshold)],
              ['Dedução', `US$ ${activeTax.deductionUsd.replace('.', ',')}`],
              ['ICMS', percent(activeTax.icmsRate)],
            ].map(([label, value]) => (
              <View key={label} style={styles.metric}>
                <Text variant="caption12" color="textMuted">{label}</Text>
                <Text variant="body14Medium">{value}</Text>
              </View>
            ))}
          </View>
        </>}
        {taxes.status === 'error' && <Button label="Recarregar parâmetros" variant="text" onPress={taxes.reload} />}
        {taxes.status === 'content' && !activeTax && <Text color="textMuted">Publique uma versão para estimar os impostos nas ofertas.</Text>}
        {scheduledTaxes.map((item) => (
          <Text key={item.id} variant="caption12" color="textMuted">
            Agendada para {item.validFrom} · ICMS {percent(item.icmsRate)}
          </Text>
        ))}
        {form === 'tax' ? <>
          <Button label="Preencher Remessa Conforme" variant="secondary" disabled={busy}
            onPress={() => setTax((current) => ({ ...current, ...remessaConforme }))} />
          <Text variant="body14" color="textMuted">
            Modelo federal para pessoa física em loja certificada. Confira o ICMS do destino. Digite 0,17 para 17%.
          </Text>
          {taxFields.map(([key, label]) => (
            <TextField key={key} label={label} value={tax[key] ?? ''}
              keyboardType={key === 'validFrom' ? 'default' : 'decimal-pad'}
              onChangeText={(value) => setTax((current) => ({ ...current, [key]: value }))} />
          ))}
          {!!message && <Text accessibilityRole="alert">{message}</Text>}
          <Button label="Publicar versão" isLoading={busy} disabled={taxFields.some(([key]) => !tax[key]?.trim())}
            onPress={() => { void save('tax'); }} />
          <Button label="Cancelar" variant="text" disabled={busy} onPress={() => { setForm(null); setMessage(''); }} />
        </> : (
          <Button label="Publicar nova versão" variant="text" disabled={busy}
            onPress={() => { setTax({ validFrom: today }); setForm('tax'); setMessage(''); }} />
        )}
      </Card>
    </Screen>
  );
}

const styles = StyleSheet.create({
  rateRow: { flexDirection: 'row', alignItems: 'center', gap: 12, borderTopWidth: 1, borderColor: colors.borderDefault, paddingVertical: 10 },
  rateValue: { flex: 1 },
  currency: { borderWidth: 1, borderColor: colors.borderDefault, borderRadius: radius.sm, padding: 6 },
  metrics: { flexDirection: 'row', flexWrap: 'wrap', gap: 8 },
  metric: { borderWidth: 1, borderColor: colors.borderDefault, borderRadius: radius.sm, padding: 8 },
});
