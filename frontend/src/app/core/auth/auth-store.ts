import { DOCUMENT, Injectable, computed, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { AuthControllerService } from '../../api/api/auth-controller.service';
import { CurrentUser } from '../../api/model/current-user';

/**
 * Signal-based session store (ADR-0006, ADR-0009). ≈ a small state service registered as a singleton.
 *
 * The session itself lives in the JSESSIONID cookie, so this only mirrors who is signed in.
 */
@Injectable({ providedIn: 'root' })
export class AuthStore {
  private readonly api = inject(AuthControllerService);
  private readonly document = inject(DOCUMENT);

  private readonly currentUser = signal<CurrentUser | null>(null);
  private readonly checked = signal(false);

  readonly user = this.currentUser.asReadonly();
  readonly isAuthenticated = computed(() => this.currentUser() !== null);
  /** True once the session has been probed at least once, so the guard does not redirect too early. */
  readonly sessionChecked = this.checked.asReadonly();

  async login(username: string, password: string): Promise<void> {
    // only awaited when needed, so an ordinary login is sent without an extra round trip
    if (!this.hasXsrfCookie()) {
      await this.refresh();
    }
    const user = await firstValueFrom(this.api.login({ username, password }));
    this.currentUser.set(user);
    this.checked.set(true);
  }

  async logout(): Promise<void> {
    try {
      await firstValueFrom(this.api.logout());
    } finally {
      this.clear();
    }
  }

  /** Asks the backend whether a session cookie is still valid. Returns false on 401. */
  async refresh(): Promise<boolean> {
    try {
      this.currentUser.set(await firstValueFrom(this.api.me()));
      return true;
    } catch {
      this.currentUser.set(null);
      return false;
    } finally {
      this.checked.set(true);
    }
  }

  /**
   * Login is a POST, so Spring Security wants the XSRF token with it (ADR-0009), and the token only exists once the
   * backend has answered something and set the XSRF-TOKEN cookie. Opening /login directly in a fresh browser skips
   * the guard's /auth/me probe, so without this the first attempt always failed as "invalid password" and only the
   * second one worked. One /auth/me probe fixes it; its 401 is expected and sets the cookie.
   */
  private hasXsrfCookie(): boolean {
    return this.document.cookie.split(';').some((c) => c.trim().startsWith('XSRF-TOKEN='));
  }

  clear(): void {
    this.currentUser.set(null);
    this.checked.set(true);
  }
}
