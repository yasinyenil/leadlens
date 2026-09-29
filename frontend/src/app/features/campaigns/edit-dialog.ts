import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatChipsModule } from '@angular/material/chips';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatSelectModule } from '@angular/material/select';
import { MatTooltipModule } from '@angular/material/tooltip';
import { firstValueFrom } from 'rxjs';
import { CampaignControllerService } from '../../api/api/campaign-controller.service';
import { CampaignRunControllerService } from '../../api/api/campaign-run-controller.service';
import { TaxonomyControllerService } from '../../api/api/taxonomy-controller.service';
import { CampaignKeyword } from '../../api/model/campaign-keyword';
import { CampaignView } from '../../api/model/campaign-view';
import { TaxonomyCategory } from '../../api/model/taxonomy-category';

/** The sources a campaign can collect from. WEBSITE is not offered: crawling follows every website that is found. */
const SOURCES = [
  { value: CampaignView.SourcesEnum.Osm, label: 'OpenStreetMap' },
  { value: CampaignView.SourcesEnum.Jobsuche, label: 'Jobsuche' },
  { value: CampaignView.SourcesEnum.Wikidata, label: 'Wikidata' },
  { value: CampaignView.SourcesEnum.Places, label: 'Google Places' },
] as const;

/** The three kinds of term the operator edits here; EXPANDED terms the model suggested are shown with the seeds. */
type Kind = 'TERM' | 'OSM_TAG' | 'NEGATIVE';

/**
 * Everything about a campaign that can be changed after the wizard (S3-16, S3-17): what it is called, where it
 * collects from, whether it is active — and, above all, **what it searches for**. The search terms, the OSM tags and
 * the excluded words were only visible inside the wizard before, so nobody could see what a running campaign was
 * actually looking for, and a word could not be excluded unless the model had suggested it.
 */
@Component({
  selector: 'app-campaign-edit-dialog',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    ReactiveFormsModule,
    MatDialogModule,
    MatFormFieldModule,
    MatInputModule,
    MatSelectModule,
    MatButtonModule,
    MatChipsModule,
    MatIconModule,
    MatTooltipModule,
  ],
  templateUrl: './edit-dialog.html',
  styleUrl: './edit-dialog.scss',
})
export class EditDialog {
  protected readonly campaign = inject<CampaignView>(MAT_DIALOG_DATA);
  private readonly dialog = inject(MatDialogRef<EditDialog, CampaignView>);
  private readonly campaignsApi = inject(CampaignControllerService);
  private readonly runsApi = inject(CampaignRunControllerService);
  private readonly taxonomyApi = inject(TaxonomyControllerService);

  protected readonly sources = SOURCES;
  protected readonly form = inject(FormBuilder).nonNullable.group({
    name: [this.campaign.name ?? '', [Validators.required, Validators.maxLength(200)]],
    description: this.campaign.description ?? '',
    sources: [
      (this.campaign.sources ?? []).filter((source) =>
        SOURCES.some((offered) => offered.value === source),
      ),
      [Validators.required],
    ],
    status: this.campaign.status === 'PAUSED' ? 'PAUSED' : 'ACTIVE',
  });

  protected readonly terms = signal<string[]>([]);
  protected readonly osmTags = signal<string[]>([]);
  protected readonly negatives = signal<string[]>([]);
  protected readonly categories = signal<TaxonomyCategory[]>([]);
  /** The terms as they were loaded, so an unchanged campaign is not written back. */
  private loaded: CampaignKeyword[] = [];
  protected readonly keywordsLoaded = signal(false);
  protected readonly saving = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly termError = signal<string | null>(null);

  constructor() {
    void this.load();
  }

  protected region(): string {
    if (this.campaign.regionType === 'RADIUS') {
      return $localize`${this.campaign.radiusKm} km around ${this.campaign.centerLatitude}, ${this.campaign.centerLongitude}`;
    }
    return this.campaign.regionName ?? this.campaign.regionCode ?? '—';
  }

