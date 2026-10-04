import { statusLabel } from '../../shared/ui/status-chip/lead-status';
import { DatePipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MatDialog } from '@angular/material/dialog';
import { MatIconModule } from '@angular/material/icon';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatSlideToggleModule } from '@angular/material/slide-toggle';
import { MatTableModule } from '@angular/material/table';
import { MatTooltipModule } from '@angular/material/tooltip';
import { ListPages } from '../../shared/ui/pager/list-pages';
import { Pager } from '../../shared/ui/pager/pager';
import { StatusChip } from '../../shared/ui/status-chip/status-chip';
import { RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { CampaignControllerService } from '../../api/api/campaign-controller.service';
import { CampaignRunControllerService } from '../../api/api/campaign-run-controller.service';
import { CampaignView } from '../../api/model/campaign-view';
import { EditDialog } from './edit-dialog';
import { RunHistoryDialog } from './run-history-dialog';
import { ScheduleDialog } from './schedule-dialog';
import { describeSchedule } from './schedule';

/** How often the list asks again while a campaign is running, so the row changes when the run ends (S3-23). */
const RUNNING_REFRESH_MS = 5000;

/**
 * The campaign list (S1-02): what exists, where it searches, and a button to run it now (S1-12).
 *
 * The run is started and left alone: it collects in the background, and its leads appear on the leads page.
 */
@Component({
  selector: 'app-campaigns',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    DatePipe,
    RouterLink,
    MatTableModule,
    MatButtonModule,
    MatIconModule,
    MatProgressBarModule,
    MatTooltipModule,
    MatSlideToggleModule,
    Pager,
    StatusChip,
  ],
  templateUrl: './campaigns.html',
  styleUrl: './campaigns.scss',
})
export class Campaigns implements OnInit {
  private readonly campaignsApi = inject(CampaignControllerService);
  private readonly runsApi = inject(CampaignRunControllerService);
  private readonly dialog = inject(MatDialog);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly columns = [
    'name',
    'region',
    'sources',
    'schedule',
    'lastRun',
    'status',
    'createdAt',
    'actions',
  ] as const;
  /** Archived campaigns are hidden by default (docs/10); this is how they are found again. */
  protected readonly includeArchived = signal(false);
  protected readonly notice = signal<string | null>(null);
  /** The campaign whose archiving has been asked for once; a second click does it. */
  protected readonly confirmingArchive = signal<string | null>(null);

  /** One page of campaigns, paged by the shared pager (S3-17). */
  protected readonly pages = new ListPages<CampaignView>(
    (page, limit) => firstValueFrom(this.campaignsApi.list(page, limit, this.includeArchived())),
    $localize`The campaigns could not be loaded.`,
  );

  protected readonly campaigns = this.pages.items;
  protected readonly loading = this.pages.busy;
  private readonly loadError = signal<string | null>(null);
  protected readonly error = computed(() => this.loadError() ?? this.pages.error());

  async ngOnInit(): Promise<void> {
    // Keeps asking while something is running, and does nothing once nothing is.
    const polling = setInterval(() => {
      if (this.campaigns().some((campaign) => this.isRunning(campaign))) {
        void this.pages.refresh();
      }
    }, RUNNING_REFRESH_MS);
    this.destroyRef.onDestroy(() => clearInterval(polling));
    await this.pages.reload();
  }

  /** A run that is still going is the one thing on this page that is happening right now (S3-23). */
  protected isRunning(campaign: CampaignView): boolean {
    return campaign.lastRunStatus === 'RUNNING';
  }

  protected async showArchived(include: boolean): Promise<void> {
    this.includeArchived.set(include);
    await this.pages.reload();
  }

  protected region(campaign: CampaignView): string {
    if (campaign.regionType === 'RADIUS') {
      return $localize`${campaign.radiusKm} km around ${campaign.centerLatitude}, ${campaign.centerLongitude}`;
    }
    return campaign.regionName ?? campaign.regionCode ?? '—';
  }

  protected schedule(campaign: CampaignView): string {
    return describeSchedule(campaign.scheduleCron);
  }

  protected async editSchedule(campaign: CampaignView): Promise<void> {
    const updated = await firstValueFrom(
      this.dialog
        .open<ScheduleDialog, CampaignView, CampaignView>(ScheduleDialog, { data: campaign })
        .afterClosed(),
    );
    if (updated) {
      this.notice.set(`${updated.name}: ${describeSchedule(updated.scheduleCron).toLowerCase()}.`);
      await this.pages.reload();
    }
  }

  protected async edit(campaign: CampaignView): Promise<void> {
    const updated = await firstValueFrom(
      this.dialog
        .open<EditDialog, CampaignView, CampaignView>(EditDialog, { data: campaign })
        .afterClosed(),
    );
    if (updated) {
      this.notice.set($localize`${updated.name} was saved.`);
      await this.pages.reload();
    }
  }

  /**
   * Archiving, not deleting: the campaign stops running and leaves the list, while its leads, notes and provenance
   * stay (that is what the API does). Asked twice rather than in a dialog, like the suppression list does it.
   */
  protected async archive(campaign: CampaignView): Promise<void> {
    if (this.confirmingArchive() !== campaign.id) {
      this.confirmingArchive.set(campaign.id ?? null);
      return;
    }
    this.confirmingArchive.set(null);
    this.notice.set(null);
    this.loadError.set(null);
    try {
      await firstValueFrom(this.campaignsApi.archive(campaign.id!));
      this.notice.set($localize`${campaign.name} was archived.`);
      await this.pages.reload();
    } catch (e) {
      const detail = e instanceof HttpErrorResponse ? e.error?.detail : undefined;
      this.loadError.set(
        $localize`${campaign.name} could not be archived: ${detail ?? $localize`unknown error`}.`,
      );
    }
  }

  protected showRuns(campaign: CampaignView): void {
    this.dialog.open(RunHistoryDialog, { data: campaign, width: '64rem', maxWidth: '95vw' });
  }

  protected async run(campaign: CampaignView): Promise<void> {
    this.notice.set(null);
    this.loadError.set(null);
    try {
      await firstValueFrom(this.runsApi.startCampaignRun(campaign.id!));
      this.notice.set(
        $localize`${campaign.name} is running. Its leads appear on the leads page as they come in.`,
      );
      // the row shows the run at once, and the list keeps itself up to date until it ends
      await this.pages.refresh();
    } catch (e) {
      // 409 carries the reason: not active, no sources, no approved keyword, already running (S1-12)
      const detail = e instanceof HttpErrorResponse ? e.error?.detail : undefined;
      this.loadError.set(
        $localize`${campaign.name} could not be started: ${detail ?? $localize`unknown error`}.`,
      );
    }
  }

  protected readonly statusLabel = statusLabel;

  /** Accessible names of the row actions, translated (S3-11). */
  protected readonly labels = {
    run: (name: string | undefined) => $localize`Run ${name}`,
    schedule: (name: string | undefined) => $localize`Schedule of ${name}`,
    runs: (name: string | undefined) => $localize`Runs of ${name}`,
    edit: (name: string | undefined) => $localize`Edit ${name}`,
    archive: (name: string | undefined) => $localize`Archive ${name}`,
  };
}
