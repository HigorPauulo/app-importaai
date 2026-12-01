import { DatabaseSync, type SQLInputValue } from 'node:sqlite';
import type { SQLiteDatabase } from 'expo-sqlite';

import { createStore, updateStore } from '@/features/compras/data/storeRepository';
import type { RequestApi } from '@/shared/api/client';
import { migrateDatabase } from '@/shared/db/migrate';

import { synchronize } from './syncRepository';

jest.mock('expo-crypto', () => ({ getRandomBytes: jest.requireActual('node:crypto').randomBytes }));

it('CT-63 preserva a edição após resposta perdida e a feita durante o reenvio', async () => {
  const sqlite = new DatabaseSync(':memory:');
  const db = {
    execAsync: async (sql: string) => sqlite.exec(sql),
    getFirstAsync: async (sql: string, ...args: SQLInputValue[]) => sqlite.prepare(sql).get(...args) ?? null,
    getAllAsync: async (sql: string, ...args: SQLInputValue[]) => sqlite.prepare(sql).all(...args),
    runAsync: async (sql: string, ...args: SQLInputValue[]) => sqlite.prepare(sql).run(...args.flat()),
    withExclusiveTransactionAsync: async (task: (txn: SQLiteDatabase) => Promise<void>) => {
      sqlite.exec('begin exclusive');
      try {
        await task(db);
        sqlite.exec('commit');
      } catch (error) {
        sqlite.exec('rollback');
        throw error;
      }
    },
  } as unknown as SQLiteDatabase;
  try {
    await migrateDatabase(db);
    const store = await createStore(db, { name: 'Inicial', countryCode: null });
    type Sent = { mutationId: string; baseVersion: number; data: { name: string } };
    const sent: Sent[] = [];
    const request = (async (path: string, options?: RequestInit) => {
      if (path.startsWith('/sync/pull')) {
        return { reset: false, cursor: 'cursor', currencies: [], exchangeRates: [], taxParameters: [], stores: [],
          productGroups: [], purchases: [], offers: [], timelines: [], purchaseStates: [], notifications: [] };
      }
      const [item] = JSON.parse(String(options?.body)).items as Sent[];
      sent.push(item);
      if (sent.length === 1) throw new Error('Resposta perdida');
      if (sent.length === 2) await updateStore(db, store.id, { name: 'Durante o envio', countryCode: null });
      return { results: [{ ...item, status: 'accepted', version: sent.length }] };
    }) as RequestApi;

    await expect(synchronize(db, request, 1)).rejects.toThrow('Resposta perdida');
    await updateStore(db, store.id, { name: 'Antes do reenvio', countryCode: null });
    await synchronize(db, request, 1);
    await synchronize(db, request, 1);

    expect(sent.map(item => [item.baseVersion, item.data.name])).toEqual([
      [0, 'Inicial'], [0, 'Antes do reenvio'], [2, 'Durante o envio'],
    ]);
    expect(sent[1].mutationId).toEqual(sent[0].mutationId);
    expect(sent[2].mutationId).not.toEqual(sent[1].mutationId);
    expect(sqlite.prepare('select name, sync_state, row_version from stores').get()).toEqual({
      name: 'Durante o envio', sync_state: 'SYNCED', row_version: 3,
    });
  } finally {
    sqlite.close();
  }
});
