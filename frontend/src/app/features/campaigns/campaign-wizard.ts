import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import {
  AbstractControl,
  FormArray,
  FormBuilder,
  ReactiveFormsModule,
  ValidationErrors,
  ValidatorFn,
  Validators,
} from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatButtonToggleModule } from '@angular/material/button-toggle';
import { MatCheckboxModule } from '@angular/material/checkbox';
import { MatChipInputEvent, MatChipsModule } from '@angular/material/chips';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatSelectModule } from '@angular/material/select';
import { MatSliderModule } from '@angular/material/slider';
import { MatStepperModule } from '@angular/material/stepper';
import { MatTooltipModule } from '@angular/material/tooltip';
import { Router, RouterLink } from '@angular/router';
import { HttpErrorResponse } from '@angular/common/http';
import { firstValueFrom } from 'rxjs';
import { CampaignControllerService } from '../../api/api/campaign-controller.service';
import { CampaignRunControllerService } from '../../api/api/campaign-run-controller.service';
import { TaxonomyControllerService } from '../../api/api/taxonomy-controller.service';
import { CampaignKeyword } from '../../api/model/campaign-keyword';
import { CreateCampaign } from '../../api/model/create-campaign';
import { KeywordSuggestions } from '../../api/model/keyword-suggestions';
import { RegionView } from '../../api/model/region-view';
import { TaxonomyCategory } from '../../api/model/taxonomy-category';
import { CUSTOM, SCHEDULE_PRESETS } from './schedule';

type Source = CreateCampaign.SourcesEnum;

interface SourceOption {
  readonly value: Source;
  readonly label: string;
  /** Why it cannot be picked yet, or null when a connector exists. */
  readonly later: string | null;
}

/** Same rule as the backend (CampaignKeywordService): an OSM tag is key=value. */
const OSM_TAG = /^[a-z_:]+=[A-Za-z0-9_:*|-]+$/;

const atLeastOne: ValidatorFn = (control: AbstractControl): ValidationErrors | null =>
  (control.value as unknown[]).length > 0 ? null : { required: true };

/**
 * The campaign wizard of docs/11 (S1-02, S1-11, S2-01, S2-03, S2-08): keywords with LLM suggestions, region, sources,
 * categories, and a review step that also sets the schedule.
 *
 * What the operator types is saved as approved, because they typed
 * it themselves; a suggestion is approved only when its chip is ticked, and the unticked ones are kept as not
 * approved (docs/09 §3: nothing reaches a source without a human having ticked it).
 */
@Component({
  selector: 'app-campaign-wizard',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    ReactiveFormsModule,
    RouterLink,
    MatStepperModule,
    MatFormFieldModule,
    MatInputModule,
    MatChipsModule,
    MatIconModule,
    MatButtonModule,
    MatButtonToggleModule,
    MatSelectModule,
    MatSliderModule,
    MatCheckboxModule,
    MatProgressBarModule,
    MatTooltipModule,
  ],
  templateUrl: './campaign-wizard.html',
  styleUrl: './campaign-wizard.scss',
})
export class CampaignWizard implements OnInit {
  private readonly campaignsApi = inject(CampaignControllerService);
  private readonly runsApi = inject(CampaignRunControllerService);
  private readonly taxonomyApi = inject(TaxonomyControllerService);
  private readonly router = inject(Router);
  private readonly fb = inject(FormBuilder).nonNullable;

  protected readonly sourceOptions: readonly SourceOption[] = [
    { value: 'OSM', label: 'OpenStreetMap', later: null },
    {
      value: 'WEBSITE',
      label: $localize`Company websites`,
      later: $localize`Followed automatically from the websites OSM lists`,
    },
    { value: 'JOBSUCHE', label: $localize`Bundesagentur Jobsuche (job postings)`, later: null },
    { value: 'WIKIDATA', label: $localize`Wikidata (larger companies, by industry)`, later: null },
    {
      value: 'PLACES',
      label: $localize`Google Places (optional: needs an API key, finds company websites)`,
      later: null,
    },
  ];

  protected readonly keywords = this.fb.group({
    name: ['', [Validators.required, Validators.maxLength(200)]],
    description: ['', Validators.maxLength(2000)],
    seeds: this.fb.control<string[]>([], atLeastOne),
    osmTags: this.fb.control<string[]>([]),
    approvedSynonyms: this.fb.control<string[]>([]),
    approvedTags: this.fb.control<string[]>([]),
    approvedNegatives: this.fb.control<string[]>([]),
  });

