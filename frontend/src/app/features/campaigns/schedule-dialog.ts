import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { FormBuilder, ReactiveFormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatSelectModule } from '@angular/material/select';
import { firstValueFrom } from 'rxjs';
import { CampaignControllerService } from '../../api/api/campaign-controller.service';
import { CampaignView } from '../../api/model/campaign-view';
import { CUSTOM, SCHEDULE_PRESETS, presetOf } from './schedule';

/**
 * Changes when a campaign runs by itself (S2-08). Closes with the updated campaign; the backend checks the cron,
 * so its message is shown as it is.
 */
@Component({
  selector: 'app-schedule-dialog',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    ReactiveFormsModule,
    MatDialogModule,
    MatFormFieldModule,
    MatSelectModule,
    MatInputModule,
    MatButtonModule,
  ],
  template: `
    <h2 mat-dialog-title i18n>Schedule of {{ campaign.name }}</h2>
    <mat-dialog-content>
      <form [formGroup]="form" class="schedule-form">
        <mat-form-field>
          <mat-label i18n>Runs</mat-label>
          <mat-select formControlName="preset">
            @for (preset of presets; track preset.cron) {
              <mat-option [value]="preset.cron">{{ preset.label }}</mat-option>
            }
            <mat-option [value]="custom" i18n>Custom (cron)</mat-option>
          </mat-select>
        </mat-form-field>
        @if (preset() === custom) {
          <mat-form-field subscriptSizing="dynamic">
            <mat-label i18n>Cron expression</mat-label>
            <input matInput formControlName="cron" placeholder="0 2 * * *" />
            <mat-hint i18n
              >minute hour day month weekday, German time; at most once an hour</mat-hint
            >
          </mat-form-field>
        }
      </form>
      @if (error(); as message) {
        <p class="schedule-error" role="alert">{{ message }}</p>
      }
    </mat-dialog-content>
    <mat-dialog-actions align="end">
      <button matButton mat-dialog-close type="button" i18n>Cancel</button>
      <button matButton="filled" type="button" [disabled]="saving()" (click)="save()" i18n>
        Save
      </button>
    </mat-dialog-actions>
  `,
  styles: `
    .schedule-form {
      display: flex;
      flex-direction: column;
      gap: 0.5rem;
      min-width: min(24rem, 80vw);
    }

    .schedule-error {
      color: var(--mat-sys-error);
    }
  `,
})
export class ScheduleDialog {
  protected readonly campaign = inject<CampaignView>(MAT_DIALOG_DATA);
  private readonly dialog = inject(MatDialogRef<ScheduleDialog, CampaignView>);
  private readonly campaignsApi = inject(CampaignControllerService);

  protected readonly presets = SCHEDULE_PRESETS;
  protected readonly custom = CUSTOM;
  protected readonly form = inject(FormBuilder).nonNullable.group({
    preset: presetOf(this.campaign.scheduleCron),
    cron: this.campaign.scheduleCron ?? '',
  });
  protected readonly preset = toSignal(this.form.controls.preset.valueChanges, {
    initialValue: this.form.controls.preset.value,
  });
  protected readonly saving = signal(false);
  protected readonly error = signal<string | null>(null);

  protected async save(): Promise<void> {
    const { preset, cron } = this.form.getRawValue();
    // '' clears the schedule: PATCH treats a missing field as "unchanged", so manual-only is sent explicitly
    const scheduleCron = preset === CUSTOM ? cron.trim() : preset;
    this.saving.set(true);
    this.error.set(null);
    try {
      const updated = await firstValueFrom(
        this.campaignsApi.patch(this.campaign.id!, { scheduleCron }),
      );
      this.dialog.close(updated);
    } catch (e) {
      const detail = e instanceof HttpErrorResponse ? e.error?.detail : undefined;
      this.error.set(detail ?? $localize`The schedule could not be saved.`);
    } finally {
      this.saving.set(false);
    }
  }
}
