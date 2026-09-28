import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatSelectModule } from '@angular/material/select';
import { firstValueFrom } from 'rxjs';
import { CampaignControllerService } from '../../api/api/campaign-controller.service';
import { CampaignView } from '../../api/model/campaign-view';

/** The sources a campaign can collect from. WEBSITE is not offered: crawling follows every website that is found. */
const SOURCES = [
  { value: CampaignView.SourcesEnum.Osm, label: 'OpenStreetMap' },
  { value: CampaignView.SourcesEnum.Jobsuche, label: 'Jobsuche' },
  { value: CampaignView.SourcesEnum.Wikidata, label: 'Wikidata' },
  { value: CampaignView.SourcesEnum.Places, label: 'Google Places' },
] as const;

/**
 * Changes what a campaign is called, what it says, where it collects from and whether it is active (S3-16). The
 * region and the keywords are not edited here: changing them changes what the campaign means, and the wizard asks
 * for them with their suggestions.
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
  ],
  template: `
    <h2 mat-dialog-title i18n>Edit campaign</h2>
    <mat-dialog-content>
      <form [formGroup]="form" class="edit-form">
        <mat-form-field>
          <mat-label i18n>Name</mat-label>
          <input matInput formControlName="name" maxlength="200" />
        </mat-form-field>
        <mat-form-field>
          <mat-label i18n>Description</mat-label>
          <textarea matInput formControlName="description" rows="3" maxlength="2000"></textarea>
        </mat-form-field>
        <mat-form-field>
          <mat-label i18n>Sources</mat-label>
          <mat-select formControlName="sources" multiple>
            @for (source of sources; track source.value) {
              <mat-option [value]="source.value">{{ source.label }}</mat-option>
            }
          </mat-select>
          <mat-hint i18n>Company websites are always followed when a source finds one.</mat-hint>
        </mat-form-field>
        <mat-form-field>
          <mat-label i18n>Status</mat-label>
          <mat-select formControlName="status">
            <mat-option value="ACTIVE" i18n>Active</mat-option>
            <mat-option value="PAUSED" i18n>Paused — no runs, leads stay</mat-option>
          </mat-select>
        </mat-form-field>
      </form>
      @if (error(); as message) {
        <p class="edit-error" role="alert">{{ message }}</p>
      }
    </mat-dialog-content>
    <mat-dialog-actions align="end">
      <button matButton mat-dialog-close type="button" i18n>Cancel</button>
      <button
        matButton="filled"
        type="button"
        [disabled]="saving() || form.invalid"
        (click)="save()"
        i18n
      >
        Save
      </button>
    </mat-dialog-actions>
  `,
  styles: `
    .edit-form {
      display: flex;
      flex-direction: column;
      gap: 0.5rem;
      min-width: min(28rem, 80vw);
    }

    .edit-error {
      color: var(--mat-sys-error);
    }
  `,
})
export class EditDialog {
  protected readonly campaign = inject<CampaignView>(MAT_DIALOG_DATA);
  private readonly dialog = inject(MatDialogRef<EditDialog, CampaignView>);
  private readonly campaignsApi = inject(CampaignControllerService);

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
  protected readonly saving = signal(false);
  protected readonly error = signal<string | null>(null);

  protected async save(): Promise<void> {
    const { name, description, sources, status } = this.form.getRawValue();
    this.saving.set(true);
    this.error.set(null);
    try {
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
}
