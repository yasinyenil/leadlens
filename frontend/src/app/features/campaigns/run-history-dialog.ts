import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialogModule } from '@angular/material/dialog';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatTableModule } from '@angular/material/table';
import { firstValueFrom } from 'rxjs';
import { CampaignRunControllerService } from '../../api/api/campaign-run-controller.service';
import { CampaignRun } from '../../api/model/campaign-run';
import { CampaignView } from '../../api/model/campaign-view';

/**
 * The run history of one campaign (S2-08): when it ran, who or what started it, how it ended and what each source
 * delivered. Newest first, as the API returns it.
 */
@Component({
  selector: 'app-run-history-dialog',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [DatePipe, MatDialogModule, MatButtonModule, MatProgressBarModule, MatTableModule],
  template: `
    <h2 mat-dialog-title i18n>Runs of {{ campaign.name }}</h2>
    <mat-dialog-content>
      @if (loading()) {
        <mat-progress-bar mode="indeterminate" aria-label="Loading the runs" i18n-aria-label />
      } @else if (error(); as message) {
        <p class="history-error" role="alert">{{ message }}</p>
      } @else if (runs().length === 0) {
        <p i18n>This campaign has not run yet.</p>
      } @else {
        <table mat-table [dataSource]="runs()" class="history-table">
          <ng-container matColumnDef="startedAt">
            <th mat-header-cell *matHeaderCellDef i18n>Started</th>
            <td mat-cell *matCellDef="let run">{{ run.startedAt | date: 'dd.MM.yyyy HH:mm' }}</td>
          </ng-container>
          <ng-container matColumnDef="trigger">
            <th mat-header-cell *matHeaderCellDef i18n>Started by</th>
            <td mat-cell *matCellDef="let run">{{ trigger(run) }}</td>
          </ng-container>
          <ng-container matColumnDef="duration">
            <th mat-header-cell *matHeaderCellDef i18n>Took</th>
            <td mat-cell *matCellDef="let run">{{ duration(run) }}</td>
          </ng-container>
          <ng-container matColumnDef="status">
            <th mat-header-cell *matHeaderCellDef i18n>Status</th>
            <td mat-cell *matCellDef="let run">
              {{ label(run.status) }}
              @if (run.error) {
                <div class="history-detail">{{ run.error }}</div>
              }
            </td>
          </ng-container>
          <ng-container matColumnDef="sources">
            <th mat-header-cell *matHeaderCellDef i18n>Stored / fetched</th>
            <td mat-cell *matCellDef="let run">
              @for (outcome of run.outcomes ?? []; track outcome.source) {
                <div>
                  {{ outcome.source }} {{ outcome.stored ?? 0 }}/{{ outcome.fetched ?? 0 }}
                  @if (outcome.error) {
                    <span class="history-detail">— {{ outcome.error }}</span>
                  }
                </div>
              } @empty {
                —
              }
            </td>
          </ng-container>
          <tr mat-header-row *matHeaderRowDef="columns"></tr>
          <tr mat-row *matRowDef="let row; columns: columns"></tr>
        </table>
      }
    </mat-dialog-content>
    <mat-dialog-actions align="end">
      <button matButton mat-dialog-close type="button" i18n>Close</button>
    </mat-dialog-actions>
  `,
  styles: `
    .history-table {
      width: 100%;
    }

    .history-detail {
      color: var(--mat-sys-on-surface-variant);
      font: var(--mat-sys-body-small);
    }

    .history-error {
      color: var(--mat-sys-error);
    }
  `,
})
export class RunHistoryDialog implements OnInit {
  protected readonly campaign = inject<CampaignView>(MAT_DIALOG_DATA);
  private readonly runsApi = inject(CampaignRunControllerService);

  protected readonly columns = ['startedAt', 'trigger', 'duration', 'status', 'sources'] as const;
  protected readonly runs = signal<CampaignRun[]>([]);
  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);

  async ngOnInit(): Promise<void> {
    try {
      this.runs.set(await firstValueFrom(this.runsApi.listCampaignRuns(this.campaign.id!)));
    } catch {
      this.error.set($localize`The runs could not be loaded.`);
    } finally {
      this.loading.set(false);
    }
  }

  protected trigger(run: CampaignRun): string {
    return run.triggeredBy === 'schedule' ? 'Schedule' : (run.triggeredBy ?? '—');
  }

  protected label(status: string | undefined): string {
    return status ? status.charAt(0) + status.slice(1).toLowerCase() : '—';
  }

  /** "4 min", "35 s"; a run still going says so. */
  protected duration(run: CampaignRun): string {
    if (!run.startedAt || !run.finishedAt) {
      return run.status === 'RUNNING' ? 'running' : '—';
    }
    const seconds = Math.round((Date.parse(run.finishedAt) - Date.parse(run.startedAt)) / 1000);
    return seconds < 60 ? `${seconds} s` : `${Math.round(seconds / 60)} min`;
  }
}
