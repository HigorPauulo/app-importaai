import { router } from 'expo-router';

import { signUpWith } from '@/features/acesso/data/authApi';
import { useSession } from '@/features/acesso/data/SessionProvider';
import { SignUpScreen } from '@/features/acesso/ui/SignUpScreen';

export default function SignUpRoute() {
  const { save } = useSession();
  return (
    <SignUpScreen
      signUp={signUpWith(save)}
      onSignedUp={() => router.replace('/')}
      onBack={() => (router.canGoBack() ? router.back() : router.replace('/entrar'))}
      onSignIn={(email) => router.replace({ pathname: '/entrar', params: email ? { email } : {} })}
    />
  );
}
