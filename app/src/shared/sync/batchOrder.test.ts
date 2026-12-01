import type { SQLiteDatabase } from 'expo-sqlite';
import type { RequestApi } from '@/shared/api/client';

import { synchronize } from './syncRepository';

it('CT-64 envia exclusões antes das criações e repete o pai em uso após o último lote', async () => {
  const removed = Array.from({ length: 199 }, (_, i) => ({
    id: String(i), mutation_id: String(i), row_version: 1, deleted_at: '2026-12-01',
  }));
  const store = { id: 'loja', mutation_id: 'remover-loja', row_version: 1, deleted_at: '2026-12-01' };
  const purchase = { id: 'nova', mutation_id: 'criar-compra', row_version: 0, tracking_code: 'IMPORTAAI64',
    amount_minor: 100, shipping_minor: 0, tax_minor: null };
  const db = {
    getFirstAsync: async (sql: string, id?: string) => {
      if (sql.includes('from stores')) return store;
      if (sql.includes('from purchases')) return id === purchase.id ? purchase : removed.find(row => row.id === id);
      return null;
    },
    getAllAsync: async (sql: string) => {
      if (sql.includes('from purchases')) return [...removed, purchase];
      if (sql.includes('from stores')) return [store];
      return [];
    },
    withExclusiveTransactionAsync: (task: (txn: SQLiteDatabase) => Promise<void>) => task(db),
    runAsync: jest.fn(),
    execAsync: jest.fn(),
  } as unknown as SQLiteDatabase;
  type Item = { entity: string; id: string; op: string; mutationId: string };
  const batches: Item[][] = [];
  const request = (async (path: string, options?: RequestInit) => {
    if (path.startsWith('/sync/pull')) return { cursor: 'fim', reset: false, stores: [], productGroups: [],
      purchases: [], offers: [], currencies: [], purchaseStates: [], timelines: [], notifications: [], exchangeRates: [], taxParameters: [] };
    const items: Item[] = JSON.parse(String(options?.body)).items;
    batches.push(items);
    const results = items.map(item => item.id === store.id && batches.length === 1 ?
      { ...item, status: 'rejected', error: { code: 'STORE_IN_USE' } } : { ...item, status: 'accepted', version: 2 });
    return { results };
  }) as RequestApi;

  await synchronize(db, request, 1);
  expect(batches.map(batch => batch.length)).toEqual([200, 1, 1]);
  expect(batches[0].every(item => item.op === 'delete')).toBe(true);
  expect(batches[1][0].id).toBe(purchase.id);
  expect(batches[2][0]).toEqual(batches[0][199]);
  expect(batches[2][0].id).toBe(store.id);
});
