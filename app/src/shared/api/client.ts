export const apiBaseUrl = process.env.EXPO_PUBLIC_API_URL?.trim().replace(/\/+$/, '');

export class ApiError extends Error {
  constructor(
    public readonly status: number,
    public readonly code: string,
    message: string,
    public readonly retryAfterSeconds?: number,
  ) {
    super(message);
  }
}

export type RequestApi = <T>(path: string, options?: RequestInit) => Promise<T>;

export async function requestApi<T>(path: string, options: RequestInit = {}, accessToken?: string): Promise<T> {
  if (!apiBaseUrl) throw new ApiError(0, 'UNAVAILABLE', 'Configure o endereço da API do Importa Aí.');
  const controller = new AbortController();
  const timeout = setTimeout(() => controller.abort(), 10_000);
  try {
    let response: Response;
    try {
      response = await fetch(`${apiBaseUrl}${path}`, {
        ...options,
        headers: {
          Accept: 'application/json',
          ...(options.body ? { 'Content-Type': 'application/json' } : {}),
          ...(accessToken ? { Authorization: `Bearer ${accessToken}` } : {}),
          ...options.headers,
        },
        signal: controller.signal,
      });
    } catch {
      throw new ApiError(0, 'OFFLINE', 'Sem conexão com a API. Tente novamente.');
    }
    const body = response.status === 204 ? null : await response.json().catch(() => null);
    if (!response.ok) {
      throw new ApiError(response.status, body?.code ?? 'UNAVAILABLE',
        body?.message ?? 'Não foi possível concluir. Tente novamente.', body?.retryAfterSeconds);
    }
    if (response.status !== 204 && body === null) {
      throw new ApiError(response.status, 'UNAVAILABLE', 'A API devolveu uma resposta inválida.');
    }
    return body as T;
  } finally {
    clearTimeout(timeout);
  }
}
