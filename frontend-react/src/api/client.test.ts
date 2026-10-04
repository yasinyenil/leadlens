import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { stubApi } from '@/test-support';
import { ApiError, api, call, errorDetail, setUnauthorizedHandler } from './client';

describe('api client', () => {
  beforeEach(() => {
    document.cookie = 'XSRF-TOKEN=token-1';
  });

  afterEach(() => {
    document.cookie = 'XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT';
    setUnauthorizedHandler(() => {});
  });

  it('call_mutation_sendsTheXsrfTokenFromTheCookie', async () => {
    const fetch = stubApi({ 'POST /api/v1/auth/logout': { status: 204 } });

    await call(api.POST('/api/v1/auth/logout'));

    expect(fetch.mock.calls[0][0].headers.get('X-XSRF-TOKEN')).toBe('token-1');
  });

  it('call_read_sendsNoXsrfToken', async () => {
    const fetch = stubApi({ 'GET /api/v1/campaigns/regions': { body: [] } });

    await call(api.GET('/api/v1/campaigns/regions'));

    expect(fetch.mock.calls[0][0].headers.get('X-XSRF-TOKEN')).toBeNull();
  });

  it('call_problemResponse_throwsItsStatusAndDetail', async () => {
    stubApi({
      'POST /api/v1/campaigns/7/runs': {
        status: 409,
        body: { title: 'Conflict', detail: 'The campaign is already running' },
      },
    });

    const failure = await call(
      api.POST('/api/v1/campaigns/{id}/runs', { params: { path: { id: '7' } } }),
    ).catch((e: unknown) => e);

    expect(failure).toBeInstanceOf(ApiError);
    expect((failure as ApiError).status).toBe(409);
    expect(errorDetail(failure, 'fallback')).toBe('The campaign is already running');
    expect(errorDetail(new Error('network'), 'fallback')).toBe('fallback');
  });

  it('call_expiredSession_tellsTheAuthProvider', async () => {
    const expired = vi.fn();
    setUnauthorizedHandler(expired);
    stubApi({ 'GET /api/v1/stats': { status: 401 } });

    await call(api.GET('/api/v1/stats')).catch(() => {});

    expect(expired).toHaveBeenCalledOnce();
  });

  it('call_sessionProbe_isAllowedToAnswer401', async () => {
    const expired = vi.fn();
    setUnauthorizedHandler(expired);
    stubApi({ 'GET /api/v1/auth/me': { status: 401 } });

    await call(api.GET('/api/v1/auth/me')).catch(() => {});

    expect(expired).not.toHaveBeenCalled();
  });
});