  protected readonly schedulePresets = SCHEDULE_PRESETS;
  protected readonly customSchedule = CUSTOM;
  protected readonly schedule = this.fb.group({ preset: '', cron: '' });
  protected readonly schedulePreset = toSignal(this.schedule.controls.preset.valueChanges, {
    initialValue: '',
  });

  protected readonly region = this.fb.group({
    type: this.fb.control<'ADMIN_AREA' | 'RADIUS'>('ADMIN_AREA'),
    regionCode: ['', Validators.required],
    latitude: this.fb.control<number | null>(null),
    longitude: this.fb.control<number | null>(null),
    radiusKm: [25],
  });

  /**
   * Checked here rather than in the keywords step because it depends on the source: OpenStreetMap is searched by
   * tag (the Overpass connector refuses a run without one), Jobsuche and Wikidata by the search terms alone.
   */
  protected readonly sources = this.fb.group(
    { OSM: [true], JOBSUCHE: [false], WIKIDATA: [false], PLACES: [false] },
    {
      validators: (group: AbstractControl): ValidationErrors | null => {
        const { OSM, JOBSUCHE, WIKIDATA, PLACES } = group.getRawValue() as {
          OSM: boolean;
          JOBSUCHE: boolean;
          WIKIDATA: boolean;
          PLACES: boolean;
        };
        if (!OSM && !JOBSUCHE && !WIKIDATA && !PLACES) {
          return { required: true };
        }
        return OSM && this.allOsmTags().length === 0 ? { osmTagRequired: true } : null;
      },
    },
  );

  /**
   * The campaign's categories (S2-03). Optional: without them nothing is classified, and the leads table simply has
   * no category. The code is derived by the backend from what is typed, so only label and description are asked for.
   */
  protected readonly categories = new FormArray<ReturnType<CampaignWizard['categoryRow']>>([]);
  protected readonly proposing = signal(false);
  protected readonly proposeError = signal<string | null>(null);

  protected readonly regions = signal<RegionView[]>([]);
  protected readonly regionType = toSignal(this.region.controls.type.valueChanges, {
    initialValue: this.region.controls.type.value,
  });
  protected readonly osmTagError = signal<string | null>(null);
  protected readonly suggestions = signal<KeywordSuggestions | null>(null);
  protected readonly suggesting = signal(false);
  protected readonly suggestError = signal<string | null>(null);
  protected readonly saving = signal(false);
  protected readonly error = signal<string | null>(null);

  async ngOnInit(): Promise<void> {
    this.region.controls.type.valueChanges.subscribe((type) => this.applyRegionType(type));
    // the sources rule reads the tags, so it has to be re-checked when they change
    this.keywords.valueChanges.subscribe(() => this.sources.updateValueAndValidity());
    try {
      this.regions.set(await firstValueFrom(this.campaignsApi.regions()));
    } catch {
      this.error.set($localize`The regions could not be loaded.`);
    }
  }

  protected addSeed(event: MatChipInputEvent): void {
    const term = event.value.trim();
    if (term) {
      this.addTo(this.keywords.controls.seeds, term);
    }
    event.chipInput.clear();
  }

  protected addOsmTag(event: MatChipInputEvent): void {
    const tag = event.value.trim();
    if (!tag) {
      return;
    }
    if (!OSM_TAG.test(tag)) {
      this.osmTagError.set(
        $localize`"${tag}" is not an OSM tag. Use key=value, e.g. building=warehouse.`,
      );
      return; // keep the text so it can be corrected
    }
    this.osmTagError.set(null);
    this.addTo(this.keywords.controls.osmTags, tag);
    event.chipInput.clear();
  }

