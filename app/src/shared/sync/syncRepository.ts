import type { SQLiteDatabase } from 'expo-sqlite';

import type { RequestApi } from '@/shared/api/client';
import { uuidV7 } from '@/shared/db/uuid';

type Value = string | number | null;
type Row = Record<string, Value>;
type Field = readonly [db: string, api: string, money?: true];

const resources = [
  { entity: 'store', table: 'stores', key: 'stores', label: 'Loja', fields: [
    ['name', 'name'], ['country_code', 'countryCode'], ['website', 'website'],
  ] },
  { entity: 'productGroup', table: 'product_groups', key: 'productGroups', label: 'Grupo', fields: [
    ['name', 'name'],
  ] },
  { entity: 'purchase', table: 'purchases', key: 'purchases', label: 'Compra', fields: [
    ['store_id', 'storeId'], ['product_description', 'productDescription'], ['tracking_code', 'trackingCode'],
    ['purchase_date', 'purchaseDate'], ['promised_date', 'promisedDate'], ['amount_minor', 'amount', true],
    ['shipping_minor', 'shippingAmount', true], ['currency', 'currency'], ['tax_minor', 'taxAmount', true],
    ['tax_due_date', 'taxDueDate'], ['tax_paid_at', 'taxPaidAt'], ['received_at', 'receivedAt'],
    ['notes', 'notes'], ['archived_at', 'archivedAt'],
  ] },
  { entity: 'offer', table: 'offers', key: 'offers', label: 'Oferta', fields: [
    ['product_group_id', 'productGroupId'], ['store_id', 'storeId'], ['price_minor', 'price', true],
    ['shipping_minor', 'shippingAmount', true], ['currency', 'currency'], ['product_url', 'productUrl'],
    ['purchase_id', 'purchaseId'],
  ] },
] as const satisfies readonly {
  entity: string; table: string; key: string; label: string; fields: readonly Field[];
}[];

type Resource = (typeof resources)[number];
type Mutation = { entity: Resource['entity']; op: 'upsert' | 'delete'; id: string;
  mutationId: string; baseVersion: number; data?: Row };
type PushResult = { entity: Resource['entity']; id: string; mutationId: string; status: 'accepted' | 'rejected';
  version?: number; error?: { code: string }; current?: Row };
type Snapshot = {
  cursor: string; reset: boolean; stores: Row[]; productGroups: Row[]; purchases: Row[]; offers: Row[];
  currencies: (Row & { isActive?: boolean })[];
  exchangeRates: Row[]; taxParameters: Row[]; notifications: Row[];
  timelines: { purchaseId: string; events: Row[] }[];
  purchaseStates: (Omit<Row, 'flags'> & { flags: string[] })[];
};
type PendingRead = { id: number; read_at: string };
type LocalStatus = { cursor: string | null; last_success_at: string | null };

export type SyncIssue = { id: string; entity: Resource['entity']; name: string; label: string; code: string; canResolve: boolean };

const names: Record<Resource['entity'], string> = {
  store: 'name', productGroup: 'name', purchase: 'product_description', offer: 'currency',
};

// As moedas suportadas hoje têm duas casas, como as colunas numeric(12,2) do servidor.
function toDecimal(value: Value): Value {
  if (value === null) return null;
  const digits = String(value).padStart(3, '0');
  return `${digits.slice(0, -2)}.${digits.slice(-2)}`;
}

function toMinor(value: Value): Value {
  if (value === null) return null;
  const [integer, fraction = ''] = String(value).split('.');
  return Number(integer + fraction.padEnd(2, '0'));
}

export async function syncStatus(db: SQLiteDatabase): Promise<LocalStatus | null> {
  return db.getFirstAsync<LocalStatus>('select cursor, last_success_at from sync_state where id = 1');
}

export async function listSyncIssues(db: SQLiteDatabase): Promise<SyncIssue[]> {
  const lists = await Promise.all(resources.map(async ({ entity, table, label }) => {
    const rows = await db.getAllAsync<{ id: string; name: string; code: string; conflict: string | null }>(
      `select id, ${names[entity]} as name, sync_error_code as code, conflict_snapshot as conflict
        from ${table} where sync_state = 'REJECTED'`,
    );
    return rows.map(({ conflict, ...row }) => ({ ...row, entity, label, canResolve: conflict !== null }));
  }));
  return lists.flat();
}

