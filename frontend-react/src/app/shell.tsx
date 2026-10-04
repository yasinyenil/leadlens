import { cn } from 'cn';
import {
  BriefcaseBusinessIcon,
  ClipboardCheckIcon,
  LanguagesIcon,
  LayoutDashboardIcon,
  type LucideIcon,
  MegaphoneIcon,
  MenuIcon,
  SettingsIcon,
  UploadIcon,
} from 'lucide-react';
import { type ReactNode, useState } from 'react';
import { NavLink, useNavigate } from 'react-router';
import { Button } from '@/components/ui/button';
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuTrigger,
} from '@/components/ui/dropdown-menu';
import { useAuth } from '@/core/auth/auth-context';
import { activeLocale, t } from '@/i18n';
import { switchLocale } from '@/locale';

interface NavItem {
  readonly path: string;
  readonly label: string;
  readonly icon: LucideIcon;
}

/**
 * Application shell: top bar, side navigation and footer attribution (docs/11). Only the signed-in pages are
 * wrapped in it, so the login page fills the window.
 */
export function Shell({ children }: { children: ReactNode }) {
  const { user, logout } = useAuth();
  const navigate = useNavigate();
  const [navOpen, setNavOpen] = useState(true);

  const navItems: readonly NavItem[] = [
    { path: '/dashboard', label: t('Dashboard'), icon: LayoutDashboardIcon },
    { path: '/campaigns', label: t('Campaigns'), icon: MegaphoneIcon },
    { path: '/leads', label: t('Leads'), icon: BriefcaseBusinessIcon },
    { path: '/review', label: t('Review'), icon: ClipboardCheckIcon },
    { path: '/imports', label: t('Import'), icon: UploadIcon },
    { path: '/settings', label: t('Settings'), icon: SettingsIcon },
  ];

  const signOut = async () => {
    await logout();
    await navigate('/login');
  };

  return (
    <div className="flex h-screen flex-col">
      <header className="z-10 flex h-14 shrink-0 items-center gap-2 border-b bg-background px-3">
        <Button
          variant="ghost"
          size="icon"
          aria-label={t('Toggle navigation')}
          aria-expanded={navOpen}
          onClick={() => setNavOpen((open) => !open)}
        >
          <MenuIcon />
        </Button>
        <span className="text-base font-semibold tracking-tight">LeadLens</span>
        <span className="flex-1" />
        <DropdownMenu>
          <DropdownMenuTrigger asChild>
            <Button variant="ghost" aria-label={t('Language')}>
              <LanguagesIcon />
              {activeLocale() === 'de' ? 'DE' : 'EN'}
            </Button>
          </DropdownMenuTrigger>
          <DropdownMenuContent align="end">
            <DropdownMenuItem lang="de" onSelect={() => switchLocale('de')}>
              Deutsch
            </DropdownMenuItem>
            <DropdownMenuItem lang="en" onSelect={() => switchLocale('en')}>
              English
            </DropdownMenuItem>
          </DropdownMenuContent>
        </DropdownMenu>
        <span className="text-sm text-muted-foreground">{user?.username}</span>
        <Button variant="ghost" onClick={() => void signOut()}>
          {t('Sign out')}
        </Button>
      </header>

      <div className="flex min-h-0 flex-1">
        {navOpen && (
          <nav className="w-60 shrink-0 overflow-y-auto border-r p-2">
            <ul className="grid gap-1">
              {navItems.map((item) => (
                <li key={item.path}>
                  <NavLink
                    to={item.path}
                    className={({ isActive }) =>
                      cn(
                        'flex items-center gap-3 rounded-lg px-3 py-2 text-sm font-medium transition-colors hover:bg-muted',
                        isActive ? 'bg-muted text-foreground' : 'text-muted-foreground',
                      )
                    }
                  >
                    <item.icon className="size-4" aria-hidden="true" />
                    {item.label}
                  </NavLink>
                </li>
              ))}
            </ul>
          </nav>
        )}

        <div className="flex min-w-0 flex-1 flex-col overflow-y-auto">
          <main className="flex-1 space-y-4 p-6">{children}</main>
          <footer className="border-t px-6 py-3 text-xs text-muted-foreground">
            {t(
              'Contains data © OpenStreetMap contributors (ODbL) · Job data: Bundesagentur für Arbeit',
            )}
          </footer>
        </div>
      </div>
    </div>
  );
}
