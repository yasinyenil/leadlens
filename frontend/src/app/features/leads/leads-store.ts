import { Injectable, computed, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { CampaignControllerService } from '../../api/api/campaign-controller.service';
import { LeadControllerService } from '../../api/api/lead-controller.service';
import { TaxonomyControllerService } from '../../api/api/taxonomy-controller.service';
import { CampaignView } from '../../api/model/campaign-view';
import { LeadListItem } from '../../api/model/lead-list-item';
import { LeadMapFeature } from '../../api/model/lead-map-feature';
import { TaxonomyCategory } from '../../api/model/taxonomy-category';
import { ListPages } from '../../shared/ui/pager/list-pages';
import { saveFile } from '../../shared/save-file';

/** The filters of docs/10, as the page holds them. Empty strings mean "not filtered". */
export interface LeadFilters {
  q: string;
  city: string;
  status: string;
  minScore: number | null;
  category: string;
  hasSignal: boolean;
  /** When the lead was first seen, as yyyy-MM-dd calendar days, both ends inclusive (S3-20). */
  seenFrom: string;
  seenTo: string;
}

const NO_FILTERS: LeadFilters = {
  q: '',
  city: '',
  status: '',
  minScore: null,
  category: '',
  hasSignal: false,
  seenFrom: '',
  seenTo: '',
};

/**
 * Signal store for the leads page (ADR-0006: a small store per feature instead of NgRx).
 *
 * Provided by the component, not in root, so leaving the page throws the state away rather than showing the
 * previous campaign's leads for a moment on the way back.
 */
@Injectable()
export class LeadsStore {
  private readonly leadsApi = inject(LeadControllerService);
  private readonly campaignsApi = inject(CampaignControllerService);
  private readonly taxonomyApi = inject(TaxonomyControllerService);

  private readonly failure = signal<string | null>(null);
  private readonly features = signal<LeadMapFeature[]>([]);
  private readonly truncated = signal(false);

  readonly campaigns = signal<CampaignView[]>([]);
  readonly campaignId = signal<string | null>(null);
  readonly categories = signal<TaxonomyCategory[]>([]);
  readonly filters = signal<LeadFilters>(NO_FILTERS);

  /** One page of leads, paged by the shared pager (S3-17, page numbers in S3-21). */
  readonly pages = new ListPages<LeadListItem>(
    (page, limit) => {
      const campaignId = this.campaignId();
      if (campaignId === null) {
        return Promise.resolve({ items: [], page: 1, total: 0 });
      }
      const filters = this.filters();
      return firstValueFrom(
        this.leadsApi.listLeads(
          campaignId,
          filters.q || undefined,
          filters.city || undefined,
          filters.status || undefined,
          filters.minScore ?? undefined,
          page,
          limit,
          undefined,
          filters.category || undefined,
          filters.hasSignal || undefined,
          filters.seenFrom || undefined,
          filters.seenTo || undefined,
        ),
      );
    },
    $localize`The leads could not be loaded.`,
  );

  readonly items = this.pages.items;
  readonly mapFeatures = this.features.asReadonly();
  readonly mapTruncated = this.truncated.asReadonly();
  readonly loading = this.pages.busy;
  readonly error = computed(() => this.failure() ?? this.pages.error());
  readonly isEmpty = this.pages.isEmpty;
  readonly hasFilters = computed(() => {
    const filters = this.filters();
    return (
      filters.q !== '' ||
      filters.city !== '' ||
      filters.status !== '' ||
      filters.minScore !== null ||
      filters.category !== '' ||
      filters.hasSignal ||
      filters.seenFrom !== '' ||
      filters.seenTo !== ''
    );
  });

  /**
   * Loads the campaigns and selects the one most likely to be worth looking at: the newest, because the list comes
   * newest last (docs/10). Picking the first one showed the oldest campaign, which in practice was an abandoned one
   * with no leads at all — and an empty table and an empty map looked like a broken page (S3-17).
   */
  async init(): Promise<void> {
    try {
      const page = await firstValueFrom(this.campaignsApi.list());
      this.campaigns.set(page.items ?? []);
      const newest = this.campaigns()[this.campaigns().length - 1];
      if (newest?.id) {
        await this.selectCampaign(newest.id);
      }
    } catch {
      this.failure.set($localize`The campaigns could not be loaded.`);
    }
  }

  async selectCampaign(campaignId: string): Promise<void> {
    this.campaignId.set(campaignId);
    this.categories.set([]);
    // A category only means something inside its campaign, so the filter's options come with the campaign.
    void firstValueFrom(this.taxonomyApi.getTaxonomy(campaignId))
      .then((categories) => this.categories.set(categories))
      .catch(() => this.categories.set([]));
    this.filters.update((current) => ({ ...current, category: '' }));
    await this.search();
  }

  /** Applies the filters from the first page. */
  async search(filters?: Partial<LeadFilters>): Promise<void> {
    if (filters) {
      this.filters.update((current) => ({ ...current, ...filters }));
    }
    await this.pages.reload();
  }

  async clearFilters(): Promise<void> {
    this.filters.set(NO_FILTERS);
    await this.pages.reload();
  }

  /**
   * Loads the map for the current filters. Separate from the list because a map has no pages: it needs every
   * point at once or it shows the companies in the wrong places.
   */
  async loadMap(): Promise<void> {
    const campaignId = this.campaignId();
    if (campaignId === null) {
      return;
    }
    const filters = this.filters();
    try {
      const map = await firstValueFrom(
        this.leadsApi.leadMap(
          campaignId,
          filters.q || undefined,
          filters.city || undefined,
          filters.status || undefined,
          filters.minScore ?? undefined,
          undefined,
          filters.category || undefined,
          filters.hasSignal || undefined,
          filters.seenFrom || undefined,
          filters.seenTo || undefined,
        ),
      );
      this.features.set(map.features ?? []);
      this.truncated.set(map.truncated ?? false);
    } catch {
      this.failure.set($localize`The map could not be loaded.`);
    }
  }

  /**
   * Downloads the CSV export for the current campaign and filters (S3-02).
   *
   * @returns how many leads went into the file and how many companies the suppression list kept out of it
   */
  async export(): Promise<{ rows: number; suppressed: number }> {
    const campaignId = this.campaignId();
    if (campaignId === null) {
      return { rows: 0, suppressed: 0 };
    }
    const filters = this.filters();
    const response = await firstValueFrom(
      this.leadsApi.exportLeads(
        campaignId,
        filters.q || undefined,
        filters.city || undefined,
        filters.status || undefined,
        filters.minScore ?? undefined,
        undefined,
        filters.category || undefined,
        filters.hasSignal || undefined,
        filters.seenFrom || undefined,
        filters.seenTo || undefined,
        'response',
      ),
    );
    const disposition = response.headers.get('Content-Disposition') ?? '';
    const fileName = /filename="?([^";]+)"?/.exec(disposition)?.[1] ?? 'leads.csv';
    saveFile(response.body!, fileName);
    return {
      rows: Number(response.headers.get('X-LeadLens-Rows') ?? 0),
      suppressed: Number(response.headers.get('X-LeadLens-Suppressed') ?? 0),
    };
  }
}
