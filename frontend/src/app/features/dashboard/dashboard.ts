import { statusLabel } from '../../shared/ui/status-chip/lead-status';
import { DatePipe } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { MatCardModule } from '@angular/material/card';
import { MatFormFieldModule } from '@angular/material/form-field';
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
import { DailyChart } from './daily-chart';

/** How many runs the "last runs" table shows; the full history is one click away on the campaigns page. */
const RUNS = 5;

/**
 * The dashboard of docs/11 (S2-07), per campaign: four KPI tiles, leads per status, new leads per day, and the
 * last runs. Every number comes from the backend in one snapshot (`GET /campaigns/{id}/stats`), so the tiles and
 * the charts never disagree.
 */
@Component({
  selector: 'app-dashboard',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    DatePipe,
    RouterLink,
    MatCardModule,
    MatFormFieldModule,
    MatSelectModule,
    MatProgressBarModule,
    MatTableModule,
    DailyChart,
  ],
  templateUrl: './dashboard.html',
  styleUrl: './dashboard.scss',
})
export class Dashboard implements OnInit {
  private readonly campaignsApi = inject(CampaignControllerService);
  private readonly leadsApi = inject(LeadControllerService);
  private readonly runsApi = inject(CampaignRunControllerService);

  protected readonly campaigns = signal<CampaignView[]>([]);
  protected readonly campaignsLoaded = signal(false);
  protected readonly campaignId = signal<string | null>(null);
  protected readonly stats = signal<CampaignStats | null>(null);
  protected readonly runs = signal<CampaignRun[]>([]);
  protected readonly loading = signal(false);
  protected readonly error = signal<string | null>(null);

  protected readonly runColumns = ['startedAt', 'status', 'sources'] as const;

  /** The longest bar fills the track; the others are drawn to the same scale. */
  protected readonly statusMax = computed(() =>
    Math.max(1, ...(this.stats()?.byStatus ?? []).map((s) => s.count ?? 0)),
  );

  async ngOnInit(): Promise<void> {
    try {
      const page = await firstValueFrom(this.campaignsApi.list());
      this.campaigns.set(page.items ?? []);
      const first = this.campaigns()[0]?.id;
      if (first) {
        await this.selectCampaign(first);
      }
    } catch {
      this.error.set($localize`The campaigns could not be loaded.`);
    } finally {
      this.campaignsLoaded.set(true);
    }
  }

  protected async selectCampaign(campaignId: string): Promise<void> {
    this.campaignId.set(campaignId);
    this.loading.set(true);
    this.error.set(null);
    try {
      const [stats, runs] = await Promise.all([
        firstValueFrom(this.leadsApi.campaignStats(campaignId)),
        firstValueFrom(this.runsApi.listCampaignRuns(campaignId)),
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

  protected barWidth(count: number | undefined): string {
    return `${((count ?? 0) / this.statusMax()) * 100}%`;
  }

  protected statusLabel(status: string | undefined): string {
    return statusLabel(status);
  }

  protected sources(run: CampaignRun): string {
    return (run.outcomes ?? [])
      .map((o) => `${o.source} ${o.stored ?? 0}/${o.fetched ?? 0}`)
      .join(' · ');
  }
}
