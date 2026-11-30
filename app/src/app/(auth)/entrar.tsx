import { router, useLocalSearchParams } from 'expo-router';

import { signInWith } from '@/features/acesso/data/authApi';
import { useSession } from '@/features/acesso/data/SessionProvider';
import { SignInScreen } from '@/features/acesso/ui/SignInScreen';

export default function SignInRoute() {
  const { email } = useLocalSearchParams<{ email?: string }>();
  const { save } = useSession();

  return (
    <SignInScreen
      initialEmail={email}
      signIn={signInWith(save)}
      onSignedIn={() => router.replace('/')}
      onCreateAccount={() => router.push('/criar-conta')}
      onTestConnection={__DEV__ ? () => router.push('/teste-conexao') : undefined}
    />
  );
}
