import type { ReactNode } from 'react';
import { ActivityIndicator, ScrollView, StyleSheet, View } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';

import { Button, Card, EmptyState, Icon, ProgressRow, StackBar, StickyFooter, Text, colors, radius, shadows } from '@/shared/ui';

import { compareListedPrices, compareOffers, type Comparison } from '../domain/offerComparison';
import { groupOffers } from '../domain/offerList';
import { useOffers } from './useOffers';

type ComparisonScreenProps = {
  groupId: string;
  onBack: () => void;
  onBuy: (offerId: string) => void;
  onOpenPurchase: (purchaseId: string) => void;
};

const COLUMN_WIDTH = 96;

function TableFrame({ isScrollable, children }: { isScrollable: boolean; children: ReactNode }) {
  return isScrollable ? (
    <ScrollView horizontal showsHorizontalScrollIndicator={false} contentContainerStyle={styles.tableContent}>
      <View>{children}</View>
    </ScrollView>
  ) : (
    <View style={styles.tableContent}>{children}</View>
  );
}

type TableColumn = { id: string; label: string; isLowest?: boolean };

function OfferTable({ columns, rows }: { columns: TableColumn[]; rows: Comparison['rows'] }) {
  const isWide = columns.length > 2;
  const labelCell = isWide ? styles.fixedLabel : styles.labelCell;
  return (
    <View style={styles.table}>
      <TableFrame isScrollable={isWide}>
        <View style={styles.headerRow}>
          <View style={labelCell} />
          {columns.map((column) => (
            <View key={column.id} style={styles.columnHead}>
              <Text variant="body14Medium" numberOfLines={2}>{column.label}</Text>
              {column.isLowest && (
                <View style={styles.badge}>
                  <Text variant="caption11Bold" color="successDark">MENOR</Text>
                </View>
              )}
            </View>
          ))}
        </View>
        {rows.map((row) => (
          <View key={row.label} style={styles.row} accessible
            accessibilityLabel={`${row.label}. ${row.values.map((value, index) => `${columns[index].label} ${value}`).join(', ')}`}>
            <Text variant={row.isTotal ? 'body14Medium' : 'caption13'}
              color={row.isTotal ? 'textStrong' : 'textMuted'} style={labelCell}>{row.label}</Text>
            {row.values.map((value, index) => (
              <Text key={columns[index].id} variant={row.isTotal ? 'body16Medium' : 'body14'}
                color={row.isTotal && columns[index].isLowest ? 'successDark' : 'textStrong'}
                align="right" style={styles.cell}>{value}</Text>
            ))}
          </View>
        ))}
      </TableFrame>
    </View>
  );
}