export async function resolveSyncIssue(db: SQLiteDatabase, issue: SyncIssue, keepLocal: boolean): Promise<void> {
  const resource = resources.find(({ entity }) => entity === issue.entity);
  if (!resource) return;
  await db.withExclusiveTransactionAsync(async (txn) => {
    const row = await txn.getFirstAsync<{ conflict_snapshot: string | null }>(
      `select conflict_snapshot from ${resource.table} where id = ? and sync_state = 'REJECTED'`, issue.id,
    );
    if (!row?.conflict_snapshot) return;
    const server = JSON.parse(row.conflict_snapshot) as Row;
    if (keepLocal) {
      await txn.runAsync(
        `update ${resource.table} set row_version = ?, sync_state = 'PENDING', mutation_id = ?,
          sync_error_code = null, conflict_snapshot = null where id = ?`, server.rowVersion, uuidV7(), issue.id,
      );
    } else {
      await txn.runAsync(`update ${resource.table} set sync_state = 'SYNCED' where id = ?`, issue.id);
      await applyResource(txn, resource, server);
    }
  });
}

function mutationData(resource: Resource, row: Row): Row {
  const fields: readonly Field[] = resource.fields;
  return Object.fromEntries(fields.map(([local, api, money]) => [api, money ? toDecimal(row[local]) : row[local]]));
}

async function pendingMutations(db: SQLiteDatabase): Promise<Mutation[]> {
  const groups = await Promise.all(resources.map(async (resource) => {
    const rows = await db.getAllAsync<Row>(
      `select * from ${resource.table} where sync_state = 'PENDING' and mutation_id is not null order by updated_at, id`,
    );
    return rows.map((row): Mutation => ({
      entity: resource.entity,
      op: row.deleted_at ? 'delete' : 'upsert',
      id: String(row.id),
      mutationId: String(row.mutation_id),
      baseVersion: Number(row.row_version),
      ...(row.deleted_at ? {} : { data: mutationData(resource, row) }),
    }));
  }));
  return [
    ...groups.toReversed().flatMap((group) => group.filter(({ op }) => op === 'delete')),
    ...groups.flatMap((group) => group.filter(({ op }) => op === 'upsert')),
  ];
}

