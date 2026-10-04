import { useQuery } from '@tanstack/react-query';
import { api, call } from '@/api/client';

/** The campaigns for the pickers on the dashboard, leads, review and import pages: the first page, oldest first. */
export function useCampaigns() {
  return useQuery({
    queryKey: ['campaigns', 'picker'],
    queryFn: async () => (await call(api.GET('/api/v1/campaigns'))).items ?? [],
  });
}
