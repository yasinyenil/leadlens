import { Routes } from '@angular/router';

/**
 * Lazy feature routes (docs/11). `loadComponent` splits each feature into its own chunk,
 * ≈ lazy-loaded areas in an SPA router.
 */
export const routes: Routes = [
  { path: '', pathMatch: 'full', redirectTo: 'dashboard' },
  {
    path: 'dashboard',
    title: 'Dashboard · LeadLens',
    loadComponent: () => import('./features/dashboard/dashboard').then((m) => m.Dashboard),
  },
  {
    path: 'campaigns',
    title: 'Campaigns · LeadLens',
    loadComponent: () => import('./features/campaigns/campaigns').then((m) => m.Campaigns),
  },
  {
    path: 'leads',
    title: 'Leads · LeadLens',
    loadComponent: () => import('./features/leads/leads').then((m) => m.Leads),
  },
  {
    path: 'review',
    title: 'Review · LeadLens',
    loadComponent: () => import('./features/review/review').then((m) => m.Review),
  },
  {
    path: 'settings',
    title: 'Settings · LeadLens',
    loadComponent: () => import('./features/settings/settings').then((m) => m.Settings),
  },
  { path: '**', redirectTo: 'dashboard' },
];
