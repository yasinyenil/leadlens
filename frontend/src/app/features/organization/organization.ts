import { DatePipe } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  input,
  signal,
} from '@angular/core';
import { MatCardModule } from '@angular/material/card';
import { MatChipsModule } from '@angular/material/chips';
import { MatDividerModule } from '@angular/material/divider';
import { MatIconModule } from '@angular/material/icon';
import { MatListModule } from '@angular/material/list';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatTooltipModule } from '@angular/material/tooltip';
import { firstValueFrom } from 'rxjs';
import { OrganizationControllerService } from '../../api/api/organization-controller.service';
import { FieldProvenance } from '../../api/model/field-provenance';
import { OrganizationProfile } from '../../api/model/organization-profile';
import { ProvenanceIcon } from '../../shared/ui/provenance/provenance-icon';

/**
 * The organization profile of docs/11: what we know about a company and, next to every field, where it came from.
 *
 * The score header is not here yet; it arrives with the scoring of S2-06. Everything shown is something a source
 * actually said.
 */
@Component({
  selector: 'app-organization',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    DatePipe,
    MatCardModule,
    MatListModule,
    MatChipsModule,
    MatIconModule,
    MatDividerModule,
    MatProgressBarModule,
    MatTooltipModule,
    ProvenanceIcon,
  ],
  templateUrl: './organization.html',
  styleUrl: './organization.scss',
})
export class Organization implements OnInit {
  private readonly api = inject(OrganizationControllerService);

  /** Bound from the route parameter (`withComponentInputBinding`). */
  readonly id = input.required<string>();

  protected readonly profile = signal<OrganizationProfile | null>(null);
  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);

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

  /** Not the constructor: a required input is only bound afterwards, so reading the id there would throw. */
  async ngOnInit(): Promise<void> {
    await this.load();
  }

  protected source(field: string): FieldProvenance | undefined {
    return this.latestByField().get(field);
  }

  /** docs/07 signal types, in the words the operator uses. */
  protected signalLabel(type: string | undefined): string {
    switch (type) {
      case 'JOB_POSTING':
        return 'Job posting';
      case 'NEW_LOCATION':
        return 'New location';
      case 'WEBSITE_CHANGE':
        return 'Website change';
      case 'MANUAL':
        return 'Note';
      default:
        return type ?? '';
    }
  }

  protected personSource(fullName: string): FieldProvenance | undefined {
    return this.latestByField().get(`person:${fullName}`);
  }

  private async load(): Promise<void> {
    try {
      this.profile.set(await firstValueFrom(this.api.getOrganization(this.id())));
    } catch {
      this.error.set('This organization could not be loaded.');
    } finally {
      this.loading.set(false);
    }
  }
}
