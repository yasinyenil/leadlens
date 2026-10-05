import { useQuery } from '@tanstack/react-query';
import { MapPinIcon } from 'lucide-react';
import { type ReactNode, useState } from 'react';
import { type Schemas, api, call, errorDetail } from '@/api/client';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import {
  Dialog,
  DialogContent,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { Textarea } from '@/components/ui/textarea';
import { t } from '@/i18n';
import { ChipInput } from '@/shared/ui/chip-input';
import { ErrorText, Tip } from '@/shared/ui/feedback';
import { Field, SelectField } from '@/shared/ui/field';
import { MultiSelect } from '@/shared/ui/multi-select';
import { OSM_TAG, describeRegion } from './schedule';
import { TypePicker } from './type-picker';

type CampaignView = Schemas['CampaignView'];
type CampaignKeyword = Schemas['CampaignKeyword'];
type Source = NonNullable<CampaignView['sources']>[number];

/** The sources a campaign can collect from. WEBSITE is not offered: crawling follows every website that is found. */
const SOURCES: { value: Source; label: string }[] = [
  { value: 'OSM', label: 'OpenStreetMap' },
  { value: 'JOBSUCHE', label: 'Jobsuche' },
  { value: 'WIKIDATA', label: 'Wikidata' },
  { value: 'PLACES', label: 'Google Places' },
];

interface Terms {
  terms: string[];
  osmTags: string[];
  negatives: string[];
}

/** The approved terms of a campaign, sorted into the three lists the operator edits. */
export function termsOf(keywords: CampaignKeyword[]): Terms {
  const approved = keywords.filter((keyword) => keyword.approved);
  return {
    terms: approved.filter((k) => k.kind === 'SEED' || k.kind === 'EXPANDED').map((k) => k.term),
    osmTags: approved.filter((k) => k.kind === 'OSM_TAG').map((k) => k.term),
    negatives: approved.filter((k) => k.kind === 'NEGATIVE').map((k) => k.term),
  };
}

/**
 * The complete keyword list as the PUT expects it. A term the model had suggested keeps its kind and language, so
 * approving it here does not turn it into something the operator typed.
 */
export function toKeywords(loaded: CampaignKeyword[], edited: Terms): CampaignKeyword[] {
  const known = new Map(loaded.map((keyword) => [keyword.kind + '\u0000' + keyword.term, keyword]));
  const of = (kind: string, terms: string[], fallbackKind: string): CampaignKeyword[] =>
    terms.map((term) => {
      const previous =
        known.get(kind + '\u0000' + term) ?? known.get(fallbackKind + '\u0000' + term);
      return { term, kind: previous?.kind ?? kind, language: previous?.language, approved: true };
    });
  return [
    ...of('SEED', edited.terms, 'EXPANDED'),
    ...of('OSM_TAG', edited.osmTags, 'OSM_TAG'),
    ...of('NEGATIVE', edited.negatives, 'NEGATIVE'),
  ];
}

/** An unchanged campaign is not written back. */
export function keywordsChanged(loaded: CampaignKeyword[], edited: Terms): boolean {
  const signature = (keywords: CampaignKeyword[]) =>
    keywords
      .map((keyword) => keyword.kind + '=' + keyword.term)
      .sort()
      .join('|');
  return (
    signature(loaded.filter((keyword) => keyword.approved)) !==
    signature(toKeywords(loaded, edited))
  );
}

function Section({
  title,
  explains,
  children,
}: {
  title: string;
  explains?: string;
  children: ReactNode;
}) {
  return (
    <section className="grid gap-2">
      <h4 className="text-sm font-medium">{title}</h4>
      {explains && <p className="text-xs text-muted-foreground">{explains}</p>}
      {children}
    </section>
  );
}

interface Props {
  campaign: CampaignView;
  onSaved: (updated: CampaignView) => void;
  onClose: () => void;
}

/**
 * Everything about a campaign that can be changed after the wizard (S3-16, S3-17): what it is called, where it
 * collects from, whether it is active — and, above all, **what it searches for**. The search terms, the OSM tags and
 * the excluded words were only visible inside the wizard before, so nobody could see what a running campaign was
 * actually looking for, and a word could not be excluded unless the model had suggested it.
 */
export function EditDialog({ campaign, onSaved, onClose }: Props) {
  const id = campaign.id!;
  const [name, setName] = useState(campaign.name ?? '');
  const [description, setDescription] = useState(campaign.description ?? '');
  const [sources, setSources] = useState<string[]>(
    (campaign.sources ?? []).filter((source) => SOURCES.some((o) => o.value === source)),
  );
  const [status, setStatus] = useState(campaign.status === 'PAUSED' ? 'PAUSED' : 'ACTIVE');
  const [types, setTypes] = useState<string[]>(campaign.types ?? []);
  /** The three lists once the operator has changed one of them; until then they are what the campaign has. */
  const [changed, setChanged] = useState<Terms | null>(null);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [termError, setTermError] = useState<string | null>(null);

  const keywords = useQuery({
    queryKey: ['campaign-keywords', id],
    // never from the cache: the lists below start from this answer, and a stale one would undo the last save
    gcTime: 0,
    queryFn: () => call(api.GET('/api/v1/campaigns/{id}/keywords', { params: { path: { id } } })),
  });
  const categories = useQuery({
    queryKey: ['taxonomy', id],
    queryFn: () => call(api.GET('/api/v1/campaigns/{id}/taxonomy', { params: { path: { id } } })),
  });

  const edited = changed ?? (keywords.data ? termsOf(keywords.data) : null);

  const add = (list: keyof Terms, term: string): boolean => {
    setTermError(null);
    if (list === 'osmTags' && !OSM_TAG.test(term)) {
      setTermError(t('An OSM tag must look like key=value, for example building=warehouse.'));
      return false;
    }
    if (edited && !edited[list].some((existing) => existing.toLowerCase() === term.toLowerCase())) {
      setChanged({ ...edited, [list]: [...edited[list], term] });
    }
    return true;
  };

  const remove = (list: keyof Terms, term: string) => {
    if (edited) {
      setChanged({ ...edited, [list]: edited[list].filter((entry) => entry !== term) });
    }
  };

  const save = async () => {
    setSaving(true);
    setError(null);
    try {
      if (keywords.data && edited && keywordsChanged(keywords.data, edited)) {
        await call(
          api.PUT('/api/v1/campaigns/{id}/keywords', {
            params: { path: { id } },
            body: { keywords: toKeywords(keywords.data, edited) },
          }),
        );
      }
      onSaved(
        await call(
          api.PATCH('/api/v1/campaigns/{id}', {
            params: { path: { id } },
            body: {
              name: name.trim(),
              // '' clears the description: PATCH reads a missing field as "unchanged"
              description: description.trim(),
              sources: sources as Source[],
              status: status as 'ACTIVE' | 'PAUSED',
              // the complete list: [] takes every type away
              types,
            },
          }),
        ),
      );
    } catch (e) {
      setError(errorDetail(e, t('The campaign could not be saved.')));
    } finally {
      setSaving(false);
    }
  };

  const loadFailed = keywords.isError || categories.isError;

  return (
    <Dialog open onOpenChange={(open) => !open && onClose()}>
      <DialogContent
        className="max-h-[90vh] overflow-y-auto sm:max-w-2xl"
        showCloseButton={false}
        aria-describedby={undefined}
      >
        <DialogHeader>
          <DialogTitle>{t('Edit campaign')}</DialogTitle>
        </DialogHeader>

        <div className="grid gap-4">
          <Field label={t('Name')}>
            {(fieldId) => (
              <Input
                id={fieldId}
                maxLength={200}
                value={name}
                onChange={(event) => setName(event.target.value)}
              />
            )}
          </Field>
          <Field label={t('Description')}>
            {(fieldId) => (
              <Textarea
                id={fieldId}
                rows={2}
                maxLength={2000}
                value={description}
                onChange={(event) => setDescription(event.target.value)}
              />
            )}
          </Field>
          <div className="grid gap-4 sm:grid-cols-2">
            <div className="grid content-start gap-1.5">
              <Label>{t('Sources')}</Label>
              <MultiSelect
                className="w-full justify-start"
                label={t('Sources')}
                values={sources}
                onChange={setSources}
                options={SOURCES}
              />
              <p className="text-xs text-muted-foreground">
                {t('Company websites are always followed when a source finds one.')}
              </p>
            </div>
            <SelectField
              label={t('Status')}
              value={status}
              onChange={setStatus}
              options={[
                { value: 'ACTIVE', label: t('Active') },
                { value: 'PAUSED', label: t('Paused — no runs, leads stay') },
              ]}
            />
          </div>
          <TypePicker values={types} onChange={setTypes} />

          <h3 className="font-medium">{t('What this campaign searches for')}</h3>
          <p className="flex items-center gap-1.5 text-sm text-muted-foreground">
            <MapPinIcon className="size-4" aria-hidden="true" />
            {t('Region: {region}', { region: describeRegion(campaign) })}
          </p>

          {edited === null ? (
            !loadFailed && <p className="text-sm">{t('Loading the search terms…')}</p>
          ) : (
            <>
              <Section
                title={t('Search terms')}
                explains={t(
                  'Every term is searched for by name at the sources, together with the tags below.',
                )}
              >
                {edited.terms.length === 0 && (
                  <p className="text-sm text-muted-foreground">
                    {t('No search term: the sources are only asked for the tags below.')}
                  </p>
                )}
                <ChipInput
                  label={t('Add a search term')}
                  addLabel={t('Add the search term')}
                  values={edited.terms}
                  onAdd={(term) => add('terms', term)}
                  onRemove={(term) => remove('terms', term)}
                />
              </Section>

              <Section
                title={t('OpenStreetMap tags')}
                explains={t(
                  'Each tag is one query, e.g. building=warehouse. Only tags LeadLens knows are searched.',
                )}
              >
                {edited.osmTags.length === 0 && (
                  <p className="text-sm text-muted-foreground">
                    {t(
                      'No tag: OpenStreetMap cannot be searched without one, so this campaign skips it.',
                    )}
                  </p>
                )}
                <ChipInput
                  label={t('Add a tag (key=value)')}
                  addLabel={t('Add the tag')}
                  placeholder="building=warehouse"
                  values={edited.osmTags}
                  onAdd={(term) => add('osmTags', term)}
                  onRemove={(term) => remove('osmTags', term)}
                />
              </Section>

              <Section
                title={t('Excluded words')}
                explains={t(
                  'A company whose name contains one of these is not collected, and a job posting with it is dropped.',
                )}
              >
                {edited.negatives.length === 0 && (
                  <p className="text-sm text-muted-foreground">{t('Nothing is excluded yet.')}</p>
                )}
                <ChipInput
                  label={t('Exclude a word')}
                  addLabel={t('Exclude the word')}
                  placeholder="Solarium"
                  values={edited.negatives}
                  onAdd={(term) => add('negatives', term)}
                  onRemove={(term) => remove('negatives', term)}
                />
              </Section>

              <Section title={t('Categories')}>
                {categories.data?.length ? (
                  <ul className="flex flex-wrap gap-1.5">
                    {categories.data.map((category) => (
                      <li key={category.code}>
                        <Tip text={category.description}>
                          <Badge variant="secondary">{category.label}</Badge>
                        </Tip>
                      </li>
                    ))}
                  </ul>
                ) : (
                  <p className="text-sm text-muted-foreground">
                    {t(
                      'No categories: every company stays unclassified and scores no category points.',
                    )}
                  </p>
                )}
              </Section>
            </>
          )}

          <ErrorText>{termError}</ErrorText>
          <ErrorText>
            {error ?? (loadFailed ? t('The search terms could not be loaded.') : null)}
          </ErrorText>
        </div>

        <DialogFooter>
          <Button variant="ghost" onClick={onClose}>
            {t('Cancel')}
          </Button>
          <Button
            disabled={saving || !name.trim() || sources.length === 0}
            onClick={() => void save()}
          >
            {t('Save')}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}
