import * as Notifications from 'expo-notifications';
import { router } from 'expo-router';
import { addDatabaseChangeListener, useSQLiteContext } from 'expo-sqlite';
import { useEffect } from 'react';
import { Platform } from 'react-native';

import { reconcileTaxReminders } from '../data/taxReminders';

export function TaxReminderListener({ owner }: { owner: number }) {
  const db = useSQLiteContext();

  useEffect(() => {
    if (Platform.OS === 'web') return;
    let timer: ReturnType<typeof setTimeout> | undefined;
    const refresh = () => {
      clearTimeout(timer);
      timer = setTimeout(() => { void reconcileTaxReminders(db, owner).catch(() => undefined); }, 750);
    };
    const database = addDatabaseChangeListener(({ tableName }) => {
      if (tableName === 'purchases' || tableName === 'purchase_states') refresh();
    });
    Notifications.setNotificationHandler({
      handleNotification: async () => ({
        shouldShowBanner: true, shouldShowList: true, shouldPlaySound: true, shouldSetBadge: false,
      }),
    });
    function open(response: Notifications.NotificationResponse) {
      const { purchaseId, owner: recipient } = response.notification.request.content.data ?? {};
      if (typeof purchaseId === 'string' && recipient === owner) {
        router.push({ pathname: '/compras/[id]', params: { id: purchaseId } });
        Notifications.clearLastNotificationResponse();
      }
    }
    const response = Notifications.addNotificationResponseReceivedListener(open);
    const previous = Notifications.getLastNotificationResponse();
    if (previous) open(previous);
    refresh();
    return () => {
      clearTimeout(timer);
      database.remove();
      response.remove();
    };
  }, [db, owner]);

  return null;
}
