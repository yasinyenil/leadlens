import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { MatListModule } from '@angular/material/list';
import { MatSidenavModule } from '@angular/material/sidenav';
import { MatToolbarModule } from '@angular/material/toolbar';
import { Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { AuthStore } from './core/auth/auth-store';

interface NavItem {
  readonly path: string;
  readonly label: string;
  readonly icon: string;
}

/**
 * Application shell: toolbar, side navigation and footer attribution (docs/11).
 *
 * <p>The chrome only appears for a signed-in operator, so the login page fills the window.
 */
@Component({
  selector: 'app-root',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    RouterOutlet,
    RouterLink,
    RouterLinkActive,
    MatToolbarModule,
    MatSidenavModule,
    MatListModule,
    MatIconModule,
    MatButtonModule,
  ],
  templateUrl: './app.html',
  styleUrl: './app.scss',
})
export class App {
  private readonly auth = inject(AuthStore);
  private readonly router = inject(Router);

  protected readonly navItems: readonly NavItem[] = [
    { path: '/dashboard', label: 'Dashboard', icon: 'dashboard' },
    { path: '/campaigns', label: 'Campaigns', icon: 'campaign' },
    { path: '/leads', label: 'Leads', icon: 'business_center' },
    { path: '/review', label: 'Review', icon: 'fact_check' },
    { path: '/imports', label: 'Import', icon: 'upload_file' },
    { path: '/settings', label: 'Settings', icon: 'settings' },
  ];

  protected readonly sidenavOpen = signal(true);
  protected readonly signedIn = this.auth.isAuthenticated;
  protected readonly user = this.auth.user;

  protected toggleSidenav(): void {
    this.sidenavOpen.update((open) => !open);
  }

  protected async signOut(): Promise<void> {
    await this.auth.logout();
    await this.router.navigate(['/login']);
  }
}