export async function synchronize(db: SQLiteDatabase, request: RequestApi, owner: number): Promise<string> {
  const status = await syncStatus(db);
  const items = await pendingMutations(db);
  const reads = await db.getAllAsync<PendingRead>('select id, read_at from notifications where read_pending = 1');
  const limit = Math.max(items.length, reads.length);
  const deferred: Mutation[] = [];
  for (let offset = 0; offset < limit || deferred.length > 0; offset += 200) {
    const mutations = offset < limit ? items.slice(offset, offset + 200) : deferred.splice(0, 200);
    const readBatch = reads.slice(offset, offset + 200);
    const { results } = await request<{ results: PushResult[] }>('/sync/push', {
      method: 'POST', body: JSON.stringify({ items: mutations, readNotifications: readBatch.map(({ id }) => id) }),
    });
    if (results.length !== mutations.length) throw new Error('Resultado incompleto da sincronização.');
    await db.withExclusiveTransactionAsync(async (txn) => {
      for (const result of results) {
        const item = mutations.find((entry) => entry.entity === result.entity && entry.id === result.id &&
          entry.mutationId === result.mutationId);
        const resource = resources.find(({ entity }) => entity === result.entity);
        if (!resource || !item) throw new Error('Resultado inesperado da sincronização.');
        const local = await txn.getFirstAsync<Row>(
          `select * from ${resource.table} where id = ? and mutation_id = ? and row_version = ? and sync_state = 'PENDING'`,
          item.id, item.mutationId, item.baseVersion,
        );
        if (!local) continue;
        // O id continua igual durante o envio. Só o conteúdo confirmado pode sair da fila.
        const unchanged = local.deleted_at ? item.op === 'delete' :
          item.op === 'upsert' && Object.entries(mutationData(resource, local)).every(([key, value]) => item.data?.[key] === value);
        if (result.status === 'accepted') {
          if (result.version === undefined) throw new Error('Versão ausente na sincronização.');
          await txn.runAsync(
            `update ${resource.table} set row_version = ?, sync_state = ?, mutation_id = ?,
              sync_error_code = null, conflict_snapshot = null where id = ?`,
            result.version, unchanged ? 'SYNCED' : 'PENDING', unchanged ? null : uuidV7(), item.id,
          );
        } else if (unchanged) {
          // Um lote posterior pode mover o filho que ainda impedia a exclusão deste pai.
          if (offset + 200 < items.length && item.op === 'delete' &&
              (result.error?.code === 'STORE_IN_USE' || result.error?.code === 'GROUP_IN_USE')) {
            deferred.push(item);
            continue;
          }
          await txn.runAsync(
            `update ${resource.table} set sync_state = 'REJECTED', sync_error_code = ?, conflict_snapshot = ?
              where id = ? and mutation_id = ?`,
            result.error?.code ?? 'VALIDATION_ERROR', result.current ? JSON.stringify(result.current) : null,
            item.id, item.mutationId,
          );
        }
      }
      for (const read of readBatch) {
        await txn.runAsync('update notifications set read_pending = 0 where id = ? and read_at = ?', read.id, read.read_at);
      }
    });
  }
  const query = status?.cursor ? `?cursor=${encodeURIComponent(status.cursor)}` : '';
  const snapshot = await request<Snapshot>(`/sync/pull${query}`);
  const completed = new Date().toISOString();
  await db.withExclusiveTransactionAsync(async (txn) => {
    await applySnapshot(txn, snapshot, completed);
    await txn.runAsync(
      `insert into sync_state (id, owner_user_id, cursor, last_success_at) values (1, ?, ?, ?)
        on conflict (id) do update set cursor = excluded.cursor, last_success_at = excluded.last_success_at`,
      owner, snapshot.cursor, completed,
    );
  });
  return completed;
}

async function applyResource(db: SQLiteDatabase, resource: Resource, row: Row): Promise<void> {
  const fieldList: readonly Field[] = resource.fields;
  const columns = ['id', ...fieldList.map(([column]) => column), 'row_version', 'created_at', 'updated_at', 'deleted_at'];
  const rowValues = [row.id, ...fieldList.map(([, key, money]) => money ? toMinor(row[key]) : row[key]),
    row.rowVersion, row.createdAt, row.updatedAt, row.deletedAt];
  await db.runAsync(
    `insert into ${resource.table} (${columns.join(', ')}, sync_state)
      values (${columns.map(() => '?').join(', ')}, 'SYNCED')
      on conflict (id) do update set ${columns.slice(1).map((column) => `${column} = excluded.${column}`).join(', ')},
        mutation_id = null, sync_error_code = null, conflict_snapshot = null
      where ${resource.table}.sync_state = 'SYNCED' and excluded.row_version >= ${resource.table}.row_version`,
    rowValues,
  );
}

