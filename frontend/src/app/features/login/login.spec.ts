import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { render, screen } from '@testing-library/angular';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { BASE_PATH } from '../../api/variables';
import { Login } from './login';

describe('Login page', () => {
  const renderLogin = () =>
    render(Login, {
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        { provide: BASE_PATH, useValue: '' },
      ],
    });

  beforeEach(() => {
    document.cookie = 'XSRF-TOKEN=test'; // AuthStore covers the fresh-browser case
  });

  afterEach(() => {
    document.cookie = 'XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT';
  });

  it('asks for a username and a password', async () => {
    await renderLogin();

    expect(screen.getByLabelText(/username/i)).toBeTruthy();
    expect(screen.getByLabelText(/password/i)).toBeTruthy();
    expect(screen.getByRole('button', { name: /sign in/i })).toBeTruthy();
  });

  it('navigates to the requested page after a successful login', async () => {
    await renderLogin();
    const router = TestBed.inject(Router);
    const navigate = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);

    await userEvent.type(screen.getByLabelText(/username/i), 'operator');
    await userEvent.type(screen.getByLabelText(/password/i), 'secret');
    await userEvent.click(screen.getByRole('button', { name: /sign in/i }));

    TestBed.inject(HttpTestingController)
      .expectOne('/api/v1/auth/login')
      .flush({ username: 'operator', roles: ['ROLE_ADMIN'] });

    await vi.waitFor(() => expect(navigate).toHaveBeenCalledWith('/dashboard'));
  });

  it('shows one neutral error for wrong credentials', async () => {
    await renderLogin();

    await userEvent.type(screen.getByLabelText(/username/i), 'operator');
    await userEvent.type(screen.getByLabelText(/password/i), 'wrong');
    await userEvent.click(screen.getByRole('button', { name: /sign in/i }));

    TestBed.inject(HttpTestingController)
      .expectOne('/api/v1/auth/login')
      .flush('Unauthorized', { status: 401, statusText: 'Unauthorized' });

    expect(await screen.findByRole('alert')).toBeTruthy();
    expect(screen.getByRole('alert').textContent).toContain('Invalid username or password');
  });
});