  /**
   * Asks the local LLM for more terms (docs/09 §3). Slow on a small GPU, and optional: when the model is not
   * reachable the operator simply goes on with what they typed.
   */
  protected async suggest(): Promise<void> {
    const seeds = this.keywords.controls.seeds.value;
    if (seeds.length === 0) {
      return;
    }
    this.suggesting.set(true);
    this.suggestError.set(null);
    try {
      const suggestions = await firstValueFrom(this.runsApi.expandKeywords({ seeds }));
      this.suggestions.set(suggestions);
      // a new answer replaces the old one, so ticks on chips that are gone must not survive
      const { approvedSynonyms, approvedTags, approvedNegatives } = this.keywords.controls;
      approvedSynonyms.setValue(
        approvedSynonyms.value.filter((t) => suggestions.synonyms?.includes(t)),
      );
      approvedTags.setValue(
        approvedTags.value.filter((t) => suggestions.osmTags?.some((s) => s.tag === t)),
      );
      approvedNegatives.setValue(
        approvedNegatives.value.filter((t) => suggestions.negatives?.includes(t)),
      );
    } catch (e) {
      this.suggestError.set(
        e instanceof HttpErrorResponse && e.status === 503
          ? $localize`Suggestions need the local language model, which is not reachable. You can go on without them.`
          : $localize`No suggestions could be made. You can go on without them.`,
      );
    } finally {
      this.suggesting.set(false);
    }
  }

  /** Asks the local LLM for 5 to 10 categories (docs/09 §4); they replace the list, and every row stays editable. */
  protected async proposeCategories(): Promise<void> {
    const { name, description, seeds } = this.keywords.getRawValue();
    this.proposing.set(true);
    this.proposeError.set(null);
    try {
      const proposed = await firstValueFrom(
        this.taxonomyApi.proposeTaxonomy({
          name: name.trim() || 'Campaign',
          description: description.trim() || undefined,
          seeds: [...seeds, ...this.keywords.controls.approvedSynonyms.value],
        }),
      );
      this.categories.clear();
      proposed.forEach((category) => this.categories.push(this.categoryRow(category)));
      if (proposed.length === 0) {
        this.proposeError.set(
          $localize`The model had no categories to suggest. You can add them yourself.`,
        );
      }
    } catch (e) {
      this.proposeError.set(
        e instanceof HttpErrorResponse && e.status === 503
          ? $localize`Suggestions need the local language model, which is not reachable. You can add categories yourself.`
          : $localize`No categories could be suggested. You can add them yourself.`,
      );
    } finally {
      this.proposing.set(false);
    }
  }

  protected addCategory(): void {
    this.categories.push(this.categoryRow());
  }

  protected removeCategory(index: number): void {
    this.categories.removeAt(index);
  }

  protected categoryRow(category?: TaxonomyCategory) {
    return this.fb.group({
      code: [category?.code ?? ''],
      label: [category?.label ?? '', [Validators.required, Validators.maxLength(80)]],
      description: [category?.description ?? '', [Validators.required, Validators.maxLength(500)]],
    });
  }

  protected remove(control: 'seeds' | 'osmTags', term: string): void {
    const list = this.keywords.controls[control];
    list.setValue(list.value.filter((t) => t !== term));
    list.markAsTouched();
  }

  protected regionLabel(): string {
    const { type, regionCode, latitude, longitude, radiusKm } = this.region.getRawValue();
    if (type === 'RADIUS') {
      return $localize`${radiusKm} km around ${latitude}, ${longitude}`;
    }
    return this.regions().find((r) => r.code === regionCode)?.name ?? regionCode;
  }

  protected selectedSources(): Source[] {
    const { OSM, JOBSUCHE, WIKIDATA, PLACES } = this.sources.getRawValue();
    return [
      ...(OSM ? (['OSM'] as const) : []),
      ...(JOBSUCHE ? (['JOBSUCHE'] as const) : []),
      ...(WIKIDATA ? (['WIKIDATA'] as const) : []),
      ...(PLACES ? (['PLACES'] as const) : []),
    ];
  }

  /**
   * Creates the campaign, then saves its keywords. Two calls because the API keeps them apart (docs/10); if the
   * second fails the campaign exists without keywords, and the message says so rather than pretending nothing
   * happened.
   */
  protected async save(startRun: boolean): Promise<void> {
    if (
      this.keywords.invalid ||
      this.region.invalid ||
      this.sources.invalid ||
      this.categories.invalid
    ) {
      return;
    }
    this.saving.set(true);
    this.error.set(null);
    let campaignId: string | undefined;
    try {
      const campaign = await firstValueFrom(this.campaignsApi.create(this.toCreateCampaign()));
      campaignId = campaign.id!;
      await firstValueFrom(
        this.runsApi.saveCampaignKeywords(campaignId, { keywords: this.toKeywords() }),
      );
      if (this.categories.length > 0) {
        await firstValueFrom(
          this.taxonomyApi.saveTaxonomy(campaignId, { categories: this.toCategories() }),
        );
      }
      if (startRun) {
        await firstValueFrom(this.runsApi.startCampaignRun(campaignId));
      }
      await this.router.navigate(['/campaigns']);
    } catch (e) {
      const detail = e instanceof HttpErrorResponse ? e.error?.detail : undefined;
      this.error.set(
        campaignId
          ? startRun
            ? $localize`The campaign was created, but saving its details or starting the run failed: ${detail ?? $localize`unknown error`}.`
            : $localize`The campaign was created, but saving its details failed: ${detail ?? $localize`unknown error`}.`
          : $localize`The campaign could not be created: ${detail ?? $localize`unknown error`}.`,
      );
    } finally {
      this.saving.set(false);
    }
  }

