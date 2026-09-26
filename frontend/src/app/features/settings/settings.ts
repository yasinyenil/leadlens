import { DatePipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatSelectModule } from '@angular/material/select';
import { MatTableModule } from '@angular/material/table';
import { firstValueFrom } from 'rxjs';
import { SuppressionControllerService } from '../../api/api/suppression-controller.service';
import { NewSuppression } from '../../api/model/new-suppression';
import { Suppression } from '../../api/model/suppression';
import { SubjectRequests } from './subject-requests';

type Kind = 'DOMAIN' | 'EMAIL' | 'PHONE' | 'ORG_REGISTER';

/** The kinds an operator adds by hand; "person at a company" comes with subject requests (S3-05). */
const KINDS: { value: Kind; label: string; placeholder: string }[] = [
  { value: 'DOMAIN', label: $localize`Domain`, placeholder: 'rheinlager.de' },
  { value: 'EMAIL', label: $localize`Email address`, placeholder: 'info@rheinlager.de' },
  { value: 'PHONE', label: $localize`Phone number`, placeholder: '+49 2151 123456' },
  { value: 'ORG_REGISTER', label: $localize`Register number`, placeholder: 'HRB 1234' },
];

const LABELS: Record<string, string> = {
  ...Object.fromEntries(KINDS.map((k) => [k.value, k.label])),
  PERSON_NAME_ORG: $localize`Person at a company`,
};

/**
 * The suppression list of docs/12 (S3-03): companies, addresses and numbers that must never be collected or exported
 * again. The server keeps only a hash and a masked hint, so the list shows "in…@rheinlager.de", never the value.
 */
@Component({
  selector: 'app-settings',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    DatePipe,
    ReactiveFormsModule,
    MatButtonModule,
    MatCardModule,
    MatFormFieldModule,
    MatIconModule,
    MatInputModule,
    MatSelectModule,
    MatTableModule,
    SubjectRequests,
  ],
  templateUrl: './settings.html',
  styleUrl: './settings.scss',
})
export class Settings implements OnInit {
  private readonly api = inject(SuppressionControllerService);
  private readonly fb = inject(FormBuilder).nonNullable;

  protected readonly kinds = KINDS;
  protected readonly columns = ['kind', 'hint', 'reason', 'createdBy', 'createdAt', 'actions'];
  protected readonly entries = signal<Suppression[]>([]);
  protected readonly saving = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly notice = signal<string | null>(null);
  /** The entry whose removal waits for a second click. */
  protected readonly confirming = signal<string | null>(null);

  protected readonly form = this.fb.group({
    kind: this.fb.control<Kind>('DOMAIN'),
    value: ['', [Validators.required, Validators.maxLength(300)]],
    court: ['', Validators.maxLength(100)],
    reason: ['', [Validators.required, Validators.maxLength(500)]],
  });

  private readonly kind = toSignal(this.form.controls.kind.valueChanges, {
    initialValue: this.form.controls.kind.value,
  });
  protected readonly isRegister = computed(() => this.kind() === 'ORG_REGISTER');
  protected readonly placeholder = computed(
    () => KINDS.find((k) => k.value === this.kind())?.placeholder ?? '',
  );

  async ngOnInit(): Promise<void> {
    try {
      this.entries.set(await firstValueFrom(this.api.listSuppressions()));
    } catch {
      this.error.set($localize`The suppression list could not be loaded.`);
    }
  }

  protected label(kind: string | undefined): string {
    return (kind && LABELS[kind]) || kind || '';
  }

  protected async add(): Promise<void> {
    if (this.form.invalid || this.saving()) {
      this.form.markAllAsTouched();
      return;
    }
    const { kind, value, court, reason } = this.form.getRawValue();
    if (kind === 'ORG_REGISTER' && !court.trim()) {
      this.form.controls.court.setErrors({ required: true });
      this.form.controls.court.markAsTouched();
      return;
    }
    const request: NewSuppression = {
      kind,
      value: kind === 'ORG_REGISTER' ? `${court.trim()}|${value.trim()}` : value.trim(),
      reason: reason.trim(),
    };
    this.saving.set(true);
    this.error.set(null);
    this.notice.set(null);
    try {
      const entry = await firstValueFrom(this.api.addSuppression(request));
      this.entries.update((rows) => [entry, ...rows]);
      this.notice.set($localize`${this.label(kind)} ${entry.hint} is suppressed from now on.`);
      this.form.reset({ kind });
    } catch (e) {
      const detail = e instanceof HttpErrorResponse ? e.error?.detail : undefined;
      this.error.set(detail ?? $localize`The entry could not be added.`);
    } finally {
      this.saving.set(false);
    }
  }

  protected async remove(entry: Suppression): Promise<void> {
    if (!entry.id) {
      return;
    }
    if (this.confirming() !== entry.id) {
      this.confirming.set(entry.id);
      return;
    }
    this.confirming.set(null);
    this.error.set(null);
    this.notice.set(null);
    try {
      await firstValueFrom(this.api.removeSuppression(entry.id));
      this.entries.update((rows) => rows.filter((row) => row.id !== entry.id));
      this.notice.set($localize`${this.label(entry.kind)} ${entry.hint} can be collected again.`);
    } catch (e) {
      const detail = e instanceof HttpErrorResponse ? e.error?.detail : undefined;
      this.error.set(detail ?? $localize`The entry could not be removed.`);
    }
  }

  protected removeLabel(hint: string | undefined): string {
    return $localize`Remove ${hint}`;
  }
}
