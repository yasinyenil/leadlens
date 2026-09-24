import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { Router } from '@angular/router';
import { catchError, throwError } from 'rxjs';
import { AuthStore } from './auth-store';

/**
 * A 401 from any call means the session expired: clear the store and send the operator to the login page
 * (S0-05 acceptance criterion). ≈ a DelegatingHandler that reacts to 401.
 */
export const unauthorizedInterceptor: HttpInterceptorFn = (request, next) => {
  const router = inject(Router);
  const auth = inject(AuthStore);

  return next(request).pipe(
    catchError((error: unknown) => {
      const isUnauthorized = error instanceof HttpErrorResponse && error.status === 401;
      // /auth/me and /auth/login answer 401 on purpose; the caller handles those.
      const isAuthProbe = request.url.includes('/auth/me') || request.url.includes('/auth/login');

      if (isUnauthorized && !isAuthProbe) {
        auth.clear();
        void router.navigate(['/login'], { queryParams: { returnUrl: router.url } });
      }
      return throwError(() => error);
    }),
  );
};
