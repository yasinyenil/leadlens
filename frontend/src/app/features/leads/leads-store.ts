import { Injectable, computed, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { CampaignControllerService } from '../../api/api/campaign-controller.service';
import { LeadControllerService } from '../../api/api/lead-controller.service';
import { CampaignView } from '../../api/model/campaign-view';
import { LeadListItem } from '../../api/model/lead-list-item';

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

  private readonly leads = signal<LeadListItem[]>([]);
  private readonly cursor = signal<string | null>(null);
  private readonly busy = signal(false);
  private readonly failure = signal<string | null>(null);

  readonly campaigns = signal<CampaignView[]>([]);
  readonly campaignId = signal<string | null>(null);
  readonly text = signal('');
  readonly city = signal('');

  readonly items = this.leads.asReadonly();
  readonly loading = this.busy.asReadonly();
  readonly error = this.failure.asReadonly();
  readonly hasMore = computed(() => this.cursor() !== null);
  readonly isEmpty = computed(() => !this.busy() && this.leads().length === 0);

  /** Loads the campaigns and selects the first one, because a leads list without a campaign shows nothing. */
  async init(): Promise<void> {
    try {
      const page = await firstValueFrom(this.campaignsApi.list());
      this.campaigns.set(page.items ?? []);
      const first = this.campaigns()[0];
      if (first?.id) {
        this.campaignId.set(first.id);
        await this.search();
      }
    } catch {
      this.failure.set('The campaigns could not be loaded.');
    }
  }

  async selectCampaign(campaignId: string): Promise<void> {
    this.campaignId.set(campaignId);
    await this.search();
  }

  /** Runs the current filters from the top. */
  async search(): Promise<void> {
    this.cursor.set(null);
    this.leads.set([]);
    await this.fetch();
  }

  async loadMore(): Promise<void> {
    if (this.cursor() !== null) {
      await this.fetch();
    }
  }

  private async fetch(): Promise<void> {
    const campaignId = this.campaignId();
    if (campaignId === null || this.busy()) {
      return;
    }
    this.busy.set(true);
    this.failure.set(null);
    try {
      const page = await firstValueFrom(
        this.leadsApi.listLeads(
          campaignId,
          this.text() || undefined,
          this.city() || undefined,
          undefined,
          undefined,
          this.cursor() ?? undefined,
        ),
      );
      this.leads.update((current) => [...current, ...(page.items ?? [])]);
      this.cursor.set(page.nextCursor ?? null);
    } catch {
      this.failure.set('The leads could not be loaded.');
    } finally {
      this.busy.set(false);
    }
  }
}
