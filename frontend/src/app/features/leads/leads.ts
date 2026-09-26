import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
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
import { LeadMap } from '../../shared/ui/map/lead-map';
import { ScoreBadge } from '../../shared/ui/score-badge/score-badge';
import { StatusChip } from '../../shared/ui/status-chip/status-chip';
import { LeadsStore } from './leads-store';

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
  });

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
    const { campaignId, q, city } = this.filters.getRawValue();
    this.store.text.set(q.trim());
    this.store.city.set(city.trim());
    if (campaignId && campaignId !== this.store.campaignId()) {
      await this.store.selectCampaign(campaignId);
    } else {
      await this.store.search();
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

  protected async reset(): Promise<void> {
    this.filters.patchValue({ q: '', city: '' });
    await this.apply();
  }
}
