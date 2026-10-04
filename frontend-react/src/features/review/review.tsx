import { useQuery, useQueryClient } from '@tanstack/react-query';
import { cn } from 'cn';
import { CheckIcon, CircleCheckIcon, CombineIcon, ListChecksIcon, SplitIcon } from 'lucide-react';
import { useState } from 'react';
import { Link } from 'react-router';
import { type Schemas, api, call } from '@/api/client';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Card, CardContent } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from '@/components/ui/table';
import { Tabs, TabsContent, TabsList, TabsTrigger } from '@/components/ui/tabs';
import { t } from '@/i18n';
import { ErrorText, LoadingBar, Notice, PageTitle, Tip } from '@/shared/ui/feedback';
import { Field, SelectField } from '@/shared/ui/field';
import { MultiSelect } from '@/shared/ui/multi-select';
import { PAGE_SIZES, Pager } from '@/shared/ui/pager';
import { useCampaigns } from '@/shared/use-campaigns';

type MergeCandidate = Schemas['MergeCandidate'];
type UnclassifiedOrganization = Schemas['UnclassifiedOrganization'];

/** One line of the side-by-side comparison: the same field of both companies, and whether they agree. */
interface Comparison {
  field: string;
  left: string;
  right: string;
  same: boolean;
}

function line(field: string, left: string | undefined, right: string | undefined): Comparison {
  const a = (left ?? '').trim();
  const b = (right ?? '').trim();
  return {
    field,
    left: a || '—',
    right: b || '—',
    same: a !== '' && a.toLowerCase() === b.toLowerCase(),
  };
}

/** The two companies field by field, so a difference is seen rather than searched for. */
export function comparison(candidate: MergeCandidate): Comparison[] {
  const { left, right } = candidate;
  const rows = [
    line(t('Name'), left?.name, right?.name),
    line(t('Address'), left?.address, right?.address),
    line(t('Website'), left?.domain, right?.domain),
    line(t('Register'), left?.register, right?.register),
    line(t('Phone'), left?.phones?.join(', '), right?.phones?.join(', ')),
    line(t('Sources'), left?.sources?.join(', '), right?.sources?.join(', ')),
  ];
  // A field neither side knows says nothing about the decision.
  return rows.filter((row) => row.left !== '—' || row.right !== '—');
}

function slice<T>(rows: readonly T[], page: number, size: number): T[] {
  return rows.slice((page - 1) * size, page * size);
}

function pageCount(rows: readonly unknown[], size: number): number {
  return Math.max(1, Math.ceil(rows.length / size));
}

function Count({ value }: { value: number }) {
  return (
    <span className="rounded-full bg-muted px-1.5 text-xs text-muted-foreground tabular-nums">
      {value}
    </span>
  );
}

/**
 * The two decisions only a person can make (docs/11): which category a company belongs to when the model could not
 * tell (S2-03), and whether two companies that look alike are the same one (S2-05).
 *
 * <p>Each queue is a tab that says how much work is left (S3-17), the categorisation is a table that can be worked
 * down row by row, and a pair is compared field by field with the agreements marked, so the decision is visible
 * instead of hunted for.
 */
