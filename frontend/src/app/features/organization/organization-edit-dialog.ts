import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatCheckboxModule } from '@angular/material/checkbox';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatSelectModule } from '@angular/material/select';
import { firstValueFrom } from 'rxjs';
import { OrganizationControllerService } from '../../api/api/organization-controller.service';
import { OrganizationProfile } from '../../api/model/organization-profile';

/** The employee ranges the schema allows (docs/07). */
const EMPLOYEE_RANGES = ['1-9', '10-49', '50-249', '250-999', '1000+'] as const;

/**
 * Corrects what the sources got wrong (S3-18). Only the fields that changed are sent, and an empty field clears the
 * value rather than leaving the old one — that is how a wrong domain or a nonsense description is removed.
 *
 * <p>Everything changed here is recorded as a manual decision, which the profile then shows behind the source icon
 * and which no later crawl overwrites.
 */
@Component({
  selector: 'app-organization-edit-dialog',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    ReactiveFormsModule,
    MatDialogModule,
    MatFormFieldModule,
    MatInputModule,
    MatSelectModule,
    MatCheckboxModule,
    MatButtonModule,
  ],
  template: `
    <h2 mat-dialog-title i18n>Correct the company</h2>
    <mat-dialog-content>
      <form [formGroup]="form" class="org-edit-form">
        <mat-form-field>
          <mat-label i18n>Company name</mat-label>
          <input matInput formControlName="name" maxlength="300" />
          <mat-hint i18n>The old name is kept as an alias, so nothing is lost.</mat-hint>
        </mat-form-field>
        <div class="org-edit-row">
          <mat-form-field>
            <mat-label i18n>Legal form</mat-label>
            <input matInput formControlName="legalForm" maxlength="100" placeholder="GmbH" />
          </mat-form-field>
          <mat-form-field>
            <mat-label i18n>Domain</mat-label>
            <input matInput formControlName="domain" maxlength="253" placeholder="example.de" />
          </mat-form-field>
        </div>
        <div class="org-edit-row">
          <mat-form-field>
            <mat-label i18n>Register court</mat-label>
            <input matInput formControlName="registerCourt" maxlength="200" />
          </mat-form-field>
          <mat-form-field>
            <mat-label i18n>Register number</mat-label>
            <input matInput formControlName="registerNumber" maxlength="100" />
          </mat-form-field>
        </div>
        <div class="org-edit-row">
          <mat-form-field>
            <mat-label i18n>VAT identification number</mat-label>
            <input matInput formControlName="vatId" maxlength="40" />
          </mat-form-field>
          <mat-form-field>
            <mat-label i18n>Employees</mat-label>
            <mat-select formControlName="employeeRange">
              <mat-option value="" i18n>not known</mat-option>
              @for (range of ranges; track range) {
                <mat-option [value]="range">{{ range }}</mat-option>
              }
            </mat-select>
          </mat-form-field>
        </div>
        <mat-form-field>
          <mat-label i18n>Description</mat-label>
          <textarea matInput formControlName="description" rows="3" maxlength="4000"></textarea>
        </mat-form-field>
        <mat-checkbox formControlName="staffingAgency" i18n
          >Staffing agency — its job postings are not counted as its own hiring</mat-checkbox
        >
      </form>
      @if (error(); as message) {
        <p class="org-edit-error" role="alert">{{ message }}</p>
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
    .org-edit-form {
      display: flex;
      flex-direction: column;
      gap: 0.5rem;
      min-width: min(34rem, 84vw);
    }

    .org-edit-row {
      display: flex;
      gap: 1rem;
      flex-wrap: wrap;

      mat-form-field {
        flex: 1 1 14rem;
      }
    }

    .org-edit-error {
      color: var(--mat-sys-error);
    }
  `,
})
export class OrganizationEditDialog {
  protected readonly organization = inject<OrganizationProfile>(MAT_DIALOG_DATA);
  private readonly dialog = inject(MatDialogRef<OrganizationEditDialog, OrganizationProfile>);
  private readonly api = inject(OrganizationControllerService);

  protected readonly ranges = EMPLOYEE_RANGES;
  protected readonly saving = signal(false);
  protected readonly error = signal<string | null>(null);

  protected readonly form = inject(FormBuilder).nonNullable.group({
    name: [this.organization.name ?? '', [Validators.required, Validators.maxLength(300)]],
    legalForm: this.organization.legalForm ?? '',
    domain: this.organization.domain ?? '',
    registerCourt: this.organization.registerCourt ?? '',
    registerNumber: this.organization.registerNumber ?? '',
    vatId: this.organization.vatId ?? '',
    employeeRange: this.organization.employeeRange ?? '',
    description: this.organization.description ?? '',
    staffingAgency: this.organization.staffingAgency ?? false,
  });

  protected async save(): Promise<void> {
    this.saving.set(true);
    this.error.set(null);
    try {
      const saved = await firstValueFrom(
        this.api.patchOrganization(this.organization.id!, this.changes()),
      );
      this.dialog.close(saved);
    } catch (e) {
      const detail = e instanceof HttpErrorResponse ? e.error?.detail : undefined;
      this.error.set(detail ?? $localize`The correction could not be saved.`);
    } finally {
      this.saving.set(false);
    }
  }

  /** Only what actually changed: a field that is not sent keeps whatever a source proved about it. */
  private changes(): Record<string, string | boolean> {
    const before = this.organization as Record<string, unknown>;
    const now = this.form.getRawValue() as Record<string, string | boolean>;
    const changed: Record<string, string | boolean> = {};
    for (const [field, value] of Object.entries(now)) {
      const previous = typeof value === 'boolean' ? (before[field] ?? false) : (before[field] ?? '');
      if (value !== previous) {
        changed[field] = typeof value === 'string' ? value.trim() : value;
      }
    }
    return changed;
  }
}