  protected add(kind: Kind, value: string, input: HTMLInputElement): void {
    const term = value.trim();
    this.termError.set(null);
    if (!term) {
      return;
    }
    if (kind === 'OSM_TAG' && !/^[a-z_:]+=[A-Za-z0-9_:*|-]+$/.test(term)) {
      this.termError.set($localize`An OSM tag must look like key=value, for example building=warehouse.`);
      return;
    }
    const list = this.listOf(kind);
    if (!list().some((existing) => existing.toLowerCase() === term.toLowerCase())) {
      list.update((current) => [...current, term]);
    }
    input.value = '';
  }

  protected remove(kind: Kind, term: string): void {
    this.listOf(kind).update((current) => current.filter((entry) => entry !== term));
  }

  protected async save(): Promise<void> {
    const { name, description, sources, status } = this.form.getRawValue();
    this.saving.set(true);
    this.error.set(null);
    try {
      if (this.keywordsChanged()) {
        await firstValueFrom(
          this.runsApi.saveCampaignKeywords(this.campaign.id!, { keywords: this.keywords() }),
        );
      }
      const updated = await firstValueFrom(
        this.campaignsApi.patch(this.campaign.id!, {
          name: name.trim(),
          // '' clears the description: PATCH reads a missing field as "unchanged"
          description: description.trim(),
          sources,
          status: status as CampaignView.StatusEnum,
        }),
      );
      this.dialog.close(updated);
    } catch (e) {
      const detail = e instanceof HttpErrorResponse ? e.error?.detail : undefined;
      this.error.set(detail ?? $localize`The campaign could not be saved.`);
    } finally {
      this.saving.set(false);
    }
  }

  private listOf(kind: Kind) {
    switch (kind) {
      case 'OSM_TAG':
        return this.osmTags;
      case 'NEGATIVE':
        return this.negatives;
      default:
        return this.terms;
    }
  }

  /**
   * The complete keyword list as the PUT expects it. A term the model had suggested keeps its kind and language, so
   * approving it here does not turn it into something the operator typed.
   */
  private keywords(): CampaignKeyword[] {
    const known = new Map(this.loaded.map((keyword) => [keyword.kind + '\u0000' + keyword.term, keyword]));
    const of = (kind: string, terms: string[], fallbackKind: string) =>
      terms.map((term) => {
        const previous = known.get(kind + '\u0000' + term) ?? known.get(fallbackKind + '\u0000' + term);
        return {
          term,
          kind: previous?.kind ?? kind,
          language: previous?.language,
          approved: true,
        } satisfies CampaignKeyword;
      });
    return [
      ...of('SEED', this.terms(), 'EXPANDED'),
      ...of('OSM_TAG', this.osmTags(), 'OSM_TAG'),
      ...of('NEGATIVE', this.negatives(), 'NEGATIVE'),
    ];
  }

  private keywordsChanged(): boolean {
    const before = this.loaded
      .filter((keyword) => keyword.approved)
      .map((keyword) => keyword.kind + '=' + keyword.term)
      .sort();
    const after = this.keywords()
      .map((keyword) => keyword.kind + '=' + keyword.term)
      .sort();
    return before.join('|') !== after.join('|');
  }

  private async load(): Promise<void> {
    try {
      const [keywords, categories] = await Promise.all([
        firstValueFrom(this.runsApi.listCampaignKeywords(this.campaign.id!)),
        firstValueFrom(this.taxonomyApi.getTaxonomy(this.campaign.id!)),
      ]);
      this.loaded = keywords;
      const approved = keywords.filter((keyword) => keyword.approved);
      this.terms.set(
        approved.filter((k) => k.kind === 'SEED' || k.kind === 'EXPANDED').map((k) => k.term),
      );
      this.osmTags.set(approved.filter((k) => k.kind === 'OSM_TAG').map((k) => k.term));
      this.negatives.set(approved.filter((k) => k.kind === 'NEGATIVE').map((k) => k.term));
      this.categories.set(categories);
    } catch {
      this.error.set($localize`The search terms could not be loaded.`);
    } finally {
      this.keywordsLoaded.set(true);
    }
  }
}
