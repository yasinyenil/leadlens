import { statusLabel } from '../../shared/ui/status-chip/lead-status';
import { DatePipe } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { MatCardModule } from '@angular/material/card';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatSelectModule } from '@angular/material/select';
import { MatTableModule } from '@angular/material/table';
import { RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { CampaignControllerService } from '../../api/api/campaign-controller.service';
import { CampaignRunControllerService } from '../../api/api/campaign-run-controller.service';
import { LeadControllerService } from '../../api/api/lead-controller.service';
import { CampaignRun } from '../../api/model/campaign-run';
import { CampaignStats } from '../../api/model/campaign-stats';
import { CampaignView } from '../../api/model/campaign-view';
import { WorkStatus } from '../../api/model/work-status';
import { WorkStatusControllerService } from '../../api/api/work-status-controller.service';
import { StatusChip } from '../../shared/ui/status-chip/status-chip';
import { DailyChart } from './daily-chart';

/** How many runs the "last runs" table shows; the full history is one click away on the campaigns page. */
const RUNS = 5;

/** How often the "at work" panel asks what the background workers are doing. */
const WORK_REFRESH_MS = 5000;

/**
 * The dashboard of docs/11 (S2-07): four KPI tiles, leads per status, new leads per day, and the last runs. It opens
 * on every campaign at once and narrows to one when the operator picks it (S3-16). Every number comes from the
 * backend in one snapshot (`GET /stats` or `GET /campaigns/{id}/stats`), so the tiles and the charts never disagree.
 *
 * <p>The "at work" panel polls what the background workers are doing: a run finishes when the sources have been
 * fetched, while the leads keep arriving for hours afterwards, and without this the application looked stuck.
 */
@Component({
  selector: 'app-dashboard',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    DatePipe,
    RouterLink,
    MatCardModule,
    MatFormFieldModule,
    MatIconModule,
    MatSelectModule,
    MatProgressBarModule,
    MatTableModule,
    DailyChart,
    StatusChip,
  ],
  templateUrl: './dashboard.html',
  styleUrl: './dashboard.scss',
})
export class Dashboard implements OnInit {
  private readonly campaignsApi = inject(CampaignControllerService);
  private readonly leadsApi = inject(LeadControllerService);
  private readonly runsApi = inject(CampaignRunControllerService);
  private readonly workApi = inject(WorkStatusControllerService);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly campaigns = signal<CampaignView[]>([]);
  protected readonly campaignsLoaded = signal(false);
  protected readonly campaignId = signal<string | null>(null);
  protected readonly stats = signal<CampaignStats | null>(null);
  protected readonly runs = signal<CampaignRun[]>([]);
  protected readonly loading = signal(false);
  protected readonly error = signal<string | null>(null);

  protected readonly work = signal<WorkStatus | null>(null);
  protected readonly workColumns = ['kind', 'waiting', 'processing', 'done', 'failed'] as const;

  /** The campaign column only earns its place while the runs of several campaigns are mixed together. */
  protected readonly runColumns = computed(() =>
    this.campaignId() === null
      ? (['startedAt', 'campaign', 'status', 'sources'] as const)
      : (['startedAt', 'status', 'sources'] as const),
  );

  /** The longest bar fills the track; the others are drawn to the same scale. */
  protected readonly statusMax = computed(() =>
    Math.max(1, ...(this.stats()?.byStatus ?? []).map((s) => s.count ?? 0)),
  );

  async ngOnInit(): Promise<void> {
    const polling = setInterval(() => void this.refreshWork(), WORK_REFRESH_MS);
    this.destroyRef.onDestroy(() => clearInterval(polling));
    void this.refreshWork();
    try {
      const page = await firstValueFrom(this.campaignsApi.list());
      this.campaigns.set(page.items ?? []);
    } catch {
      this.error.set($localize`The campaigns could not be loaded.`);
    } finally {
      this.campaignsLoaded.set(true);
    }
    await this.selectCampaign(null);
  }

  /** @param campaignId null for every campaign together, which is what the dashboard opens with */
  protected async selectCampaign(campaignId: string | null): Promise<void> {
    this.campaignId.set(campaignId);
    this.loading.set(true);
    this.error.set(null);
    try {
      const [stats, runs] = await Promise.all([
        firstValueFrom(
          campaignId === null
            ? this.leadsApi.overallStats()
            : this.leadsApi.campaignStats(campaignId),
        ),
        firstValueFrom(
          campaignId === null ? this.runsApi.listRuns(RUNS) : this.runsApi.listCampaignRuns(campaignId),
        ),
      ]);
      this.stats.set(stats);
      this.runs.set(runs.slice(0, RUNS));
    } catch {
      this.stats.set(null);
      this.runs.set([]);
      this.error.set($localize`The dashboard could not be loaded.`);
    } finally {
      this.loading.set(false);
    }
  }

  /** A failed poll leaves the last answer on screen: the panel is a live view, not something to show an error for. */
  private async refreshWork(): Promise<void> {
    try {
      this.work.set(await firstValueFrom(this.workApi.workStatus()));
    } catch {
      // ignored on purpose
    }
  }

  protected campaignName(run: CampaignRun): string {
    return this.campaigns().find((campaign) => campaign.id === run.campaignId)?.name ?? '—';
  }

  /** What each job kind is called in the UI; an unknown kind is shown by its key rather than hidden. */
  protected jobLabel(kind: string | undefined): string {
    switch (kind) {
      case 'WEBSITE_CRAWL':
        return $localize`Crawling company websites`;
      case 'LEGAL_NOTICE_READING':
        return $localize`Reading legal notices with the local model`;
      case 'EMBEDDING':
        return $localize`Computing similarity vectors`;
      case 'GEOCODING':
        return $localize`Looking up coordinates`;
      case 'RESCORING':
        return $localize`Rescoring leads`;
      case 'RETENTION':
        return $localize`Deleting what is past its retention`;
      case 'SCHEDULED_CAMPAIGN_RUN':
        return $localize`Scheduled campaign run`;
      default:
        return kind ?? '—';
    }
  }

  protected readonly busy = computed(() => {
    const work = this.work();
    if (!work) {
      return false;
    }
    return (
      (work.running ?? []).length > 0 ||
      (work.queuedRecords ?? 0) > 0 ||
      (work.jobs ?? []).some((job) => (job.enqueued ?? 0) + (job.scheduled ?? 0) > 0)
    );
  });

  protected barWidth(count: number | undefined): string {
    return `${((count ?? 0) / this.statusMax()) * 100}%`;
  }

  protected statusLabel(status: string | undefined): string {
    return statusLabel(status);
  }

  /**
   * "JOBSUCHE 0 new of 773 fetched" rather than "JOBSUCHE 0/773" (S3-19). The short form read like a failed source,
   * while it says the opposite: every one of the 773 job postings was already known, so there was nothing to store.
   */
  protected sources(run: CampaignRun): string {
    return (run.outcomes ?? [])
      .map((o) => {
        const stored = o.stored ?? 0;
        const fetched = o.fetched ?? 0;
        return `${o.source} ${$localize`${stored}:stored: new of ${fetched}:fetched: fetched`}`;
      })
      .join(' · ');
  }
}
