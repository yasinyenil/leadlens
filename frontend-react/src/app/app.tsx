import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { type ComponentType, Suspense, lazy, useEffect } from 'react';
import { BrowserRouter, Navigate, Outlet, Route, Routes } from 'react-router';
import { TooltipProvider } from '@/components/ui/tooltip';
import { AuthProvider } from '@/core/auth/auth-provider';
import { RequireAuth } from '@/core/auth/require-auth';
import { t } from '@/i18n';
import { Shell } from './shell';

// Server state (TanStack Query, ADR-0015) ≈ what the Angular app keeps in per-feature signal stores (ADR-0006):
// a query is cached by its key and refetched when the key changes. No retries: a failed call shows its message.
const queryClient = new QueryClient({
  defaultOptions: { queries: { retry: false, refetchOnWindowFocus: false, staleTime: 0 } },
});

/** Each feature is its own chunk, loaded when its route is first opened, ≈ Angular's `loadComponent`. */
const Login = lazy(() => import('@/features/login/login'));
const Dashboard = lazy(() => import('@/features/dashboard/dashboard'));
const Campaigns = lazy(() => import('@/features/campaigns/campaigns'));
const CampaignWizard = lazy(() => import('@/features/campaigns/campaign-wizard'));
const Leads = lazy(() => import('@/features/leads/leads'));
const Organization = lazy(() => import('@/features/organization/organization'));
const Review = lazy(() => import('@/features/review/review'));
const Imports = lazy(() => import('@/features/imports/imports'));
const Settings = lazy(() => import('@/features/settings/settings'));

function Page({ title, component: Component }: { title: string; component: ComponentType }) {
  useEffect(() => {
    document.title = `${title} · LeadLens`;
  }, [title]);
  return <Component />;
}

/** Everything except the login page needs a session (ADR-0009) and sits inside the shell, which stays mounted. */
function SignedIn() {
  return (
    <RequireAuth>
      <Shell>
        <Suspense fallback={null}>
          <Outlet />
        </Suspense>
      </Shell>
    </RequireAuth>
  );
}

export function App() {
  return (
    <QueryClientProvider client={queryClient}>
      <TooltipProvider>
        <BrowserRouter>
          <AuthProvider>
            <Suspense fallback={null}>
              <Routes>
                <Route path="/" element={<Navigate to="/dashboard" replace />} />
                <Route path="/login" element={<Page title={t('Sign in')} component={Login} />} />
                <Route element={<SignedIn />}>
                  <Route
                    path="/dashboard"
                    element={<Page title={t('Dashboard')} component={Dashboard} />}
                  />
                  <Route
                    path="/campaigns"
                    element={<Page title={t('Campaigns')} component={Campaigns} />}
                  />
                  <Route
                    path="/campaigns/new"
                    element={<Page title={t('New campaign')} component={CampaignWizard} />}
                  />
                  <Route path="/leads" element={<Page title={t('Leads')} component={Leads} />} />
                  <Route
                    path="/organizations/:id"
                    element={<Page title={t('Organization')} component={Organization} />}
                  />
                  <Route path="/review" element={<Page title={t('Review')} component={Review} />} />
                  <Route
                    path="/imports"
                    element={<Page title={t('Import')} component={Imports} />}
                  />
                  <Route
                    path="/settings"
                    element={<Page title={t('Settings')} component={Settings} />}
                  />
                </Route>
                <Route path="*" element={<Navigate to="/dashboard" replace />} />
              </Routes>
            </Suspense>
          </AuthProvider>
        </BrowserRouter>
      </TooltipProvider>
    </QueryClientProvider>
  );
}
