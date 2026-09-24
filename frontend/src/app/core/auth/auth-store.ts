import { Injectable, computed, inject, signal } from '@angular/core';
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

  private readonly currentUser = signal<CurrentUser | null>(null);
  private readonly checked = signal(false);

  readonly user = this.currentUser.asReadonly();
  readonly isAuthenticated = computed(() => this.currentUser() !== null);
  /** True once the session has been probed at least once, so the guard does not redirect too early. */
  readonly sessionChecked = this.checked.asReadonly();

  async login(username: string, password: string): Promise<void> {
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

  clear(): void {
    this.currentUser.set(null);
    this.checked.set(true);
  }
}