  /** A row without a code gets its label as code; the backend turns either into UPPER_SNAKE_CASE. */
  private toCategories(): TaxonomyCategory[] {
    return this.categories.getRawValue().map(({ code, label, description }) => ({
      code: code.trim() || label.trim(),
      label: label.trim(),
      description: description.trim(),
    }));
  }

  private toCreateCampaign(): CreateCampaign {
    const { name, description } = this.keywords.getRawValue();
    const { type, regionCode, latitude, longitude, radiusKm } = this.region.getRawValue();
    const { preset, cron } = this.schedule.getRawValue();
    const scheduleCron = (preset === CUSTOM ? cron : preset).trim();
    const base = {
      name: name.trim(),
      description: description.trim() || undefined,
      sources: this.selectedSources(),
      scheduleCron: scheduleCron || undefined,
    };
    return type === 'RADIUS'
      ? {
          ...base,
          regionType: 'RADIUS',
          centerLatitude: latitude ?? undefined,
          centerLongitude: longitude ?? undefined,
          radiusKm,
        }
      : { ...base, regionType: 'ADMIN_AREA', regionCode };
  }

  /** Tags ticked among the suggestions plus the ones typed, for the summary. */
  protected allOsmTags(): string[] {
    const { osmTags, approvedTags } = this.keywords.getRawValue();
    return [...new Set([...osmTags, ...approvedTags])];
  }

  private toKeywords(): CampaignKeyword[] {
    const { seeds, osmTags, approvedSynonyms, approvedTags, approvedNegatives } =
      this.keywords.getRawValue();
    const suggested = this.suggestions();
    const keywords: CampaignKeyword[] = [
      ...seeds.map((term) => ({ term, kind: 'SEED', language: 'de', approved: true })),
      ...osmTags.map((term) => ({ term, kind: 'OSM_TAG', approved: true })),
    ];
    const typed = new Set(keywords.map((k) => `${k.kind}:${k.term}`));
    const add = (term: string, kind: string, approved: boolean, language?: string) => {
      if (!typed.has(`${kind}:${term}`)) {
        keywords.push({ term, kind, approved, ...(language ? { language } : {}) });
      }
    };
    for (const term of suggested?.synonyms ?? []) {
      add(term, 'EXPANDED', approvedSynonyms.includes(term), 'de');
    }
    for (const { tag } of suggested?.osmTags ?? []) {
      if (tag) {
        add(tag, 'OSM_TAG', approvedTags.includes(tag));
      }
    }
    for (const term of suggested?.negatives ?? []) {
      add(term, 'NEGATIVE', approvedNegatives.includes(term), 'de');
    }
    return keywords;
  }

  private addTo(control: AbstractControl<string[]>, term: string): void {
    if (!control.value.includes(term)) {
      control.setValue([...control.value, term]);
    }
    control.markAsTouched();
  }

  /** Only the fields of the chosen region type are required, as the backend checks (CampaignService). */
  private applyRegionType(type: 'ADMIN_AREA' | 'RADIUS'): void {
    const { regionCode, latitude, longitude } = this.region.controls;
    if (type === 'RADIUS') {
      regionCode.clearValidators();
      latitude.setValidators([Validators.required, Validators.min(-90), Validators.max(90)]);
      longitude.setValidators([Validators.required, Validators.min(-180), Validators.max(180)]);
    } else {
      regionCode.setValidators(Validators.required);
      latitude.clearValidators();
      longitude.clearValidators();
    }
    for (const control of [regionCode, latitude, longitude]) {
      control.updateValueAndValidity();
    }
  }

  protected removeLabel(value: string): string {
    return $localize`Remove ${value}`;
  }

  protected removeCategoryLabel(position: number): string {
    return $localize`Remove category ${position}`;
  }
}
