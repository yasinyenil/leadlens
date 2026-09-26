import { DatePipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  signal,
  untracked,
} from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatSelectModule } from '@angular/material/select';
import { firstValueFrom } from 'rxjs';
import { LeadControllerService } from '../../api/api/lead-controller.service';
import { Lead } from '../../api/model/lead';
import { LeadActivity } from '../../api/model/lead-activity';
import { ScoreBadge } from '../../shared/ui/score-badge/score-badge';
import { LEAD_STATUSES, statusLabel } from '../../shared/ui/status-chip/lead-status';

/**
 * The sales side of a company on its profile (S3-01, docs/11 "status dropdown" and "activity"): its lead in each
 * campaign that found it, the status, and the history of what people did, with a form to add to it. A status change
 * shows up in the history at once, because the backend writes it there.
 */
@Component({
  selector: 'app-lead-panel',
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
    ScoreBadge,
  ],
  templateUrl: './lead-panel.html',
  styleUrl: './lead-panel.scss',
})
export class LeadPanel {
  private readonly api = inject(LeadControllerService);

  readonly organizationId = input.required<string>();

  protected readonly statuses = LEAD_STATUSES;
  protected readonly statusLabel = statusLabel;
  protected readonly leads = signal<Lead[]>([]);
  protected readonly selectedId = signal<string | null>(null);
  protected readonly history = signal<LeadActivity[]>([]);
  protected readonly loaded = signal(false);
  protected readonly saving = signal(false);
  protected readonly error = signal<string | null>(null);

  protected readonly selected = computed(
    () => this.leads().find((lead) => lead.id === this.selectedId()) ?? null,
  );

  protected readonly form = inject(FormBuilder).nonNullable.group({
    type: 'NOTE',
    body: ['', [Validators.required, Validators.maxLength(4000)]],
  });

  constructor() {
    effect(() => {
      const id = this.organizationId();
      untracked(() => void this.load(id));
    });
  }

  protected async select(leadId: string): Promise<void> {
    this.selectedId.set(leadId);
    await this.loadHistory(leadId);
  }

  protected async changeStatus(status: string): Promise<void> {
    const lead = this.selected();
    if (!lead || status === lead.status) {
      return;
    }
    this.error.set(null);
    try {
      const updated = await firstValueFrom(this.api.changeLeadStatus(lead.id!, { status }));
      this.leads.update((rows) => rows.map((row) => (row.id === updated.id ? updated : row)));
      await this.loadHistory(lead.id!);
    } catch (e) {
      this.error.set(this.message(e, $localize`The status could not be changed.`));
    }
  }

  protected async addActivity(): Promise<void> {
    const lead = this.selected();
    if (!lead || this.form.invalid) {
      return;
    }
    const { type, body } = this.form.getRawValue();
    this.saving.set(true);
    this.error.set(null);
    try {
      const created = await firstValueFrom(
        this.api.addLeadActivity(lead.id!, { type, body: body.trim() }),
      );
      this.history.update((rows) => [created, ...rows]);
      this.form.reset({ type, body: '' });
    } catch (e) {
      this.error.set(this.message(e, $localize`The entry could not be saved.`));
    } finally {
      this.saving.set(false);
    }
  }

  protected icon(type: string | undefined): string {
    switch (type) {
      case 'CALL':
        return 'call';
      case 'MEETING':
        return 'groups';
      case 'STATUS_CHANGE':
        return 'swap_horiz';
      case 'EXPORT':
        return 'download';
      default:
        return 'sticky_note_2';
    }
  }

  protected typeLabel(type: string | undefined): string {
    return type === 'STATUS_CHANGE' ? $localize`Status` : statusLabel(type);
  }

  private async load(organizationId: string): Promise<void> {
    this.loaded.set(false);
    this.error.set(null);
    try {
      const leads = await firstValueFrom(this.api.leadsOfOrganization(organizationId));
      this.leads.set(leads);
      const first = leads[0]?.id;
      this.selectedId.set(first ?? null);
      if (first) {
        await this.loadHistory(first);
      } else {
        this.history.set([]);
      }
    } catch {
      this.error.set($localize`The leads of this company could not be loaded.`);
    } finally {
      this.loaded.set(true);
    }
  }

  private async loadHistory(leadId: string): Promise<void> {
    this.history.set(await firstValueFrom(this.api.listLeadActivities(leadId)));
  }

  private message(e: unknown, fallback: string): string {
    const detail = e instanceof HttpErrorResponse ? e.error?.detail : undefined;
    return detail ?? fallback;
  }
}
