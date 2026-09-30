import { ChangeDetectionStrategy, Component, OnInit, computed, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatSelectModule } from '@angular/material/select';
import { MatButtonToggleModule } from '@angular/material/button-toggle';
import { MatTableModule } from '@angular/material/table';
import { MatTooltipModule } from '@angular/material/tooltip';
import { Router, RouterLink } from '@angular/router';
import { MatCheckboxModule } from '@angular/material/checkbox';
import { LeadMap } from '../../shared/ui/map/lead-map';
import { Pager } from '../../shared/ui/pager/pager';
import { ScoreBadge } from '../../shared/ui/score-badge/score-badge';
import { LEAD_STATUSES, statusLabel } from '../../shared/ui/status-chip/lead-status';
import { StatusChip } from '../../shared/ui/status-chip/status-chip';
import { toSignal } from '@angular/core/rxjs-interop';
import { startWith } from 'rxjs';
import { LeadsStore } from './leads-store';

/** How the date filter is being asked: not at all, one exact day, or a range (S3-20). */
type DateMode = '' | 'on' | 'range';

/**
 * The leads table of docs/11: name, category, city, score, status, with a filter panel beside it.
 *
 * The score badge explains itself on hover (S2-06); a lead that was never scored shows a dash rather than a 0.
 */
@Component({
  selector: 'app-leads',
  changeDetection: ChangeDetectionStrategy.OnPush,
  providers: [LeadsStore],
  imports: [
    ReactiveFormsModule,
    RouterLink,
    MatCardModule,
    MatTableModule,
    MatButtonToggleModule,
    LeadMap,
    MatFormFieldModule,
    MatInputModule,
    MatSelectModule,
    MatButtonModule,
    MatIconModule,
    MatProgressBarModule,
    MatTooltipModule,
    MatCheckboxModule,
    Pager,
    ScoreBadge,
    StatusChip,
  ],
  templateUrl: './leads.html',
  styleUrl: './leads.scss',
})
export class Leads implements OnInit {
  protected readonly store = inject(LeadsStore);
  private readonly router = inject(Router);

  protected readonly filters = inject(FormBuilder).nonNullable.group({
    campaignId: '',
    q: '',
    city: '',
    status: '',
    category: '',
    minScore: null as number | null,
    hasSignal: false,
    /** '' = any time, 'on' = one exact day, 'range' = between two days (S3-20). */
    dateMode: '' as DateMode,
    seenFrom: '',
    seenTo: '',
  });

  /** The form as a signal, so the template can show one date field or two without a subscription of its own. */
  private readonly typed = toSignal(
    this.filters.valueChanges.pipe(startWith(this.filters.getRawValue())),
    { initialValue: this.filters.getRawValue() },
  );

  protected readonly dateMode = computed<DateMode>(() => this.typed().dateMode ?? '');

  /** A range that ends before it begins finds nothing, and the backend refuses it — so say so before asking. */
  protected readonly dateError = computed(() => {
    const { dateMode, seenFrom, seenTo } = this.typed();
    const wrongWayRound = dateMode === 'range' && !!seenFrom && !!seenTo && seenFrom > seenTo;
    return wrongWayRound ? $localize`The first day is after the last day.` : null;
  });

  protected readonly leadStatuses = LEAD_STATUSES;
  protected readonly statusLabel = statusLabel;

  protected readonly columns = ['name', 'category', 'city', 'score', 'status'] as const;

  /** Table or map, as docs/11 describes it. The table stays the default: it is the one that can be read. */
  protected readonly view = signal<'table' | 'map'>('table');
  protected readonly exporting = signal(false);
  protected readonly exportNotice = signal<string | null>(null);
  protected readonly exportError = signal<string | null>(null);

  async ngOnInit(): Promise<void> {
    await this.store.init();
    this.filters.patchValue({ campaignId: this.store.campaignId() ?? '' }, { emitEvent: false });
  }

  protected async apply(): Promise<void> {
    if (this.dateError() !== null) {
      return;
    }
    const { campaignId, q, city, status, category, minScore, hasSignal } =
      this.filters.getRawValue();
    const filters = {
      q: q.trim(),
      city: city.trim(),
      status,
      category,
      minScore: minScore === null || Number.isNaN(minScore) ? null : minScore,
      hasSignal,
      ...this.range(),
    };
    if (campaignId && campaignId !== this.store.campaignId()) {
      // a category belongs to one campaign, so switching campaigns drops it
      this.filters.patchValue({ category: '' }, { emitEvent: false });
      this.store.filters.update((current) => ({ ...current, ...filters, category: '' }));
      await this.store.selectCampaign(campaignId);
    } else {
      await this.store.search(filters);
    }
    if (this.view() === 'map') {
      await this.store.loadMap();
    }
  }

  /** The CSV of docs/10 with the filters as applied (S3-02); every exported lead notes it in its history. */
  protected async export(): Promise<void> {
    this.exporting.set(true);
    this.exportNotice.set(null);
    this.exportError.set(null);
    try {
      const { rows, suppressed } = await this.store.export();
      const exported =
        rows === 1 ? $localize`1 lead exported.` : $localize`${rows} leads exported.`;
      const left =
        suppressed === 0
          ? ''
          : suppressed === 1
            ? $localize` 1 company was left out because of the suppression list.`
            : $localize` ${suppressed} companies were left out because of the suppression list.`;
      this.exportNotice.set(exported + left);
    } catch {
      this.exportError.set(
        $localize`The export failed. With more than 20,000 leads, narrow the filters first.`,
      );
    } finally {
      this.exporting.set(false);
    }
  }

  protected async showMap(view: 'table' | 'map'): Promise<void> {
    this.view.set(view);
    if (view === 'map') {
      await this.store.loadMap();
    }
  }

  protected async openOrganization(organizationId: string): Promise<void> {
    await this.router.navigate(['/organizations', organizationId]);
  }

  /**
   * The two days the backend is asked for. One exact day is the same day at both ends — that is all "on" means, so
   * there is no second code path for it. In a range either end may stay empty, which asks an open-ended one.
   */
  private range(): { seenFrom: string; seenTo: string } {
    const { dateMode, seenFrom, seenTo } = this.filters.getRawValue();
    if (dateMode === 'on') {
      return { seenFrom, seenTo: seenFrom };
    }
    return dateMode === 'range' ? { seenFrom, seenTo } : { seenFrom: '', seenTo: '' };
  }

  protected async reset(): Promise<void> {
    this.filters.patchValue({
      q: '',
      city: '',
      status: '',
      category: '',
      minScore: null,
      hasSignal: false,
      dateMode: '',
      seenFrom: '',
      seenTo: '',
    });
    await this.store.clearFilters();
    if (this.view() === 'map') {
      await this.store.loadMap();
    }
  }
}
