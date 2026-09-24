import { ChangeDetectionStrategy, Component, signal } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { MatListModule } from '@angular/material/list';
import { MatSidenavModule } from '@angular/material/sidenav';
import { MatToolbarModule } from '@angular/material/toolbar';
import { RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';

interface NavItem {
  readonly path: string;
  readonly label: string;
  readonly icon: string;
}

/**
 * Application shell: toolbar, side navigation and footer attribution (docs/11).
 *
 * <p>Standalone component with OnPush change detection and signals for state (CLAUDE.md). The app is zoneless, so
 * state that the template reads must be a signal.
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
  protected readonly navItems: readonly NavItem[] = [
    { path: '/dashboard', label: 'Dashboard', icon: 'dashboard' },
    { path: '/campaigns', label: 'Campaigns', icon: 'campaign' },
    { path: '/leads', label: 'Leads', icon: 'business_center' },
    { path: '/review', label: 'Review', icon: 'fact_check' },
    { path: '/settings', label: 'Settings', icon: 'settings' },
  ];

  protected readonly sidenavOpen = signal(true);

  protected toggleSidenav(): void {
    this.sidenavOpen.update((open) => !open);
  }
}
