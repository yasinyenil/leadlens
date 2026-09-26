import { DatePipe } from '@angular/common';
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
import { RouterLink } from '@angular/router';
import { MatCardModule } from '@angular/material/card';
import { MatChipsModule } from '@angular/material/chips';
import { MatDividerModule } from '@angular/material/divider';
import { MatIconModule } from '@angular/material/icon';
import { MatListModule } from '@angular/material/list';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatTooltipModule } from '@angular/material/tooltip';
import { firstValueFrom } from 'rxjs';
import { OrganizationControllerService } from '../../api/api/organization-controller.service';
import { SimilarOrganizationsControllerService } from '../../api/api/similar-organizations-controller.service';
import { FieldProvenance } from '../../api/model/field-provenance';
import { OrganizationProfile } from '../../api/model/organization-profile';
import { SimilarOrganization } from '../../api/model/similar-organization';
import { ProvenanceIcon } from '../../shared/ui/provenance/provenance-icon';
import { LeadPanel } from './lead-panel';

/**
 * The organization profile of docs/11: what we know about a company and, next to every field, where it came from.
 *
 * Everything shown is something a source actually said. The sales side (status, notes) sits on top in its own
 * panel (S3-01), because it belongs to the campaign's lead, not to the company.
 */
@Component({
  selector: 'app-organization',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    DatePipe,
    RouterLink,
    MatCardModule,
    MatListModule,
    MatChipsModule,
    MatIconModule,
    MatDividerModule,
    MatProgressBarModule,
    MatTooltipModule,
    ProvenanceIcon,
    LeadPanel,
  ],
  templateUrl: './organization.html',
  styleUrl: './organization.scss',
})
export class Organization {
  protected readonly notKnown = $localize`not known`;

  private readonly api = inject(OrganizationControllerService);
  private readonly similarApi = inject(SimilarOrganizationsControllerService);

  /** Bound from the route parameter (`withComponentInputBinding`). */
  readonly id = input.required<string>();

  protected readonly profile = signal<OrganizationProfile | null>(null);
  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);
  /** Loaded separately (S2-04): an organization not embedded yet simply has none, and the profile never waits. */
  protected readonly similar = signal<SimilarOrganization[]>([]);

  /** The newest provenance entry per field, which is the one the icons show. */
  private readonly latestByField = computed(() => {
    const byField = new Map<string, FieldProvenance>();
    for (const entry of this.profile()?.provenance ?? []) {
      if (entry.field && !byField.has(entry.field)) {
        byField.set(entry.field, entry);
      }
    }
    return byField;
  });

  protected readonly register = computed(() => {
    const profile = this.profile();
    return profile?.registerCourt && profile?.registerNumber
      ? `${profile.registerCourt} · ${profile.registerNumber}`
      : null;
  });

  /**
   * Loads whenever the id changes. A "similar company" link goes from one profile to another on the same route, and
   * the router reuses this component for it, so a one-off ngOnInit would keep showing the first company.
   */
  constructor() {
    effect(() => {
      const id = this.id();
      untracked(() => void this.load(id));
    });
  }

  protected source(field: string): FieldProvenance | undefined {
    return this.latestByField().get(field);
  }

  /** docs/07 signal types, in the words the operator uses. */
  protected signalLabel(type: string | undefined): string {
    switch (type) {
      case 'JOB_POSTING':
        return $localize`Job posting`;
      case 'NEW_LOCATION':
        return $localize`New location`;
      case 'WEBSITE_CHANGE':
        return $localize`Website change`;
      case 'MANUAL':
        return $localize`Note`;
      default:
        return type ?? '';
    }
  }

  protected personSource(fullName: string): FieldProvenance | undefined {
    return this.latestByField().get(`person:${fullName}`);
  }

  private async load(id: string): Promise<void> {
    this.loading.set(true);
    this.error.set(null);
    this.similar.set([]);
    try {
      this.profile.set(await firstValueFrom(this.api.getOrganization(id)));
    } catch {
      this.profile.set(null);
      this.error.set($localize`This organization could not be loaded.`);
      return;
    } finally {
      this.loading.set(false);
    }
    try {
      this.similar.set(await firstValueFrom(this.similarApi.similarOrganizations(id, 8)));
    } catch {
      // "similar companies" is a hint, not the page: without it the profile is still complete
    }
  }

  protected percent(similarity: number | undefined): string {
    return `${Math.round((similarity ?? 0) * 100)} %`;
  }
}
