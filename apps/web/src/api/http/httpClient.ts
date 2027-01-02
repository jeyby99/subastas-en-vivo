import { isApiError, type ApiError, type ErrorCode } from '../types';

type Fetch = typeof fetch;

export interface HttpClientOptions {
  /** API address without a trailing slash, or '' to call the page's own origin. */
  baseUrl: string;
  fetch?: Fetch;
  /** Called with the token of a request the API answered with `UNAUTHORIZED`: that session is over. */
  onUnauthorized?(token: string): void;
}

export interface RequestOptions {
  token?: string;
  /** Sent as JSON, or as it is when it is a file (GPW-152). */
  body?: unknown;
  /** Extra headers, such as `Idempotency-Key`. */
  headers?: Record<string, string>;
}

export interface HttpClient {
  get<T>(path: string, options?: RequestOptions): Promise<T>;
  post<T>(path: string, options?: RequestOptions): Promise<T>;
}

/**
 * Text shown for each contract error. The server's `message` is in English and the contract says
 * clients decide by `code`, so the screens get Spanish text chosen from the code.
 */
const MESSAGES: Record<ErrorCode, string> = {
  VALIDATION_ERROR: 'Revisa los datos ingresados.',
  UNAUTHORIZED: 'Tu sesión expiró. Ingresa de nuevo.',
  FORBIDDEN: 'Tu cuenta no tiene permiso para hacer esto.',
  NOT_FOUND: 'La subasta no existe o ya no está disponible.',
  AUCTION_CLOSED: 'La subasta ya está cerrada.',
  SELLER_CANNOT_BID: 'No puedes pujar en tu propia subasta.',
  BID_TOO_LOW: 'Tu puja es menor que la puja mínima.',
  EMAIL_TAKEN: 'Ya existe una cuenta con ese correo.',
  INVALID_CREDENTIALS: 'El correo o la contraseña no son correctos.',
  TOO_MANY_ATTEMPTS: 'Demasiados intentos fallidos. Intenta de nuevo en 15 minutos.',
  PAYMENTS_UNAVAILABLE: 'El registro de tarjetas no está disponible en este momento.',
  ASSISTANT_UNAVAILABLE: 'El asistente no está disponible en este momento.',
  SUGGESTION_UNAVAILABLE: 'Las sugerencias no están disponibles en este momento.',
  PAYMENT_PENDING: 'Tienes un pago pendiente. Podrás pujar cuando se resuelva.',
  TOO_MANY_REQUESTS: 'Demasiadas solicitudes. Espera unos segundos e intenta de nuevo.',
  IDEMPOTENCY_KEY_REUSED: 'Esta solicitud ya se envió con otros datos. Revisa el formulario e intenta de nuevo.',
};

/** The limit of the day of the AI can ask for hours (GPW-152); the other limits, for a minute at most. */
function waitText(seconds: number): string {
  const [value, unit] =
    seconds <= 60 ? [seconds, 'segundo'] : seconds < 3600 ? [Math.ceil(seconds / 60), 'minuto'] : [Math.ceil(seconds / 3600), 'hora'];
  return `${value} ${unit}${value === 1 ? '' : 's'}`;
}

/** GPW-226: the API says how long to wait in `params.retryAfterSeconds`; API Gateway only in `Retry-After`. */
function waitMessage(seconds: unknown): string {
  const value = Number(seconds);
  return Number.isInteger(value) && value > 0
    ? `Demasiadas solicitudes. Espera ${waitText(value)} e intenta de nuevo.`
    : MESSAGES.TOO_MANY_REQUESTS;
}

function isContractCode(code: unknown): code is ErrorCode {
  return typeof code === 'string' && Object.hasOwn(MESSAGES, code);
}

async function readJson(response: Response): Promise<unknown> {
  const text = await response.text();
  if (!text) return undefined;
  try {
    return JSON.parse(text);
  } catch {
    return undefined;
  }
}

/**
 * Small `fetch` wrapper for the REST contract in docs/api/openapi.yaml.
 * A contract error becomes an `ApiError`; anything else (network failure, 5xx without a contract
 * body) becomes a plain `Error`, which the screens already show as a generic failure.
 */
export function createHttpClient({ baseUrl, fetch: fetchImpl, onUnauthorized }: HttpClientOptions): HttpClient {
  const send: Fetch = fetchImpl ?? ((input, init) => fetch(input, init));

  async function request<T>(method: 'GET' | 'POST', path: string, { token, body, headers: extra }: RequestOptions = {}): Promise<T> {
    const headers: Record<string, string> = { ...extra, Accept: 'application/json' };
    const isFile = body instanceof Blob;
    if (body !== undefined) headers['Content-Type'] = isFile ? body.type : 'application/json';
    if (token) headers.Authorization = `Bearer ${token}`;

    const response = await send(`${baseUrl}${path}`, {
      method,
      headers,
      body: body === undefined || isFile ? body : JSON.stringify(body),
    });
    const payload = await readJson(response);

    if (response.ok) return payload as T;
    if (isApiError(payload) && isContractCode(payload.code)) {
      if (token && payload.code === 'UNAUTHORIZED') onUnauthorized?.(token);
      const message =
        payload.code === 'TOO_MANY_REQUESTS' ? waitMessage(payload.params?.retryAfterSeconds) : MESSAGES[payload.code];
      const error: ApiError = { code: payload.code, message, params: payload.params };
      throw error;
    }
    if (response.status === 429) {
      // The stage limit of API Gateway answers 429 without a contract body.
      const seconds = response.headers.get('Retry-After');
      const error: ApiError = {
        code: 'TOO_MANY_REQUESTS',
        message: waitMessage(seconds),
        params: { retryAfterSeconds: Number(seconds) },
      };
      throw error;
    }
    throw new Error(`${method} ${path} failed with HTTP ${response.status}`);
  }

  return {
    get: (path, options) => request('GET', path, options),
    post: (path, options) => request('POST', path, options),
  };
}

/**
 * Origins of the apps that load the web build from their own files: the Android app (Capacitor)
 * and the desktop app (Electron). They are the same app origins the API allows in CORS.
 */
export const APP_ORIGINS = ['https://localhost', 'app://web'];

/** A path is added after the address, so `https://gw.example/qa/` becomes `https://gw.example/qa`. */
export function withoutTrailingSlash(address: string): string {
  let end = address.length;
  while (address[end - 1] === '/') end--;
  return address.slice(0, end);
}

/**
 * Address of the API, set at build time (GPW-205). Empty means the origin of the page.
 *
 * The Android and desktop apps have no API behind their origin, so they call `app` (VITE_API_BASE_URL).
 * The browser calls `web` (VITE_WEB_API_BASE_URL), the API Gateway of its environment. Without it, the
 * browser calls its own origin, where Nginx, CloudFront or the Vite proxy sends /api to the API.
 */
export function apiBaseUrl(pageOrigin: string, configured: { app?: string; web?: string }): string {
  const address = APP_ORIGINS.includes(pageOrigin) ? configured.app : configured.web;
  return withoutTrailingSlash(address ?? '');
}
