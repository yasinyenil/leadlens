import { screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { Route, Routes } from 'react-router';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { AuthProvider } from '@/core/auth/auth-provider';
import { RequireAuth } from '@/core/auth/require-auth';
import { renderApp, stubApi } from '@/test-support';
import Login from './login';

function renderLogin(route = '/login') {
  renderApp(
    <AuthProvider>
      <Routes>
        <Route path="/login" element={<Login />} />
        <Route path="/dashboard" element={<p>dashboard page</p>} />
        <Route
          path="/leads"
          element={
            <RequireAuth>
              <p>leads page</p>
            </RequireAuth>
          }
        />
      </Routes>
    </AuthProvider>,
    { route },
  );
}

const signIn = async (password: string) => {
  await userEvent.type(screen.getByLabelText('Username'), 'operator');
  await userEvent.type(screen.getByLabelText('Password'), password);
  await userEvent.click(screen.getByRole('button', { name: 'Sign in' }));
};

describe('Login', () => {
  beforeEach(() => {
    document.cookie = 'XSRF-TOKEN=test';
  });

  afterEach(() => {
    document.cookie = 'XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT';
  });

  it('asks for a username and a password', () => {
    renderLogin();

    expect(screen.getByLabelText('Username')).toBeInTheDocument();
    expect(screen.getByLabelText('Password')).toHaveAttribute('type', 'password');
    expect(screen.getByRole('button', { name: 'Sign in' })).toBeInTheDocument();
  });

  it('goes to the dashboard after a successful login', async () => {
    const fetch = stubApi({
      'POST /api/v1/auth/login': { body: { username: 'operator', roles: ['ROLE_ADMIN'] } },
    });
    renderLogin();

    await signIn('secret');

    expect(await screen.findByText('dashboard page')).toBeInTheDocument();
    expect(await fetch.mock.calls[0][0].json()).toEqual({
      username: 'operator',
      password: 'secret',
    });
  });

  it('shows one neutral error for wrong credentials', async () => {
    stubApi({ 'POST /api/v1/auth/login': { status: 401 } });
    renderLogin();

    await signIn('wrong');

    expect(await screen.findByRole('alert')).toHaveTextContent('Invalid username or password.');
  });

  it('says so when the backend locks out after too many failures', async () => {
    stubApi({ 'POST /api/v1/auth/login': { status: 429 } });
    renderLogin();

    await signIn('wrong');

    expect(await screen.findByRole('alert')).toHaveTextContent('Too many failed sign-ins.');
  });

  it('probes the session first in a fresh browser, so the login carries an XSRF token', async () => {
    document.cookie = 'XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT';
    const fetch = stubApi({
      'GET /api/v1/auth/me': { status: 401 },
      'POST /api/v1/auth/login': { body: { username: 'operator' } },
    });
    renderLogin();

    await signIn('secret');

    expect(await screen.findByText('dashboard page')).toBeInTheDocument();
    expect(fetch.mock.calls.map(([request]) => new URL(request.url).pathname)).toEqual([
      '/api/v1/auth/me',
      '/api/v1/auth/login',
    ]);
  });

  it('sends an anonymous visitor to the login page and back to where they wanted to go', async () => {
    stubApi({
      'GET /api/v1/auth/me': { status: 401 },
      'POST /api/v1/auth/login': { body: { username: 'operator' } },
    });
    renderLogin('/leads');

    expect(await screen.findByRole('button', { name: 'Sign in' })).toBeInTheDocument();
    await signIn('secret');

    expect(await screen.findByText('leads page')).toBeInTheDocument();
  });
});
