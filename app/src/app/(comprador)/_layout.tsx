import { Stack } from 'expo-router';
import { SQLiteProvider } from 'expo-sqlite';

import { useSession } from '@/features/acesso/data/SessionProvider';
import { TaxReminderListener } from '@/features/alertas/ui/TaxReminderListener';
import { migrateDatabase } from '@/shared/db/migrate';
import { SyncProvider } from '@/shared/sync/SyncProvider';

const dbOptions = { enableChangeListener: true };

export default function BuyerLayout() {
  const { session } = useSession();
  if (!session) return null;
  const owner = session.user.id;

  return (
    <SQLiteProvider key={owner} databaseName={`importa-ai-user-${owner}.db`} options={dbOptions} onInit={migrateDatabase}>
      <SyncProvider owner={owner}>
        <TaxReminderListener owner={owner} />
        <Stack screenOptions={{ headerShown: false }} />
      </SyncProvider>
    </SQLiteProvider>
  );
}
