import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { render } from '@testing-library/react';
import type { ReactNode } from 'react';
import { MemoryRouter } from 'react-router';
import { vi } from 'vitest';
import { TooltipProvider } from '@/components/ui/tooltip';

/** Renders a component with what every page of the app has around it: a router, a query cache and tooltips. */
export function renderApp(ui: ReactNode, { route = '/' }: { route?: string } = {}) {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <QueryClientProvider client={queryClient}>
      <TooltipProvider>
        <MemoryRouter initialEntries={[route]}>{ui}</MemoryRouter>
      </TooltipProvider>
    </QueryClientProvider>,
  );
}

interface Reply {
  status?: number;
  body?: unknown;
}

/**
 * Replaces `fetch` with canned answers, matched by "METHOD /path" (the query string is ignored). ≈ Angular's
 * HttpTestingController, or a stubbed HttpMessageHandler. Returns the mock, so a test can assert on the requests.
 */
export function stubApi(replies: Record<string, Reply | ((request: Request) => Reply)>) {
  const mock = vi.fn(async (request: Request) => {
    const key = `${request.method} ${new URL(request.url).pathname}`;
    const found = replies[key];
    if (!found) {
      throw new Error(`unexpected request: ${key}`);
    }
    const { status = 200, body } = typeof found === 'function' ? found(request) : found;
    return new Response(body === undefined ? null : JSON.stringify(body), {
      status,
      headers: { 'Content-Type': 'application/json' },
    });
  });
  vi.stubGlobal('fetch', mock);
  return mock;
}
