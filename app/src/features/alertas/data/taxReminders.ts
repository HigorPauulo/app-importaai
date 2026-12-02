import * as Notifications from 'expo-notifications';
import type { SQLiteDatabase } from 'expo-sqlite';
import { Platform } from 'react-native';

const channelId = 'tax-reminders';

export async function enableTaxReminders(): Promise<boolean> {
  if (Platform.OS === 'android') {
    await Notifications.setNotificationChannelAsync(channelId, {
      name: 'Vencimentos de taxas',
      importance: Notifications.AndroidImportance.HIGH,
    });
  }
  return (await Notifications.requestPermissionsAsync()).granted;
}

export async function cancelTaxReminders(owner: number): Promise<void> {
  const scheduled = await Notifications.getAllScheduledNotificationsAsync();
  await Promise.all(scheduled.filter(({ identifier }) => identifier.startsWith(`tax-${owner}-`))
    .map(({ identifier }) => Notifications.cancelScheduledNotificationAsync(identifier)));
}

export async function reconcileTaxReminders(db: SQLiteDatabase, owner: number): Promise<void> {
  if (Platform.OS === 'web' || !(await Notifications.getPermissionsAsync()).granted) return;
  const purchases = await db.getAllAsync<{ id: string; description: string; due: string }>(`
    select p.id, p.product_description as description, p.tax_due_date as due from purchases p
    left join purchase_states s on s.purchase_id = p.id
    where p.deleted_at is null and p.archived_at is null and p.received_at is null
      and p.tax_paid_at is null and p.tax_due_date is not null
      and coalesce(s.status, '') not in ('DELIVERED', 'RETURNED', 'IMPORT_REFUSED')
  `);
  const desired = new Map<string, { date: Date; id: string; text: string }>();
  for (const purchase of purchases) {
    for (const days of [5, 2, 0]) {
      const [year, month, day] = purchase.due.split('-').map(Number);
      const date = new Date(year, month - 1, day - days, 9);
      if (date.getTime() <= Date.now()) continue;
      desired.set(`tax-${owner}-${purchase.id}-${purchase.due}-${days}`, {
        date, id: purchase.id,
        text: `${purchase.description}: a taxa vence ${days ? `em ${days} dias` : 'hoje'}.`,
      });
    }
  }
  const scheduled = await Notifications.getAllScheduledNotificationsAsync();
  for (const { identifier } of scheduled) {
    if (!identifier.startsWith(`tax-${owner}-`)) continue;
    if (!desired.delete(identifier)) await Notifications.cancelScheduledNotificationAsync(identifier);
  }
  for (const [identifier, item] of desired) {
    await Notifications.scheduleNotificationAsync({
      identifier,
      content: { title: 'Vencimento de taxa', body: item.text, data: { purchaseId: item.id, owner } },
      trigger: { type: Notifications.SchedulableTriggerInputTypes.DATE, date: item.date, channelId },
    });
  }
}
