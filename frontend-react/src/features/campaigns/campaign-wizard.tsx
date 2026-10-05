import { useQuery } from '@tanstack/react-query';
import { cn } from 'cn';
import { CheckIcon, PlusIcon, SparklesIcon, Trash2Icon } from 'lucide-react';
import { type ReactNode, useRef, useState } from 'react';
import { Link, useNavigate } from 'react-router';
import { ApiError, type Schemas, api, call, errorDetail } from '@/api/client';
import { Button } from '@/components/ui/button';
import { Checkbox } from '@/components/ui/checkbox';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { Slider } from '@/components/ui/slider';
import { Textarea } from '@/components/ui/textarea';
import { ToggleGroup, ToggleGroupItem } from '@/components/ui/toggle-group';
import { t } from '@/i18n';
import { ChipInput } from '@/shared/ui/chip-input';
import { ErrorText, LoadingBar, PageTitle, Tip } from '@/shared/ui/feedback';
import { Field, SelectField } from '@/shared/ui/field';
import { CUSTOM, OSM_TAG, scheduleOptions } from './schedule';
import { TypePicker } from './type-picker';
import {
  type CategoryRow,
  type KeywordsStep,
  PICKABLE_SOURCES,
  type PickableSource,
  type RegionStep,
  allOsmTags,
  categoriesValid,
  keywordsValid,
  regionValid,
  sourcesError,
  toCategories,
  toCreateCampaign,
  toKeywords,
} from './wizard-model';

type KeywordSuggestions = Schemas['KeywordSuggestions'];

const STEPS = ['keywords', 'region', 'sources', 'categories', 'review'] as const;
type Step = (typeof STEPS)[number];

/** Suggested terms as chips that are ticked on and off, ≈ mat-chip-listbox. */
function ChoiceChips({
  label,
  options,
  values,
  onChange,
}: {
  label: string;
  options: { value: string; title?: string }[];
  values: string[];
  onChange: (values: string[]) => void;
}) {
  return (
    <div role="group" aria-label={label} className="flex flex-wrap gap-1.5">
      {options.map((option) => {
        const ticked = values.includes(option.value);
        return (
          <Tip key={option.value} text={option.title}>
            <button
              type="button"
              aria-pressed={ticked}
              className={cn(
                'inline-flex items-center gap-1 rounded-full border px-2.5 py-0.5 text-sm transition-colors',
                ticked ? 'border-primary bg-primary text-primary-foreground' : 'hover:bg-muted',
              )}
              onClick={() =>
                onChange(
                  ticked ? values.filter((v) => v !== option.value) : [...values, option.value],
                )
              }
            >
              {ticked && <CheckIcon className="size-3" aria-hidden="true" />}
              {option.value}
            </button>
          </Tip>
        );
      })}
    </div>
  );
}

/**
 * The campaign wizard of docs/11 (S1-02, S1-11, S2-01, S2-03, S2-08): keywords with LLM suggestions, region, sources,
 * categories, and a review step that also sets the schedule.
 *
 * The steps are linear: Next opens the following step only once the current one is complete, and an earlier step
 * can be opened again from its heading.
 */
