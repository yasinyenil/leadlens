import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { firstValueFrom } from 'rxjs';
import { SubjectRequestControllerService } from '../../api/api/subject-request-controller.service';
import { SubjectRequest } from '../../api/model/subject-request';
import { SubjectRequestResult } from '../../api/model/subject-request-result';
import { saveFile } from '../../shared/save-file';

/** A person record of the export (organization module, docs/12). */
interface FoundPerson {
  organizationId: string;
  organizationName: string;
  fullName: string;
  role?: string | null;
}

/**
 * Subject requests of docs/12 (S3-05): a person asks what LeadLens stores about them (access) or to have it deleted
 * (erasure, objection). "Find" shows what is stored and offers it as a JSON file for the answer; deleting is per
 * company, because the same name at another company is someone else, or by the email address they gave.
 */
@Component({
  selector: 'app-subject-requests',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    ReactiveFormsModule,
    MatButtonModule,
    MatCardModule,
    MatFormFieldModule,
    MatIconModule,
    MatInputModule,
  ],
  templateUrl: './subject-requests.html',
  styleUrl: './settings.scss',
})
export class SubjectRequests {
  private readonly api = inject(SubjectRequestControllerService);
  private readonly fb = inject(FormBuilder).nonNullable;

  protected readonly form = this.fb.group({
    name: ['', [Validators.required, Validators.minLength(3), Validators.maxLength(200)]],
    email: ['', [Validators.email, Validators.maxLength(320)]],
  });

  protected readonly result = signal<SubjectRequestResult | null>(null);
  /** The query the shown result belongs to, so deleting acts on what is on screen, not on edited fields. */
  private readonly query = signal<{ name: string; email?: string } | null>(null);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly notice = signal<string | null>(null);
  /** The pending deletion awaiting its second click: an organization id, or 'email'. */
  protected readonly confirming = signal<string | null>(null);

  protected readonly persons = computed(
    () =>
      (this.result()?.holdings?.['person'] ?? []).filter(
        (r) => r['kind'] === 'person',
      ) as unknown as FoundPerson[],
  );
  protected readonly counts = computed(() => {
    const holdings = this.result()?.holdings ?? {};
    return {
      persons: this.persons().length,
      contacts: (holdings['person'] ?? []).filter((r) => r['kind'] === 'contact').length,
      notes: holdings['leadActivity']?.length ?? 0,
      pages: holdings['rawDocument']?.length ?? 0,
    };
  });
  protected readonly empty = computed(() => {
    const c = this.counts();
    return c.persons + c.contacts + c.notes + c.pages === 0;
  });
  protected readonly email = computed(() => this.query()?.email);

  protected async find(): Promise<void> {
    if (this.form.invalid || this.busy()) {
      this.form.markAllAsTouched();
      return;
    }
    const { name, email } = this.form.getRawValue();
    this.query.set({ name: name.trim(), email: email.trim() || undefined });
    this.notice.set(null);
    await this.lookUp();
  }

  protected download(): void {
    const result = this.result();
    const query = this.query();
    if (!result || !query) {
      return;
    }
    const body = { subject: query, ...result };
    const day = (result.processedAt ?? new Date().toISOString()).slice(0, 10);
    saveFile(
      new Blob([JSON.stringify(body, null, 2)], { type: 'application/json' }),
      `subject-export-${day}.json`,
    );
  }

  /** At one company (by name) or, with 'email', wherever the address is stored. */
  protected async erase(target: string): Promise<void> {
    const query = this.query();
    if (!query || this.busy()) {
      return;
    }
    if (this.confirming() !== target) {
      this.confirming.set(target);
      return;
    }
    this.confirming.set(null);
    const request: SubjectRequest = {
      type: 'DELETE',
      name: query.name,
      ...(query.email ? { email: query.email } : {}),
      ...(target !== 'email' ? { organizationId: target } : {}),
    };
    this.busy.set(true);
    this.error.set(null);
    try {
      const deletion = await firstValueFrom(this.api.handleSubjectRequest(request));
      const rows = Object.values(deletion.deleted ?? {}).reduce((sum, n) => sum + n, 0);
      const suppressed = deletion.suppressed ?? [];
      const deleted =
        rows === 1
          ? $localize`1 record deleted or redacted.`
          : $localize`${rows} records deleted or redacted.`;
      const hints = suppressed.join(', ');
      this.notice.set(
        deleted + (suppressed.length ? $localize` Suppressed from now on: ${hints}.` : ''),
      );
    } catch (e) {
      this.error.set(this.detail(e, $localize`The data could not be deleted.`));
    } finally {
      this.busy.set(false);
    }
    await this.lookUp();
  }

  private async lookUp(): Promise<void> {
    const query = this.query();
    if (!query) {
      return;
    }
    this.busy.set(true);
    this.error.set(null);
    this.confirming.set(null);
    try {
      this.result.set(
        await firstValueFrom(
          this.api.handleSubjectRequest({
            type: 'EXPORT',
            name: query.name,
            ...(query.email ? { email: query.email } : {}),
          }),
        ),
      );
    } catch (e) {
      this.result.set(null);
      this.error.set(this.detail(e, $localize`The data could not be looked up.`));
    } finally {
      this.busy.set(false);
    }
  }

  private detail(e: unknown, fallback: string): string {
    return (e instanceof HttpErrorResponse ? e.error?.detail : undefined) ?? fallback;
  }
}