// T12 · Comparação (RF-06).
export function ComparisonScreen({ groupId, onBack, onBuy, onOpenPurchase }: ComparisonScreenProps) {
  const { state, reload } = useOffers();
  const group =
    state.status === 'ready'
      ? groupOffers(
          state.offers,
          state.rates,
          state.taxVersions,
          new Date(),
        ).find((product) => product.offers.some((offer) => offer.groupId === groupId))
      : undefined;
  const comparison = group ? compareOffers(group) : null;
  const listed = group && !comparison && group.offers.length >= 2 ? compareListedPrices(group.offers) : [];
  const unavailableOffers = group?.offers.filter(({ estimate }) => estimate.kind === 'unavailable') ?? [];

  const header = (
    <View style={styles.header}>
      <StackBar title="Comparação" onBack={onBack} />
      {group && !comparison && listed.length >= 2 && (
        <View style={styles.verdict}>
          <Text variant="body14" color="textMuted">{group.name} · {group.offers.length} ofertas</Text>
          <Text variant="section20" accessibilityRole="header">Preço e frete</Text>
        </View>
      )}
      {group && comparison && (
        <View style={styles.verdict}>
          <Text variant="body14" color="textMuted">
            {group.name} · {group.offers.length} ofertas
          </Text>
          <View style={styles.verdictTitle}>
            <View style={styles.checkCircle}>
              <Icon name="check" size={18} color="successDark" />
            </View>
            <Text variant="section20" accessibilityRole="header" style={styles.fill}>
              {comparison.title}
            </Text>
          </View>
          <Text variant="body14" color="textMuted">
            {comparison.explanation}
          </Text>
        </View>
      )}
    </View>
  );

  if (!comparison) {
    return (
      <SafeAreaView style={styles.safeArea}>
        {header}
        {state.status === 'loading' && <ActivityIndicator accessibilityLabel="Carregando ofertas" />}
        {state.status === 'error' && (
          <EmptyState
            icon="alert"
            title="Não foi possível carregar"
            description="Os dados salvos no aparelho continuam aqui. Tente de novo em instantes."
            action={<Button label="Tentar de novo" variant="secondary" onPress={reload} style={styles.stretch} />}
          />
        )}
        {listed.length >= 2 && (
          <ScrollView style={styles.body} contentContainerStyle={styles.content}>
            <OfferTable columns={listed.map(({ offer }) => ({ id: offer.id, label: offer.storeName }))}
              rows={[
                { label: 'Preço na loja', values: listed.map(({ price }) => price) },
                { label: 'Frete', values: listed.map(({ shipping }) => shipping) },
                { label: 'Subtotal', values: listed.map(({ total }) => total), isTotal: true },
                ...(listed[0].difference === null ? [] : [
                  { label: 'Diferença', values: listed.map(({ difference }) => difference ?? '—') },
                ]),
              ]} />
            <Text variant="caption13" color="textMuted">
              {unavailableOffers.some(({ estimate }) => estimate.kind === 'unavailable' && estimate.reason === 'NO_TAX_PARAMETERS')
                ? 'O subtotal não inclui impostos. Aguarde a publicação dos parâmetros e sincronize no Perfil.'
                : 'O subtotal não inclui impostos. Sincronize as cotações no Perfil para estimar o custo final.'}
            </Text>
          </ScrollView>
        )}
        {state.status === 'ready' && (!group || group.offers.length < 2) && (
          <EmptyState
            icon="scale"
            title={group ? 'Só uma oferta para este produto' : 'Produto indisponível'}
            description={group ? 'Volte para Ofertas e toque em Adicionar outra loja para comparar.' :
              'Volte para Ofertas e abra a comparação do produto novamente.'}
            action={<Button label="Voltar para ofertas" variant="secondary" onPress={onBack} style={styles.stretch} />}
          />
        )}
      </SafeAreaView>
    );
  }

  const { cheapest } = comparison;
  const maxDifference = Math.max(...comparison.differences.map((item) => Math.abs(item.amount)));

  return (
    <SafeAreaView style={styles.safeArea} edges={['top']}>
      {header}
      <ScrollView style={styles.body} contentContainerStyle={styles.content}>
        {unavailableOffers.length > 0 && (
          <Text variant="body14" color="textMuted">
            Sem estimativa para {unavailableOffers.map(({ storeName }) => storeName).join(', ')}. O menor custo considera as ofertas com estimativa.
          </Text>
        )}
        <OfferTable columns={comparison.columns.map(({ offer, total }) => ({
          id: offer.id, label: offer.storeName, isLowest: total === comparison.columns[0].total,
        }))} rows={comparison.rows} />

        <Card title={comparison.differenceTitle} isCompact gap={12}>
          {comparison.differences.map((item) => (
            <ProgressRow
              key={item.label}
              label={item.label}
              value={item.amount}
              max={maxDifference}
              valueLabel={item.value}
              trackColor="borderDefault"
            />
          ))}
        </Card>
      </ScrollView>
      <StickyFooter caption="Estimativa. Não substitui a apuração oficial do imposto.">
        <Button
          label={cheapest.purchaseId ? 'Ver compra' : `Comprar na ${cheapest.storeName}`}
          onPress={() => (cheapest.purchaseId ? onOpenPurchase(cheapest.purchaseId) : onBuy(cheapest.id))}
        />
      </StickyFooter>
    </SafeAreaView>
  );
}

const styles = StyleSheet.create({
  stretch: { alignSelf: 'stretch' },
  safeArea: { flex: 1, backgroundColor: colors.surfaceWhite },
  header: { backgroundColor: colors.surfaceWhite, borderBottomWidth: 1, borderBottomColor: colors.borderDefault },
  verdict: { gap: 6, paddingTop: 4, paddingHorizontal: 20, paddingBottom: 20 },
  verdictTitle: { flexDirection: 'row', alignItems: 'center', gap: 10 },
  checkCircle: {
    width: 32,
    height: 32,
    alignItems: 'center',
    justifyContent: 'center',
    borderRadius: radius.full,
    backgroundColor: colors.successBg,
  },
  fill: { flex: 1 },
  body: { backgroundColor: colors.background },
  content: { gap: 12, paddingTop: 16, paddingHorizontal: 20, paddingBottom: 24 },
  table: { paddingVertical: 4, borderRadius: radius.card, backgroundColor: colors.surfaceWhite, ...shadows.sm },
  tableContent: { paddingHorizontal: 16 },
  headerRow: { flexDirection: 'row', alignItems: 'flex-start', gap: 8, paddingVertical: 12 },
  columnHead: { width: COLUMN_WIDTH, alignItems: 'flex-end', gap: 4 },
  badge: { paddingHorizontal: 6, paddingVertical: 2, borderRadius: radius.sm, backgroundColor: colors.successBg },
  row: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 8,
    paddingVertical: 10,
    borderTopWidth: 1,
    borderTopColor: colors.borderDefault,
  },
  labelCell: { flex: 1 },
  fixedLabel: { width: 120 },
  cell: { width: COLUMN_WIDTH },
});
