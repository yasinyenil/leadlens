import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatSelectModule } from '@angular/material/select';
import { RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { CampaignControllerService } from '../../api/api/campaign-controller.service';
import { ReviewControllerService } from '../../api/api/review-controller.service';
import { TaxonomyControllerService } from '../../api/api/taxonomy-controller.service';
import { CampaignView } from '../../api/model/campaign-view';
import { MergeCandidate } from '../../api/model/merge-candidate';
import { TaxonomyCategory } from '../../api/model/taxonomy-category';
import { UnclassifiedOrganization } from '../../api/model/unclassified-organization';

/**
 * The categorization review of docs/11 (S2-03): companies the model could not place in any of the campaign's
 * categories, and a person placing them. Below it the merge review of S2-05: pairs that look like one company but
 * not certainly enough to merge automatically, side by side, for a person to merge or keep apart. That queue is not
 * per campaign, because an organization is shared by every campaign that finds it.
 */
@Component({
  selector: 'app-review',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    FormsModule,
    RouterLink,
    MatCardModule,
    MatFormFieldModule,
    MatSelectModule,
    MatButtonModule,
    MatProgressBarModule,
  ],
  templateUrl: './review.html',
  styleUrl: './review.scss',
})
export class Review implements OnInit {
  private readonly campaignsApi = inject(CampaignControllerService);
  private readonly taxonomyApi = inject(TaxonomyControllerService);
  private readonly reviewApi = inject(ReviewControllerService);

  protected readonly campaigns = signal<CampaignView[]>([]);
  protected readonly campaignId = signal<string | null>(null);
  protected readonly categories = signal<TaxonomyCategory[]>([]);
  protected readonly queue = signal<UnclassifiedOrganization[]>([]);
  /** The codes picked per organization, until "Assign" is pressed. */
  protected readonly picked = signal<Record<string, string[]>>({});
  protected readonly duplicates = signal<MergeCandidate[]>([]);
  protected readonly duplicatesLoaded = signal(false);
  /** The pair being merged or rejected, so its buttons cannot be pressed twice. */
  protected readonly deciding = signal<string | null>(null);
  protected readonly loading = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly notice = signal<string | null>(null);

  async ngOnInit(): Promise<void> {
    void this.loadDuplicates();
    try {
      const page = await firstValueFrom(this.campaignsApi.list());
      this.campaigns.set(page.items ?? []);
      const first = this.campaigns()[0]?.id;
      if (first) {
        await this.selectCampaign(first);
      }
    } catch {
      this.error.set($localize`The campaigns could not be loaded.`);
    }
  }

  protected async selectCampaign(campaignId: string): Promise<void> {
    this.campaignId.set(campaignId);
    this.loading.set(true);
    this.error.set(null);
    this.notice.set(null);
    this.picked.set({});
    try {
      const [categories, queue] = await Promise.all([
        firstValueFrom(this.taxonomyApi.getTaxonomy(campaignId)),
        firstValueFrom(this.reviewApi.listUnclassified(campaignId)),
      ]);
      this.categories.set(categories);
      this.queue.set(queue);
    } catch {
      this.error.set($localize`The review queue could not be loaded.`);
    } finally {
      this.loading.set(false);
    }
  }

  protected pick(organizationId: string, codes: string[]): void {
    this.picked.update((current) => ({ ...current, [organizationId]: codes }));
  }

  protected async assign(organization: UnclassifiedOrganization): Promise<void> {
    const campaignId = this.campaignId();
    const codes = this.picked()[organization.organizationId!] ?? [];
    if (!campaignId || codes.length === 0) {
      return;
    }
    this.error.set(null);
    try {
      await firstValueFrom(
        this.reviewApi.assignCategories(organization.organizationId!, { campaignId, codes }),
      );
      this.queue.update((rows) =>
        rows.filter((row) => row.organizationId !== organization.organizationId),
      );
      this.notice.set($localize`${organization.name} is sorted.`);
    } catch {
      this.error.set($localize`${organization.name} could not be sorted.`);
    }
  }

  protected async loadDuplicates(): Promise<void> {
    try {
      this.duplicates.set(await firstValueFrom(this.reviewApi.listMergeCandidates()));
    } catch {
      this.error.set($localize`The possible duplicates could not be loaded.`);
    } finally {
      this.duplicatesLoaded.set(true);
    }
  }

  protected async merge(candidate: MergeCandidate): Promise<void> {
    await this.decide(candidate, 'merge');
  }

  protected async keepApart(candidate: MergeCandidate): Promise<void> {
    await this.decide(candidate, 'reject');
  }

  private async decide(candidate: MergeCandidate, decision: 'merge' | 'reject'): Promise<void> {
    const id = candidate.id!;
    this.deciding.set(id);
    this.error.set(null);
    const names = `${candidate.left?.name} and ${candidate.right?.name}`;
    try {
      if (decision === 'merge') {
        await firstValueFrom(this.reviewApi.mergeCandidate(id));
        this.notice.set($localize`${names} are now one company.`);
        // a merge can make other pairs of the merged company obsolete, so the queue is fetched again
        await this.loadDuplicates();
      } else {
        await firstValueFrom(this.reviewApi.rejectCandidate(id));
        this.notice.set($localize`${names} stay apart.`);
        this.duplicates.update((rows) => rows.filter((row) => row.id !== id));
      }
    } catch {
      this.error.set(
        $localize`${names} could not be decided. Somebody else may have decided them already.`,
      );
      await this.loadDuplicates();
    } finally {
      this.deciding.set(null);
    }
  }

  protected duplicateLabel(reason: string | undefined): string {
    return $localize`Possible duplicate: ${reason}`;
  }
}