export default function CampaignWizard() {
  const navigate = useNavigate();
  const [step, setStep] = useState<Step>('keywords');
  /** The steps whose Next has been pressed, so their errors are shown only after the first attempt. */
  const [attempted, setAttempted] = useState<Step[]>([]);

  const [keywords, setKeywords] = useState<KeywordsStep>({
    name: '',
    description: '',
    types: [],
    seeds: [],
    osmTags: [],
    approvedSynonyms: [],
    approvedTags: [],
    approvedNegatives: [],
  });
  const [region, setRegion] = useState<RegionStep>({
    type: 'ADMIN_AREA',
    regionCode: '',
    latitude: '',
    longitude: '',
    radiusKm: 25,
  });
  const [sources, setSources] = useState<Record<PickableSource, boolean>>({
    OSM: true,
    JOBSUCHE: false,
    WIKIDATA: false,
    PLACES: false,
  });
  /**
   * The campaign's categories (S2-03). Optional: without them nothing is classified, and the leads table simply
   * has no category. The code is derived by the backend from what is typed, so only label and description are
   * asked for.
   */
  const [categories, setCategories] = useState<CategoryRow[]>([]);
  const nextKey = useRef(1);
  const [schedule, setSchedule] = useState({ preset: '', cron: '' });

  const [osmTagError, setOsmTagError] = useState<string | null>(null);
  const [suggestions, setSuggestions] = useState<KeywordSuggestions | null>(null);
  const [suggesting, setSuggesting] = useState(false);
  const [suggestError, setSuggestError] = useState<string | null>(null);
  const [proposing, setProposing] = useState(false);
  const [proposeError, setProposeError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const regions = useQuery({
    queryKey: ['regions'],
    queryFn: () => call(api.GET('/api/v1/campaigns/regions')),
  });

  const patch = (change: Partial<KeywordsStep>) =>
    setKeywords((current) => ({ ...current, ...change }));

  const sourceOptions: { value: PickableSource; label: string }[] = [
    { value: 'OSM', label: 'OpenStreetMap' },
    { value: 'JOBSUCHE', label: t('Bundesagentur Jobsuche (job postings)') },
    { value: 'WIKIDATA', label: t('Wikidata (larger companies, by industry)') },
    {
      value: 'PLACES',
      label: t('Google Places (optional: needs an API key, finds company websites)'),
    },
  ];

  const valid: Record<Step, boolean> = {
    keywords: keywordsValid(keywords),
    region: regionValid(region),
    sources: sourcesError(sources, keywords) === null,
    categories: categoriesValid(categories),
    review: true,
  };
  const index = STEPS.indexOf(step);
  const tried = (which: Step) => attempted.includes(which);

  const next = () => {
    setAttempted((current) => (current.includes(step) ? current : [...current, step]));
    if (valid[step]) {
      setStep(STEPS[index + 1]);
    }
  };
  const back = () => setStep(STEPS[index - 1]);

  const addTo = (list: 'seeds' | 'osmTags', term: string) =>
    setKeywords((current) =>
      current[list].includes(term) ? current : { ...current, [list]: [...current[list], term] },
    );

  const addOsmTag = (tag: string): boolean => {
    if (!OSM_TAG.test(tag)) {
      setOsmTagError(
        t('"{tag}" is not an OSM tag. Use key=value, e.g. building=warehouse.', { tag }),
      );
      return false; // keep the text so it can be corrected
    }
    setOsmTagError(null);
    addTo('osmTags', tag);
    return true;
  };

  /**
   * Asks the local LLM for more terms (docs/09 §3). Slow on a small GPU, and optional: when the model is not
   * reachable the operator simply goes on with what they typed.
   */
  const suggest = async () => {
    if (keywords.seeds.length === 0) {
      return;
    }
    setSuggesting(true);
    setSuggestError(null);
    try {
      const suggested = await call(
        api.POST('/api/v1/campaigns/keywords:expand', { body: { seeds: keywords.seeds } }),
      );
      setSuggestions(suggested);
      // a new answer replaces the old one, so ticks on chips that are gone must not survive
      setKeywords((current) => ({
        ...current,
        approvedSynonyms: current.approvedSynonyms.filter((x) => suggested.synonyms?.includes(x)),
        approvedTags: current.approvedTags.filter((x) =>
          suggested.osmTags?.some((s) => s.tag === x),
        ),
        approvedNegatives: current.approvedNegatives.filter((x) =>
          suggested.negatives?.includes(x),
        ),
      }));
    } catch (e) {
      setSuggestError(
        e instanceof ApiError && e.status === 503
          ? t(
              'Suggestions need the local language model, which is not reachable. You can go on without them.',
            )
          : t('No suggestions could be made. You can go on without them.'),
      );
    } finally {
      setSuggesting(false);
    }
  };

  const row = (category?: Schemas['TaxonomyCategory']): CategoryRow => ({
    key: nextKey.current++,
    code: category?.code ?? '',
    label: category?.label ?? '',
    description: category?.description ?? '',
  });

  /** Asks the local LLM for 5 to 10 categories (docs/09 §4); they replace the list, and every row stays editable. */
  const proposeCategories = async () => {
    setProposing(true);
    setProposeError(null);
    try {
      const proposed = await call(
        api.POST('/api/v1/campaigns/taxonomy:propose', {
          body: {
            name: keywords.name.trim() || 'Campaign',
            description: keywords.description.trim() || undefined,
            seeds: [...keywords.seeds, ...keywords.approvedSynonyms],
          },
        }),
      );
      setCategories(proposed.map((category) => row(category)));
      if (proposed.length === 0) {
        setProposeError(t('The model had no categories to suggest. You can add them yourself.'));
      }
    } catch (e) {
      setProposeError(
        e instanceof ApiError && e.status === 503
          ? t(
              'Suggestions need the local language model, which is not reachable. You can add categories yourself.',
            )
          : t('No categories could be suggested. You can add them yourself.'),
      );
    } finally {
      setProposing(false);
    }
  };

  const editCategory = (key: number, change: Partial<CategoryRow>) =>
    setCategories((current) => current.map((r) => (r.key === key ? { ...r, ...change } : r)));

  /**
   * Creates the campaign, then saves its keywords. Two calls because the API keeps them apart (docs/10); if the
   * second fails the campaign exists without keywords, and the message says so rather than pretending nothing
   * happened.
   */
  const save = async (startRun: boolean) => {
    if (!STEPS.every((s) => valid[s])) {
      return;
    }
    setSaving(true);
    setError(null);
    let campaignId: string | undefined;
    try {
      const campaign = await call(
        api.POST('/api/v1/campaigns', {
          body: toCreateCampaign(keywords, region, sources, schedule),
        }),
      );
      campaignId = campaign.id!;
      const path = { id: campaignId };
      await call(
        api.PUT('/api/v1/campaigns/{id}/keywords', {
          params: { path },
          body: { keywords: toKeywords(keywords, suggestions) },
        }),
      );
      if (categories.length > 0) {
        await call(
          api.PUT('/api/v1/campaigns/{id}/taxonomy', {
            params: { path },
            body: { categories: toCategories(categories) },
          }),
        );
      }
      if (startRun) {
        await call(api.POST('/api/v1/campaigns/{id}/runs', { params: { path } }));
      }
      await navigate('/campaigns');
    } catch (e) {
      const detail = errorDetail(e, t('unknown error'));
      setError(
        campaignId
          ? startRun
            ? t(
                'The campaign was created, but saving its details or starting the run failed: {detail}.',
                { detail },
              )
            : t('The campaign was created, but saving its details failed: {detail}.', { detail })
          : t('The campaign could not be created: {detail}.', { detail }),
      );
    } finally {
      setSaving(false);
    }
  };

  const regionLabel =
    region.type === 'RADIUS'
      ? t('{radius} km around {latitude}, {longitude}', {
          radius: region.radiusKm,
          latitude: region.latitude,
          longitude: region.longitude,
        })
      : (regions.data?.find((r) => r.code === region.regionCode)?.name ?? region.regionCode);

  const titles: Record<Step, string> = {
    keywords: t('Keywords'),
    region: t('Region'),
    sources: t('Sources'),
    categories: t('Categories'),
    review: t('Review'),
  };
  const sourceProblem = sourcesError(sources, keywords);

  const actions = (
    <div className="flex gap-2">
      {index === 0 ? (
        <Button variant="ghost" asChild>
          <Link to="/campaigns">{t('Cancel')}</Link>
        </Button>
      ) : (
        <Button variant="ghost" onClick={back}>
          {t('Back')}
        </Button>
      )}
      {step !== 'review' && <Button onClick={next}>{t('Next')}</Button>}
    </div>
  );

  const content: Record<Step, () => ReactNode> = {
    keywords: () => (
      <>
        <Field
          label={t('Name')}
          error={tried('keywords') && !keywords.name.trim() ? t('A campaign needs a name.') : null}
        >
          {(id) => (
            <Input
              id={id}
              maxLength={200}
              placeholder={t('Warehouses NRW')}
              value={keywords.name}
              onChange={(event) => patch({ name: event.target.value })}
            />
          )}
        </Field>
        <Field label={t('Description')}>
          {(id) => (
            <Textarea
              id={id}
              rows={2}
              maxLength={2000}
              value={keywords.description}
              onChange={(event) => patch({ description: event.target.value })}
            />
          )}
        </Field>
        <TypePicker values={keywords.types} onChange={(types) => patch({ types })} />
        <ChipInput
          label={t('Search terms')}
          placeholder={t('Lager, Logistik…')}
          hint={t('Press Enter after each term. Matched against company names.')}
          error={
            tried('keywords') && keywords.seeds.length === 0
              ? t('Add at least one search term.')
              : null
          }
          values={keywords.seeds}
          onAdd={(term) => {
            addTo('seeds', term);
            return true;
          }}
          onRemove={(term) => patch({ seeds: keywords.seeds.filter((x) => x !== term) })}
        />
        <ChipInput
          label={t('OSM tags')}
          placeholder="building=warehouse"
          hint={t('key=value, e.g. building=warehouse or industrial=logistics')}
          values={keywords.osmTags}
          onAdd={addOsmTag}
          onRemove={(tag) => patch({ osmTags: keywords.osmTags.filter((x) => x !== tag) })}
        />
        <ErrorText>{osmTagError}</ErrorText>

        <section aria-label={t('Suggestions')} className="grid gap-3">
          <Button
            variant="secondary"
            className="w-fit"
            disabled={keywords.seeds.length === 0 || suggesting}
            onClick={() => void suggest()}
          >
            <SparklesIcon />
            {t('Suggest more')}
          </Button>
          {suggesting && <LoadingBar label={t('Asking the language model')} />}
          {suggestError && (
            <p role="status" className="text-sm text-muted-foreground">
              {suggestError}
            </p>
          )}
          {suggestions && (
            <>
              <p className="text-sm text-muted-foreground">
                {t('Tick what fits. Only ticked terms are ever searched for.')}
              </p>
              {suggestions.synonyms?.length ? (
                <>
                  <h3 className="text-sm font-medium">{t('Similar terms')}</h3>
                  <ChoiceChips
                    label={t('Suggested search terms')}
                    options={suggestions.synonyms.map((value) => ({ value }))}
                    values={keywords.approvedSynonyms}
                    onChange={(approvedSynonyms) => patch({ approvedSynonyms })}
                  />
                </>
              ) : null}
              {suggestions.osmTags?.length ? (
                <>
                  <h3 className="text-sm font-medium">{t('OSM tags')}</h3>
                  <ChoiceChips
                    label={t('Suggested OSM tags')}
                    options={suggestions.osmTags
                      .filter((tag) => tag.tag)
                      .map((tag) => ({ value: tag.tag!, title: tag.description }))}
                    values={keywords.approvedTags}
                    onChange={(approvedTags) => patch({ approvedTags })}
                  />
                </>
              ) : null}
              {suggestions.negatives?.length ? (
                <>
                  <h3 className="text-sm font-medium">{t('Exclude')}</h3>
                  <ChoiceChips
                    label={t('Suggested terms to exclude')}
                    options={suggestions.negatives.map((value) => ({ value }))}
                    values={keywords.approvedNegatives}
                    onChange={(approvedNegatives) => patch({ approvedNegatives })}
                  />
                </>
              ) : null}
              {!suggestions.synonyms?.length &&
                !suggestions.osmTags?.length &&
                !suggestions.negatives?.length && (
                  <p className="text-sm text-muted-foreground">
                    {t('The model had nothing to add.')}
                  </p>
                )}
            </>
          )}
        </section>
      </>
    ),

    region: () => (
      <>
        <ToggleGroup
          type="single"
          variant="outline"
          aria-label={t('Region type')}
          value={region.type}
          onValueChange={(type) =>
            type && setRegion((current) => ({ ...current, type: type as RegionStep['type'] }))
          }
        >
          <ToggleGroupItem value="ADMIN_AREA">{t('Bundesland')}</ToggleGroupItem>
          <ToggleGroupItem value="RADIUS">{t('Radius')}</ToggleGroupItem>
        </ToggleGroup>

        {region.type === 'RADIUS' ? (
          <>
            <div className="grid gap-4 sm:grid-cols-2">
              <Field label={t('Latitude')}>
                {(id) => (
                  <Input
                    id={id}
                    type="number"
                    step="0.0001"
                    value={region.latitude}
                    onChange={(event) =>
                      setRegion((current) => ({ ...current, latitude: event.target.value }))
                    }
                  />
                )}
              </Field>
              <Field label={t('Longitude')}>
                {(id) => (
                  <Input
                    id={id}
                    type="number"
                    step="0.0001"
                    value={region.longitude}
                    onChange={(event) =>
                      setRegion((current) => ({ ...current, longitude: event.target.value }))
                    }
                  />
                )}
              </Field>
            </div>
            <div className="grid gap-2">
              <span className="text-sm">
                {t('Radius: {radius} km', { radius: region.radiusKm })}
              </span>
              <Slider
                aria-label={t('Radius in km')}
                min={1}
                max={300}
                step={1}
                value={[region.radiusKm]}
                onValueChange={([radiusKm]) => setRegion((current) => ({ ...current, radiusKm }))}
              />
            </div>
          </>
        ) : (
          <SelectField
            label={t('Bundesland')}
            value={region.regionCode}
            onChange={(regionCode) => setRegion((current) => ({ ...current, regionCode }))}
            options={(regions.data ?? []).map((r) => ({ value: r.code!, label: r.name ?? '' }))}
          />
        )}
        <ErrorText>{regions.isError ? t('The regions could not be loaded.') : null}</ErrorText>
      </>
    ),

    sources: () => (
      <>
        {sourceOptions.map((option) => (
          <Label key={option.value} className="font-normal">
            <Checkbox
              checked={sources[option.value]}
              onCheckedChange={(checked) =>
                setSources((current) => ({ ...current, [option.value]: checked === true }))
              }
            />
            {option.label}
            {option.value === 'JOBSUCHE' && region.type === 'RADIUS' && (
              <span className="text-muted-foreground">
                {t('— searched around the place at the centre')}
              </span>
            )}
          </Label>
        ))}
        {/* Not a choice: every website a source finds is followed. Shown so nobody looks for it. */}
        <Label className="font-normal">
          <Checkbox checked disabled />
          {t('Company websites')}
          <span className="text-muted-foreground">
            — {t('Followed automatically from the websites OSM lists')}
          </span>
        </Label>
        <ErrorText>
          {sourceProblem === 'required'
            ? t('Pick at least one source.')
            : sourceProblem === 'osmTagRequired' && tried('sources')
              ? t('OpenStreetMap is searched by tag: go back and type one or tick a suggested one.')
              : null}
        </ErrorText>
      </>
    ),

    categories: () => (
      <>
        <p className="text-sm text-muted-foreground">
          {t(
            'Optional. Companies are sorted into these categories as they are found; the ones that fit none end up in Review. The description is what they are judged against, so say what belongs in and what does not.',
          )}
        </p>
        <div className="flex flex-wrap gap-2">
          <Button variant="secondary" disabled={proposing} onClick={() => void proposeCategories()}>
            <SparklesIcon />
            {t('Suggest categories')}
          </Button>
          <Button variant="ghost" onClick={() => setCategories((current) => [...current, row()])}>
            <PlusIcon />
            {t('Add category')}
          </Button>
        </div>
        {proposing && <LoadingBar label={t('Asking the language model')} />}
        {proposeError && (
          <p role="status" className="text-sm text-muted-foreground">
            {proposeError}
          </p>
        )}
        {categories.map((category, position) => (
          <fieldset key={category.key} className="flex flex-wrap items-start gap-3">
            <legend className="sr-only">
              {t('Category {position}', { position: position + 1 })}
            </legend>
            <Field
              className="w-56"
              label={t('Category {position}', { position: position + 1 })}
              hint={category.code || undefined}
              error={
                tried('categories') && !category.label.trim() ? t('A category needs a name.') : null
              }
            >
              {(id) => (
                <Input
                  id={id}
                  maxLength={80}
                  value={category.label}
                  onChange={(event) => editCategory(category.key, { label: event.target.value })}
                />
              )}
            </Field>
            <Field
              className="min-w-64 flex-1"
              label={t('What belongs here')}
              error={
                tried('categories') && !category.description.trim()
                  ? t('Say what belongs in this category.')
                  : null
              }
            >
              {(id) => (
                <Textarea
                  id={id}
                  rows={2}
                  maxLength={500}
                  value={category.description}
                  onChange={(event) =>
                    editCategory(category.key, { description: event.target.value })
                  }
                />
              )}
            </Field>
            <Button
              variant="ghost"
              size="icon"
              className="mt-5"
              aria-label={t('Remove category {position}', { position: position + 1 })}
              onClick={() =>
                setCategories((current) => current.filter((r) => r.key !== category.key))
              }
            >
              <Trash2Icon />
            </Button>
          </fieldset>
        ))}
      </>
    ),

    review: () => (
      <>
        <dl className="grid grid-cols-[max-content_1fr] gap-x-4 gap-y-1.5 text-sm">
          <dt className="text-muted-foreground">{t('Name')}</dt>
          <dd>{keywords.name}</dd>
          {keywords.types.length > 0 && (
            <>
              <dt className="text-muted-foreground">{t('Types')}</dt>
              <dd>{keywords.types.join(', ')}</dd>
            </>
          )}
          <dt className="text-muted-foreground">{t('Search terms')}</dt>
          <dd>{[...keywords.seeds, ...keywords.approvedSynonyms].join(', ')}</dd>
          <dt className="text-muted-foreground">{t('OSM tags')}</dt>
          <dd>{allOsmTags(keywords).join(', ')}</dd>
          {keywords.approvedNegatives.length > 0 && (
            <>
              <dt className="text-muted-foreground">{t('Exclude')}</dt>
              <dd>{keywords.approvedNegatives.join(', ')}</dd>
            </>
          )}
          <dt className="text-muted-foreground">{t('Region')}</dt>
          <dd>{regionLabel}</dd>
          <dt className="text-muted-foreground">{t('Sources')}</dt>
          <dd>{PICKABLE_SOURCES.filter((source) => sources[source]).join(', ')}</dd>
          <dt className="text-muted-foreground">{t('Categories')}</dt>
          <dd>{categories.length > 0 ? categories.map((c) => c.label).join(', ') : t('none')}</dd>
        </dl>

        <div className="grid max-w-sm gap-4">
          <SelectField
            label={t('Schedule')}
            hint={t('German time. Change it later on the campaigns page.')}
            value={schedule.preset}
            onChange={(preset) => setSchedule((current) => ({ ...current, preset }))}
            options={scheduleOptions()}
          />
          {schedule.preset === CUSTOM && (
            <Field
              label={t('Cron expression')}
              hint={t('minute hour day month weekday; at most once an hour')}
            >
              {(id) => (
                <Input
                  id={id}
                  placeholder="0 2 * * *"
                  value={schedule.cron}
                  onChange={(event) =>
                    setSchedule((current) => ({ ...current, cron: event.target.value }))
                  }
                />
              )}
            </Field>
          )}
        </div>

        {saving && <LoadingBar label={t('Saving')} />}
        <ErrorText>{error}</ErrorText>
      </>
    ),
  };

  return (
    <>
      <PageTitle>{t('New campaign')}</PageTitle>
      <ol className="grid max-w-3xl gap-2">
        {STEPS.map((which, position) => {
          const active = which === step;
          const done = position < index;
          return (
            <li key={which} className="rounded-xl border">
              <button
                type="button"
                className="flex w-full items-center gap-3 px-4 py-3 text-left text-sm font-medium disabled:cursor-default"
                aria-current={active ? 'step' : undefined}
                // an earlier step can be opened again; a later one only through Next
                disabled={!done}
                onClick={() => setStep(which)}
              >
                <span
                  className={cn(
                    'flex size-6 items-center justify-center rounded-full text-xs',
                    active || done
                      ? 'bg-primary text-primary-foreground'
                      : 'bg-muted text-muted-foreground',
                  )}
                >
                  {done ? <CheckIcon className="size-3.5" aria-hidden="true" /> : position + 1}
                </span>
                <span className={cn(!active && !done && 'text-muted-foreground')}>
                  {titles[which]}
                </span>
                {which === 'categories' && (
                  <span className="text-xs font-normal text-muted-foreground">{t('Optional')}</span>
                )}
              </button>
              {active && (
                <section aria-label={titles[which]} className="grid gap-4 border-t px-4 py-4">
                  {content[which]()}
                  {which === 'review' ? (
                    <div className="flex flex-wrap gap-2">
                      <Button variant="ghost" onClick={back}>
                        {t('Back')}
                      </Button>
                      <Button variant="outline" disabled={saving} onClick={() => void save(false)}>
                        {t('Create')}
                      </Button>
                      <Button disabled={saving} onClick={() => void save(true)}>
                        {t('Create and run')}
                      </Button>
                    </div>
                  ) : (
                    actions
                  )}
                </section>
              )}
            </li>
          );
        })}
      </ol>
    </>
  );
}
