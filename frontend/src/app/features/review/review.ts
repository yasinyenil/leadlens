import { ChangeDetectionStrategy, Component, OnInit, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MatBadgeModule } from '@angular/material/badge';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatChipsModule } from '@angular/material/chips';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatSelectModule } from '@angular/material/select';
import { MatTableModule } from '@angular/material/table';
import { MatTabsModule } from '@angular/material/tabs';
import { MatTooltipModule } from '@angular/material/tooltip';
import { RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { CampaignControllerService } from '../../api/api/campaign-controller.service';
import { ReviewControllerService } from '../../api/api/review-controller.service';
import { TaxonomyControllerService } from '../../api/api/taxonomy-controller.service';
import { CampaignView } from '../../api/model/campaign-view';
import { MergeCandidate } from '../../api/model/merge-candidate';
import { MergeSide } from '../../api/model/merge-side';
import { TaxonomyCategory } from '../../api/model/taxonomy-category';
import { UnclassifiedOrganization } from '../../api/model/unclassified-organization';
import { Pager, PAGE_SIZES } from '../../shared/ui/pager/pager';

/** One line of the side-by-side comparison: the same field of both companies, and whether they agree. */
interface Comparison {
  field: string;
  left: string;
  right: string;
  same: boolean;
}

/**
 * The two decisions only a person can make (docs/11): which category a company belongs to when the model could not
 * tell (S2-03), and whether two companies that look alike are the same one (S2-05).
 *
 * <p>Redesigned in S3-17. Both queues used to be one endless scroll of cards, and the duplicate pairs printed two
 * definition lists that the eye had to compare by itself. Now each queue is a tab that says how much work is left,
 * the categorisation is a table that can be worked down row by row, and a pair is compared field by field with the
 * differences marked, so the decision is visible instead of hunted for.
 */
@Component({
  selector: 'app-review',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    FormsModule,
    RouterLink,
    MatBadgeModule,
    MatCardModule,
    MatChipsModule,
    MatFormFieldModule,
    MatIconModule,
    MatInputModule,
    MatSelectModule,
    MatButtonModule,
    MatProgressBarModule,
    MatTableModule,
    MatTabsModule,
    MatTooltipModule,
    Pager,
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

  protected readonly columns = ['name', 'city', 'categories', 'action'] as const;

  /** Both queues are answered in one piece, so they are paged here, by the same pager as every other list. */
  protected readonly search = signal('');
  protected readonly queuePage = signal(1);
  protected readonly queuePageSize = signal<number>(PAGE_SIZES[0]);
  protected readonly duplicatesPage = signal(1);
  protected readonly duplicatesPageSize = signal<number>(PAGE_SIZES[0]);

  protected readonly matching = computed(() => {
    const needle = this.search().trim().toLowerCase();
    if (!needle) {
      return this.queue();
    }
    return this.queue().filter((row) =>
      [row.name, row.city, row.description].some((value) =>
        (value ?? '').toLowerCase().includes(needle),
      ),
    );
  });

  protected readonly visibleQueue = computed(() =>
    slice(this.matching(), this.queuePage(), this.queuePageSize()),
  );
  protected readonly visibleDuplicates = computed(() =>
    slice(this.duplicates(), this.duplicatesPage(), this.duplicatesPageSize()),
  );

  async ngOnInit(): Promise<void> {
    void this.loadDuplicates();
    try {
      const page = await firstValueFrom(this.campaignsApi.list());
      this.campaigns.set(page.items ?? []);
      // the newest campaign, like everywhere else: the oldest one is usually the abandoned experiment
      const newest = this.campaigns()[this.campaigns().length - 1]?.id;
      if (newest) {
        await this.selectCampaign(newest);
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
    this.queuePage.set(1);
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

  protected codesOf(organizationId: string | undefined): string[] {
    return this.picked()[organizationId ?? ''] ?? [];
  }

  protected async assign(organization: UnclassifiedOrganization): Promise<void> {
    const campaignId = this.campaignId();
    const codes = this.codesOf(organization.organizationId);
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
      this.clampPages();
      this.notice.set($localize`${organization.name} is sorted.`);
    } catch {
      this.error.set($localize`${organization.name} could not be sorted.`);
    }
  }

  protected async loadDuplicates(): Promise<void> {
    try {
      this.duplicates.set(await firstValueFrom(this.reviewApi.listMergeCandidates()));
      this.clampPages();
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

  /** The two companies field by field, so a difference is seen rather than searched for. */
  protected comparison(candidate: MergeCandidate): Comparison[] {
    const left = candidate.left;
    const right = candidate.right;
    const rows: Comparison[] = [
      line($localize`Name`, left?.name, right?.name),
      line($localize`Address`, left?.address, right?.address),
      line($localize`Website`, left?.domain, right?.domain),
      line($localize`Register`, left?.register, right?.register),
      line($localize`Phone`, left?.phones?.join(', '), right?.phones?.join(', ')),
      line($localize`Sources`, left?.sources?.join(', '), right?.sources?.join(', ')),
    ];
    // A field neither side knows says nothing about the decision.
    return rows.filter((row) => row.left !== '—' || row.right !== '—');
  }

  protected organizationLink(side: MergeSide | undefined): string[] {
    return ['/organizations', side?.organizationId ?? ''];
  }

  protected duplicateLabel(reason: string | undefined): string {
    return $localize`Possible duplicate: ${reason}`;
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
        this.clampPages();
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

  /** Deciding the last pair of a page must not leave the operator staring at an empty one. */
  private clampPages(): void {
    this.queuePage.update((page) => Math.min(page, pageCount(this.matching(), this.queuePageSize())));
    this.duplicatesPage.update((page) =>
      Math.min(page, pageCount(this.duplicates(), this.duplicatesPageSize())),
    );
  }
}

function slice<T>(rows: readonly T[], page: number, size: number): T[] {
  return rows.slice((page - 1) * size, page * size);
}

function pageCount(rows: readonly unknown[], size: number): number {
  return Math.max(1, Math.ceil(rows.length / size));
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