export default function Review() {
  const queryClient = useQueryClient();
  const campaigns = useCampaigns();
  const [chosenCampaign, setChosenCampaign] = useState<string | null>(null);
  /** The codes picked per organization, until "Assign" is pressed. */
  const [picked, setPicked] = useState<Record<string, string[]>>({});
  /** The pair being merged or rejected, so its buttons cannot be pressed twice. */
  const [deciding, setDeciding] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  /** Both queues are answered in one piece, so they are paged here, by the same pager as every other list. */
  const [search, setSearch] = useState('');
  const [queuePage, setQueuePage] = useState(1);
  const [queuePageSize, setQueuePageSize] = useState<number>(PAGE_SIZES[0]);
  const [duplicatesPage, setDuplicatesPage] = useState(1);
  const [duplicatesPageSize, setDuplicatesPageSize] = useState<number>(PAGE_SIZES[0]);

  // until one is chosen, the newest campaign, like everywhere else: the oldest is usually the abandoned experiment
  const campaignId = chosenCampaign ?? campaigns.data?.at(-1)?.id ?? null;

  const queueKey = ['review-queue', campaignId];
  const queue = useQuery({
    queryKey: queueKey,
    enabled: campaignId !== null,
    queryFn: async () => {
      const [categories, rows] = await Promise.all([
        call(api.GET('/api/v1/campaigns/{id}/taxonomy', { params: { path: { id: campaignId! } } })),
        call(
          api.GET('/api/v1/review/unclassified', {
            params: { query: { campaignId: campaignId! } },
          }),
        ),
      ]);
      return { categories, rows };
    },
  });
  const duplicatesKey = ['merge-candidates'];
  const duplicates = useQuery({
    queryKey: duplicatesKey,
    queryFn: () => call(api.GET('/api/v1/review/merge-candidates')),
  });

  const categories = queue.data?.categories ?? [];
  const rows = queue.data?.rows ?? [];
  const pairs = duplicates.data ?? [];
  const loading = queue.isFetching;

  const needle = search.trim().toLowerCase();
  const matching = needle
    ? rows.filter((row) =>
        [row.name, row.city, row.description].some((value) =>
          (value ?? '').toLowerCase().includes(needle),
        ),
      )
    : rows;
  // Deciding the last row of a page must not leave the operator staring at an empty one.
  const shownQueuePage = Math.min(queuePage, pageCount(matching, queuePageSize));
  const shownDuplicatesPage = Math.min(duplicatesPage, pageCount(pairs, duplicatesPageSize));
  const visibleQueue = slice(matching, shownQueuePage, queuePageSize);
  const visibleDuplicates = slice(pairs, shownDuplicatesPage, duplicatesPageSize);

  const selectCampaign = (id: string) => {
    setChosenCampaign(id);
    setError(null);
    setNotice(null);
    setPicked({});
    setQueuePage(1);
  };

  const assign = async (organization: UnclassifiedOrganization) => {
    const codes = picked[organization.organizationId ?? ''] ?? [];
    if (!campaignId || codes.length === 0) {
      return;
    }
    setError(null);
    try {
      await call(
        api.PUT('/api/v1/organizations/{id}/categories', {
          params: { path: { id: organization.organizationId! } },
          body: { campaignId, codes },
        }),
      );
      queryClient.setQueryData<typeof queue.data>(
        queueKey,
        (current) =>
          current && {
            ...current,
            rows: current.rows.filter((r) => r.organizationId !== organization.organizationId),
          },
      );
      setNotice(t('{name} is sorted.', { name: organization.name }));
    } catch {
      setError(t('{name} could not be sorted.', { name: organization.name }));
    }
  };

  const decide = async (candidate: MergeCandidate, decision: 'merge' | 'reject') => {
    const id = candidate.id!;
    const names = t('{left} and {right}', {
      left: candidate.left?.name,
      right: candidate.right?.name,
    });
    setDeciding(id);
    setError(null);
    try {
      if (decision === 'merge') {
        await call(
          api.POST('/api/v1/review/merge-candidates/{id}:merge', { params: { path: { id } } }),
        );
        setNotice(t('{names} are now one company.', { names }));
        // a merge can make other pairs of the merged company obsolete, so the queue is fetched again
        await queryClient.invalidateQueries({ queryKey: duplicatesKey });
      } else {
        await call(
          api.POST('/api/v1/review/merge-candidates/{id}:reject', { params: { path: { id } } }),
        );
        setNotice(t('{names} stay apart.', { names }));
        queryClient.setQueryData<MergeCandidate[]>(duplicatesKey, (current) =>
          current?.filter((row) => row.id !== id),
        );
      }
    } catch {
      setError(
        t('{names} could not be decided. Somebody else may have decided them already.', { names }),
      );
      await queryClient.invalidateQueries({ queryKey: duplicatesKey });
    } finally {
      setDeciding(null);
    }
  };

  const queuePager = (
    <Pager
      label={t('Companies to categorize')}
      count={visibleQueue.length}
      page={shownQueuePage}
      pageSize={queuePageSize}
      total={matching.length}
      onPageChange={setQueuePage}
      onPageSizeChange={(size) => {
        setQueuePageSize(size);
        setQueuePage(1);
      }}
    />
  );
  const duplicatesPager = (
    <Pager
      label={t('Possible duplicates')}
      count={visibleDuplicates.length}
      page={shownDuplicatesPage}
      pageSize={duplicatesPageSize}
      total={pairs.length}
      onPageChange={setDuplicatesPage}
      onPageSizeChange={(size) => {
        setDuplicatesPageSize(size);
        setDuplicatesPage(1);
      }}
    />
  );

  return (
    <>
      <div className="flex flex-wrap items-end gap-6">
        <PageTitle>{t('Review')}</PageTitle>
        <SelectField
          className="w-72"
          label={t('Campaign')}
          value={campaignId ?? ''}
          onChange={selectCampaign}
          options={(campaigns.data ?? []).map((c) => ({ value: c.id!, label: c.name ?? '' }))}
        />
      </div>

      {loading && <LoadingBar label={t('Loading the review queue')} />}
      <ErrorText>
        {error ??
          (campaigns.isError
            ? t('The campaigns could not be loaded.')
            : queue.isError
              ? t('The review queue could not be loaded.')
              : duplicates.isError
                ? t('The possible duplicates could not be loaded.')
                : null)}
      </ErrorText>
      {notice && (
        <Notice className="flex items-center gap-1.5">
          <CircleCheckIcon className="size-4" aria-hidden="true" />
          {notice}
        </Notice>
      )}

      <Tabs defaultValue="queue">
        <TabsList>
          <TabsTrigger value="queue">
            {t('Not categorized')} <Count value={rows.length} />
          </TabsTrigger>
          <TabsTrigger value="duplicates">
            {t('Possible duplicates')} <Count value={pairs.length} />
          </TabsTrigger>
        </TabsList>

        <TabsContent value="queue" className="grid gap-3 pt-2">
          {queue.isSuccess && categories.length === 0 ? (
            <p className="text-sm text-muted-foreground">
              {t(
                "This campaign has no categories, so nothing can be sorted. Add them in the campaign's settings, then the model sorts what it can and only the rest lands here.",
              )}
            </p>
          ) : queue.isSuccess && rows.length === 0 ? (
            <p className="flex items-center gap-1.5 text-sm text-muted-foreground">
              <ListChecksIcon className="size-4" aria-hidden="true" />
              {t('Nothing to review: every company of this campaign fits a category.')}
            </p>
          ) : rows.length > 0 ? (
            <>
              <p className="text-sm text-muted-foreground">
                {t(
                  'The model could not place these companies. What you pick here is a decision: the model never overwrites it.',
                )}
              </p>
              <Field label={t('Find in this queue')} className="max-w-sm">
                {(id) => (
                  <Input
                    id={id}
                    type="search"
                    value={search}
                    onChange={(event) => {
                      setSearch(event.target.value);
                      setQueuePage(1);
                    }}
                  />
                )}
              </Field>
              {queuePager}
              <Table>
                <TableHeader>
                  <TableRow>
                    <TableHead>{t('Company')}</TableHead>
                    <TableHead>{t('City')}</TableHead>
                    <TableHead>{t('Categories')}</TableHead>
                    <TableHead>
                      <span className="sr-only">{t('Assign')}</span>
                    </TableHead>
                  </TableRow>
                </TableHeader>
                <TableBody>
                  {visibleQueue.map((row) => {
                    const codes = picked[row.organizationId ?? ''] ?? [];
                    return (
                      <TableRow key={row.organizationId}>
                        <TableCell className="max-w-md whitespace-normal">
                          <Link
                            to={`/organizations/${row.organizationId}`}
                            className="font-medium underline-offset-4 hover:underline"
                          >
                            {row.name}
                          </Link>
                          {row.description && (
                            <span
                              className="line-clamp-1 text-xs text-muted-foreground"
                              title={row.description}
                            >
                              {row.description}
                            </span>
                          )}
                        </TableCell>
                        <TableCell>{row.city ?? '—'}</TableCell>
                        <TableCell>
                          <MultiSelect
                            className="w-64 justify-start"
                            label={t('Categories for {name}', { name: row.name })}
                            placeholder={t('Pick categories')}
                            values={codes}
                            onChange={(next) =>
                              setPicked((current) => ({
                                ...current,
                                [row.organizationId ?? '']: next,
                              }))
                            }
                            options={categories.map((category) => ({
                              value: category.code,
                              label: category.label,
                              title: category.description,
                            }))}
                          />
                        </TableCell>
                        <TableCell className="text-right">
                          <Button disabled={codes.length === 0} onClick={() => void assign(row)}>
                            {t('Assign')}
                          </Button>
                        </TableCell>
                      </TableRow>
                    );
                  })}
                </TableBody>
              </Table>
              {queuePager}
            </>
          ) : null}
        </TabsContent>

        <TabsContent value="duplicates" className="grid gap-3 pt-2">
          {duplicates.isSuccess && pairs.length === 0 ? (
            <p className="flex items-center gap-1.5 text-sm text-muted-foreground">
              <ListChecksIcon className="size-4" aria-hidden="true" />
              {t('No possible duplicates: every pair that looked alike has been decided.')}
            </p>
          ) : pairs.length > 0 ? (
            <>
              <p className="text-sm text-muted-foreground">
                {t(
                  "These pairs look like one company, but not certainly enough to merge by themselves. Rows that agree are marked; a merge keeps both companies' data and every source.",
                )}
              </p>
              {duplicatesPager}
              {visibleDuplicates.map((candidate) => (
                <Card
                  key={candidate.id}
                  role="group"
                  aria-label={t('Possible duplicate: {reason}', { reason: candidate.reason })}
                >
                  <CardContent className="grid gap-3">
                    <div className="flex flex-wrap items-center justify-between gap-3">
                      <Badge variant="secondary">
                        <CombineIcon aria-hidden="true" />
                        {candidate.reason}
                      </Badge>
                      <div className="flex gap-2">
                        <Button
                          disabled={deciding === candidate.id}
                          onClick={() => void decide(candidate, 'merge')}
                        >
                          <CombineIcon />
                          {t('Merge')}
                        </Button>
                        <Button
                          variant="secondary"
                          disabled={deciding === candidate.id}
                          onClick={() => void decide(candidate, 'reject')}
                        >
                          <SplitIcon />
                          {t('Keep apart')}
                        </Button>
                      </div>
                    </div>

                    <table className="w-full table-fixed border-collapse text-left text-sm">
                      <thead>
                        <tr className="border-b">
                          <th scope="col" className="w-36 px-2 py-1.5">
                            <span className="sr-only">{t('Field')}</span>
                          </th>
                          {[candidate.left, candidate.right].map((side, index) => (
                            <th key={index} scope="col" className="px-2 py-1.5 font-medium">
                              <Link
                                to={`/organizations/${side?.organizationId ?? ''}`}
                                className="underline underline-offset-4"
                              >
                                {side?.name}
                              </Link>
                            </th>
                          ))}
                        </tr>
                      </thead>
                      <tbody>
                        {comparison(candidate).map((row) => (
                          <tr
                            key={row.field}
                            className={cn('border-b align-top', row.same && 'bg-emerald-500/10')}
                          >
                            <th
                              scope="row"
                              className="px-2 py-1.5 font-normal text-muted-foreground"
                            >
                              {row.field}
                              {row.same && (
                                <Tip text={t('Both companies have the same value here')}>
                                  <span
                                    role="img"
                                    aria-label={t('Both agree')}
                                    className="ml-1 inline-block align-middle text-emerald-700 dark:text-emerald-400"
                                  >
                                    <CheckIcon className="size-3.5" aria-hidden="true" />
                                  </span>
                                </Tip>
                              )}
                            </th>
                            <td className="px-2 py-1.5 break-words">{row.left}</td>
                            <td className="px-2 py-1.5 break-words">{row.right}</td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </CardContent>
                </Card>
              ))}
              {duplicatesPager}
            </>
          ) : null}
        </TabsContent>
      </Tabs>
    </>
  );
}
