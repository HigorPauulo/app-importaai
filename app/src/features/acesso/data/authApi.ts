import { ApiError, requestApi } from '@/shared/api/client';

import type { SignIn } from '../domain/signIn';
import type { SignUp } from '../domain/signUp';
import type { Session } from './SessionProvider';

type SaveSession = (session: Session) => Promise<void>;

export function signInWith(saveSession: SaveSession): SignIn {
  return async ({ email, password }) => {
    try {
      await saveSession(await requestApi<Session>('/auth/login', {
        method: 'POST',
        body: JSON.stringify({ email: email.trim(), password }),
      }));
      return null;
    } catch (error) {
      if (error instanceof ApiError) {
        const { code, retryAfterSeconds } = error;
        if (code === 'INVALID_CREDENTIALS' || code === 'ACCOUNT_BLOCKED' || code === 'OFFLINE') return { code };
        if (code === 'ACCOUNT_LOCKED') return { code, retryAfterSeconds: retryAfterSeconds ?? 900 };
      }
      return { code: 'UNAVAILABLE' };
    }
  };
}

export function signUpWith(saveSession: SaveSession): SignUp {
  return async ({ name, email, password }) => {
    try {
      await saveSession(await requestApi<Session>('/auth/register', {
        method: 'POST',
        body: JSON.stringify({ name: name.trim(), email: email.trim(), password }),
      }));
      return null;
    } catch (error) {
      if (error instanceof ApiError && (error.code === 'EMAIL_TAKEN' || error.code === 'OFFLINE')) {
        return { code: error.code };
      }
      return { code: 'UNAVAILABLE' };
    }
  };
}