async function applySnapshot(db: SQLiteDatabase, snapshot: Snapshot, now: string): Promise<void> {
  for (const currency of snapshot.currencies) {
    await db.runAsync(
      `insert into currencies (code, name, minor_units, is_active) values (?, ?, ?, ?)
        on conflict (code) do update set name = excluded.name, minor_units = excluded.minor_units, is_active = excluded.is_active`,
      currency.code, currency.name, currency.minorUnits, currency.isActive === false ? 0 : 1,
    );
  }
  for (const resource of resources) {
    const rows = snapshot[resource.key];
    if (snapshot.reset) {
      const ids = new Set(rows.map(({ id }) => id));
      const locals = await db.getAllAsync<{ id: string }>(`select id from ${resource.table} where sync_state = 'SYNCED'`);
      for (const local of locals) {
        if (!ids.has(local.id)) await db.runAsync(`update ${resource.table} set deleted_at = ? where id = ?`, now, local.id);
      }
    }
    for (const row of rows) {
      if (row.deletedAt) {
        await db.runAsync(
          `update ${resource.table} set deleted_at = ?, row_version = ? where id = ? and sync_state = 'SYNCED' and row_version <= ?`,
          row.deletedAt, row.rowVersion, row.id, row.rowVersion,
        );
      }
    }
    for (const row of rows.filter(({ deletedAt }) => !deletedAt)) {
      // Uma linha local recusada por duplicidade precisa coexistir com a versão canônica da API.
      const unique = resource.entity === 'store' ? ['lower(name)', 'name'] :
        resource.entity === 'purchase' ? ['tracking_code', 'trackingCode'] : null;
      if (unique) {
        const value = resource.entity === 'store' ? String(row[unique[1]]).toLowerCase() : row[unique[1]];
        await db.runAsync(
          `update ${resource.table} set deleted_at = ? where id <> ? and ${unique[0]} = ?
            and sync_state = 'REJECTED' and sync_error_code in ('STORE_NAME_TAKEN', 'TRACKING_CODE_DUPLICATED')`,
          now, row.id, value,
        );
      }
      await applyResource(db, resource, row);
    }
  }
  await db.execAsync(`
    delete from offers where sync_state = 'SYNCED' and deleted_at is not null;
    delete from purchases where sync_state = 'SYNCED' and deleted_at is not null
      and not exists (select 1 from offers where purchase_id = purchases.id);
    delete from product_groups where sync_state = 'SYNCED' and deleted_at is not null
      and not exists (select 1 from offers where product_group_id = product_groups.id);
    delete from stores where sync_state = 'SYNCED' and deleted_at is not null
      and not exists (select 1 from purchases where store_id = stores.id)
      and not exists (select 1 from offers where store_id = stores.id);
    delete from purchase_states;
    delete from notifications where read_pending = 0;
  `);
  for (const state of snapshot.purchaseStates) {
    await db.runAsync(
      `insert into purchase_states (purchase_id, status, flags, current_stage, last_event_at, computed_at)
        select ?, ?, ?, ?, ?, ? where exists (select 1 from purchases where id = ? and deleted_at is null)`,
      state.purchaseId, state.status, JSON.stringify(state.flags), state.currentStage, state.lastEventAt,
      state.computedAt, state.purchaseId,
    );
  }
  for (const timeline of snapshot.timelines) {
    await db.runAsync('delete from tracking_events where purchase_id = ?', timeline.purchaseId);
    for (const event of timeline.events) {
      await db.runAsync(
        `insert into tracking_events (id, purchase_id, occurred_at, description, location, stage)
         select ?, ?, ?, ?, ?, ? where exists (select 1 from purchases where id = ? and deleted_at is null)`,
        event.id, timeline.purchaseId, event.occurredAt, event.description, event.location, event.stage, timeline.purchaseId,
      );
    }
  }
  for (const notification of snapshot.notifications) {
    await db.runAsync(
      'insert or ignore into notifications (id, purchase_id, reason, message, created_at, read_at) values (?, ?, ?, ?, ?, ?)',
      notification.id, notification.purchaseId, notification.reason, notification.message, notification.createdAt, notification.readAt,
    );
  }
  if (snapshot.reset) await db.execAsync('delete from exchange_rates; delete from tax_parameters;');
  for (const rate of snapshot.exchangeRates) {
    await db.runAsync(
      `insert into exchange_rates (currency, rate_date, rate, source, fetched_at) values (?, ?, ?, ?, ?)
        on conflict (currency, rate_date, source) do update set rate = excluded.rate, fetched_at = excluded.fetched_at`,
      rate.currency, rate.rateDate, rate.rate, rate.source, rate.fetchedAt,
    );
  }
  for (const version of snapshot.taxParameters) {
    await db.runAsync(
      `insert or ignore into tax_parameters (id, valid_from, threshold_usd, rate_up_to_threshold, rate_above_threshold,
        deduction_usd, icms_rate) values (?, ?, ?, ?, ?, ?, ?)`,
      version.id, version.validFrom, version.thresholdUsd, version.rateUpToThreshold, version.rateAboveThreshold,
      version.deductionUsd, version.icmsRate,
    );
  }
}
