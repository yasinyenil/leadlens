import createClient, { type Middleware } from 'openapi-fetch';
import type { components, paths } from './schema';

/** The DTOs of api/openapi.yaml, e.g. `Schemas['CampaignView']`. */
export type Schemas = components['schemas'];

/** A failed call: the HTTP status and the `detail` of the backend's RFC 9457 problem, when it sent one. */
export class ApiError extends Error {
  constructor(
    readonly status: number,
    readonly detail?: string,
  ) {
    super(detail ?? `HTTP ${status}`);
  }
}

let onUnauthorized: () => void = () => {};

/** The auth provider registers what a 401 does: forget the user and go to the login page. */
export function setUnauthorizedHandler(handler: () => void): void {
  onUnauthorized = handler;
}

function cookie(name: string): string | undefined {
  return document.cookie
    .split(';')
    .map((c) => c.trim())
    .find((c) => c.startsWith(`${name}=`))
    ?.slice(name.length + 1);
}

export function hasXsrfCookie(): boolean {
  return cookie('XSRF-TOKEN') !== undefined;
}

/**
 * Session cookie auth (ADR-0009): Spring Security sets the XSRF-TOKEN cookie and wants it back as X-XSRF-TOKEN on
 * every mutation. Angular's HttpClient does this by itself; here it is one middleware.
 */
const xsrf: Middleware = {
  onRequest({ request }) {
    const token = cookie('XSRF-TOKEN');
    if (token && !['GET', 'HEAD', 'OPTIONS'].includes(request.method)) {
      request.headers.set('X-XSRF-TOKEN', decodeURIComponent(token));
    }
    return request;
  },
};

/** A 401 from any call means the session expired (S0-05). /auth/me and /auth/login answer 401 on purpose. */
const unauthorized: Middleware = {
  onResponse({ request, response }) {
    const isAuthProbe = request.url.includes('/auth/me') || request.url.includes('/auth/login');
    if (response.status === 401 && !isAuthProbe) {
      onUnauthorized();
    }
    return response;
  },
};

/**
 * The typed client for api/openapi.yaml (ADR-0011): paths, parameters and bodies are checked against the generated
 * `schema.d.ts`, so a URL that is not in the contract does not compile. The base URL is the page's own origin:
 * everything stays same-origin, which is what the session cookie needs.
 */
export const api = createClient<paths>({
  baseUrl: window.location.origin,
  credentials: 'same-origin',
  // looked up at call time, so a test can replace the global
  fetch: (request) => globalThis.fetch(request),
});
api.use(xsrf, unauthorized);

/** Turns openapi-fetch's `{ data, error, response }` into a value or a thrown {@link ApiError}. */
export async function call<T>(
  request: Promise<{ data?: T; error?: unknown; response: Response }>,
): Promise<T> {
  const { data, error, response } = await request;
  if (!response.ok) {
    const detail = (error as { detail?: unknown } | undefined)?.detail;
    throw new ApiError(response.status, typeof detail === 'string' ? detail : undefined);
  }
  return data as T;
}

/** The backend's own explanation when it gave one, otherwise the fallback. */
export function errorDetail(e: unknown, fallback: string): string {
  return e instanceof ApiError && e.detail ? e.detail : fallback;
}
