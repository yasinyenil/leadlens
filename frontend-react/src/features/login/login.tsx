import { type FormEvent, useState } from 'react';
import { useNavigate, useSearchParams } from 'react-router';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { ApiError } from '@/api/client';
import { useAuth } from '@/core/auth/auth-context';
import { t } from '@/i18n';
import { ErrorText } from '@/shared/ui/feedback';
import { Field } from '@/shared/ui/field';

/** Login page (docs/11): username, password, error state. */
export default function Login() {
  const auth = useAuth();
  const navigate = useNavigate();
  const [search] = useSearchParams();
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  const submit = async (event: FormEvent) => {
    event.preventDefault();
    if (!username || !password || submitting) {
      return;
    }
    setSubmitting(true);
    setError(null);
    try {
      await auth.login(username, password);
      await navigate(search.get('returnUrl') ?? '/dashboard');
    } catch (e) {
      // Never say which half was wrong, mirroring the backend. 429: the backend's brute-force lockout.
      setError(
        e instanceof ApiError && e.status === 429
          ? t('Too many failed sign-ins. Try again in a few minutes.')
          : t('Invalid username or password.'),
      );
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div className="flex min-h-screen items-center justify-center p-4">
      <Card className="w-full max-w-sm">
        <CardHeader>
          <CardTitle className="text-lg">{t('Sign in to LeadLens')}</CardTitle>
        </CardHeader>
        <CardContent>
          <form className="grid gap-4" onSubmit={(event) => void submit(event)}>
            <Field label={t('Username')}>
              {(id) => (
                <Input
                  id={id}
                  autoComplete="username"
                  value={username}
                  onChange={(event) => setUsername(event.target.value)}
                />
              )}
            </Field>
            <Field label={t('Password')}>
              {(id) => (
                <Input
                  id={id}
                  type="password"
                  autoComplete="current-password"
                  value={password}
                  onChange={(event) => setPassword(event.target.value)}
                />
              )}
            </Field>
            <ErrorText>{error}</ErrorText>
            <Button type="submit" disabled={submitting}>
              {t('Sign in')}
            </Button>
          </form>
        </CardContent>
      </Card>
    </div>
  );
}
