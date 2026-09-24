import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import {
  HttpTestingController,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { beforeEach, describe, expect, it } from 'vitest';
import { AuthStore } from './auth-store';
import { BASE_PATH } from '../../api/variables';

describe('AuthStore', () => {
  let store: AuthStore;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), { provide: BASE_PATH, useValue: '' }],
    });
    store = TestBed.inject(AuthStore);
    http = TestBed.inject(HttpTestingController);
  });

  it('starts signed out', () => {
    expect(store.isAuthenticated()).toBe(false);
    expect(store.sessionChecked()).toBe(false);
  });

  it('stores the operator after a successful login', async () => {
    const login = store.login('operator', 'secret');
    http
      .expectOne({ method: 'POST', url: '/api/v1/auth/login' })
      .flush({ username: 'operator', roles: ['ROLE_ADMIN'] });
    await login;

    expect(store.isAuthenticated()).toBe(true);
    expect(store.user()?.username).toBe('operator');
  });

  it('reports no session when /auth/me answers 401', async () => {
    const refresh = store.refresh();
    http
      .expectOne('/api/v1/auth/me')
      .flush('Unauthorized', { status: 401, statusText: 'Unauthorized' });
    const hasSession = await refresh;

    expect(hasSession).toBe(false);
    expect(store.isAuthenticated()).toBe(false);
    expect(store.sessionChecked()).toBe(true);
  });

  it('clears the operator on logout', async () => {
    const login = store.login('operator', 'secret');
    http.expectOne('/api/v1/auth/login').flush({ username: 'operator', roles: [] });
    await login;

    const logout = store.logout();
    http.expectOne('/api/v1/auth/logout').flush(null);
    await logout;

    expect(store.isAuthenticated()).toBe(false);
  });
});
