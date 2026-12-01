import { DatabaseSync, type SQLInputValue } from 'node:sqlite';
import type { SQLiteDatabase } from 'expo-sqlite';

import { baseline } from '@/shared/db/migrations/001_baseline';

import { deleteOfferGroups } from './offerRepository';

jest.mock('expo-crypto', () => ({ getRandomBytes: jest.requireActual('node:crypto').randomBytes }));

it('exclui as ofertas de todos os grupos exibidos juntos e preserva a compra vinculada', async () => {
  const sqlite = new DatabaseSync(':memory:');
  try {
    sqlite.exec(baseline);
    sqlite.exec(`
      insert into stores (id, name, created_at, updated_at) values ('loja', 'Loja', '2026-12-01', '2026-12-01');
      insert into product_groups (id, name, created_at, updated_at) values
        ('a', 'Fone', '2026-12-01', '2026-12-01'), ('b', 'FONE', '2026-12-01', '2026-12-01'),
        ('c', 'Cabo', '2026-12-01', '2026-12-01');
      insert into purchases (id, store_id, product_description, tracking_code, purchase_date, promised_date,
        amount_minor, currency, created_at, updated_at)
        values ('compra', 'loja', 'Fone', 'IMPORTAAI01', '2026-12-01', '2026-12-02', 500, 'USD', '2026-12-01', '2026-12-01');
      insert into offers (id, product_group_id, store_id, price_minor, currency, purchase_id, created_at, updated_at) values
        ('1', 'a', 'loja', 500, 'USD', 'compra', '2026-12-01', '2026-12-01'),
        ('2', 'b', 'loja', 800, 'USD', null, '2026-12-01', '2026-12-01'),
        ('3', 'c', 'loja', 200, 'USD', null, '2026-12-01', '2026-12-01');
    `);
    const db = {
      getAllAsync: async (sql: string, ...args: SQLInputValue[]) => sqlite.prepare(sql).all(...args),
      runAsync: async (sql: string, ...args: SQLInputValue[]) => sqlite.prepare(sql).run(...args),
      withExclusiveTransactionAsync: async (work: (txn: SQLiteDatabase) => Promise<void>) => {
        sqlite.exec('begin exclusive');
        try {
          await work(db);
          sqlite.exec('commit');
        } catch (error) {
          sqlite.exec('rollback');
          throw error;
        }
      },
    } as unknown as SQLiteDatabase;

    await deleteOfferGroups(db, ['a', 'b']);
    expect(sqlite.prepare('select id from offers where deleted_at is null').all()).toEqual([{ id: '3' }]);
    expect(sqlite.prepare('select id from product_groups where deleted_at is null').all()).toEqual([{ id: 'c' }]);
    expect(sqlite.prepare('select id from purchases where deleted_at is null').all()).toEqual([{ id: 'compra' }]);
    expect(sqlite.prepare("select count(*) as count from offers where deleted_at is not null and sync_state = 'PENDING' and mutation_id is not null").get())
      .toEqual({ count: 2 });
  } finally {
    sqlite.close();
  }
});
