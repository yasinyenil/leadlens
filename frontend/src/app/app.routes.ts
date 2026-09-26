import { Routes } from '@angular/router';
import { authGuard } from './core/auth/auth-guard';

/**
 * Lazy feature routes (docs/11). `loadComponent` splits each feature into its own chunk,
 * ≈ lazy-loaded areas in an SPA router. Everything except the login page needs a session (ADR-0009).
 */
export const routes: Routes = [
  { path: '', pathMatch: 'full', redirectTo: 'dashboard' },
  {
    path: 'login',
    title: 'Sign in · LeadLens',
    loadComponent: () => import('./features/login/login').then((m) => m.Login),
  },
  {
    path: 'dashboard',
    title: 'Dashboard · LeadLens',
    canActivate: [authGuard],
    loadComponent: () => import('./features/dashboard/dashboard').then((m) => m.Dashboard),
  },
  {
    path: 'campaigns',
    title: 'Campaigns · LeadLens',
    canActivate: [authGuard],
    loadComponent: () => import('./features/campaigns/campaigns').then((m) => m.Campaigns),
  },
  {
    path: 'campaigns/new',
    title: 'New campaign · LeadLens',
    canActivate: [authGuard],
    loadComponent: () =>
      import('./features/campaigns/campaign-wizard').then((m) => m.CampaignWizard),
  },
  {
    path: 'leads',
    title: 'Leads · LeadLens',
    canActivate: [authGuard],
    loadComponent: () => import('./features/leads/leads').then((m) => m.Leads),
  },
  {
    // The leads table links here, so the route takes the organization id and binds it to the component input.
    path: 'organizations/:id',
    title: 'Organization · LeadLens',
    canActivate: [authGuard],
    loadComponent: () => import('./features/organization/organization').then((m) => m.Organization),
  },
  {
    path: 'review',
    title: 'Review · LeadLens',
    canActivate: [authGuard],
    loadComponent: () => import('./features/review/review').then((m) => m.Review),
  },
  {
    path: 'imports',
    title: 'Import · LeadLens',
    canActivate: [authGuard],
    loadComponent: () => import('./features/imports/imports').then((m) => m.Imports),
  },
  {
    path: 'settings',
    title: 'Settings · LeadLens',
    canActivate: [authGuard],
    loadComponent: () => import('./features/settings/settings').then((m) => m.Settings),
  },
  { path: '**', redirectTo: 'dashboard' },
];
