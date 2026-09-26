import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import {
  AbstractControl,
  FormBuilder,
  ReactiveFormsModule,
  ValidationErrors,
  ValidatorFn,
  Validators,
} from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatButtonToggleModule } from '@angular/material/button-toggle';
import { MatCheckboxModule } from '@angular/material/checkbox';
import { MatChipInputEvent, MatChipsModule } from '@angular/material/chips';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatSelectModule } from '@angular/material/select';
import { MatSliderModule } from '@angular/material/slider';
import { MatStepperModule } from '@angular/material/stepper';
import { Router, RouterLink } from '@angular/router';
import { HttpErrorResponse } from '@angular/common/http';
import { firstValueFrom } from 'rxjs';
import { CampaignControllerService } from '../../api/api/campaign-controller.service';
import { CampaignRunControllerService } from '../../api/api/campaign-run-controller.service';
import { CampaignKeyword } from '../../api/model/campaign-keyword';
import { CreateCampaign } from '../../api/model/create-campaign';
import { RegionView } from '../../api/model/region-view';

type Source = CreateCampaign.SourcesEnum;

interface SourceOption {
  readonly value: Source;
  readonly label: string;
  /** Why it cannot be picked yet, or null when a connector exists. */
  readonly later: string | null;
}

/** Same rule as the backend (CampaignKeywordService): an OSM tag is key=value. */
const OSM_TAG = /^[a-z_:]+=[A-Za-z0-9_:*|-]+$/;

const atLeastOne: ValidatorFn = (control: AbstractControl): ValidationErrors | null =>
  (control.value as unknown[]).length > 0 ? null : { required: true };

/**
 * The campaign wizard of docs/11, basic version (S1-02): keywords, region, sources, review.
 *
 * The LLM suggestions of step 2 arrive with S1-11, taxonomy and schedule with S2-03 and S2-08; the stepper gains
 * those steps then. Everything the user types here is saved as approved, because they typed it themselves
 * (docs/09 §3: nothing reaches a source without a human having ticked it).
 */
@Component({
  selector: 'app-campaign-wizard',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    ReactiveFormsModule,
    RouterLink,
    MatStepperModule,
    MatFormFieldModule,
    MatInputModule,
    MatChipsModule,
    MatIconModule,
    MatButtonModule,
    MatButtonToggleModule,
    MatSelectModule,
    MatSliderModule,
    MatCheckboxModule,
    MatProgressBarModule,
  ],
  templateUrl: './campaign-wizard.html',
  styleUrl: './campaign-wizard.scss',
})
export class CampaignWizard implements OnInit {
  private readonly campaignsApi = inject(CampaignControllerService);
  private readonly runsApi = inject(CampaignRunControllerService);
  private readonly router = inject(Router);
  private readonly fb = inject(FormBuilder).nonNullable;

  protected readonly sourceOptions: readonly SourceOption[] = [
    { value: 'OSM', label: 'OpenStreetMap', later: null },
    {
      value: 'WEBSITE',
      label: 'Company websites',
      later: 'Followed automatically from the websites OSM lists',
    },
    { value: 'JOBSUCHE', label: 'Bundesagentur Jobsuche', later: 'Coming in Phase 2' },
    { value: 'PLACES', label: 'Google Places', later: 'Coming in Phase 3' },
  ];

  protected readonly keywords = this.fb.group({
    name: ['', [Validators.required, Validators.maxLength(200)]],
    description: ['', Validators.maxLength(2000)],
    seeds: this.fb.control<string[]>([], atLeastOne),
    osmTags: this.fb.control<string[]>([], atLeastOne),
  });

  protected readonly region = this.fb.group({
    type: this.fb.control<'ADMIN_AREA' | 'RADIUS'>('ADMIN_AREA'),
    regionCode: ['', Validators.required],
    latitude: this.fb.control<number | null>(null),
    longitude: this.fb.control<number | null>(null),
    radiusKm: [25],
  });

  protected readonly sources = this.fb.group(
    { OSM: [true] },
    { validators: (group) => (group.value.OSM ? null : { required: true }) },
  );

  protected readonly regions = signal<RegionView[]>([]);
  protected readonly regionType = toSignal(this.region.controls.type.valueChanges, {
    initialValue: this.region.controls.type.value,
  });
  protected readonly osmTagError = signal<string | null>(null);
  protected readonly saving = signal(false);
  protected readonly error = signal<string | null>(null);

  async ngOnInit(): Promise<void> {
    this.region.controls.type.valueChanges.subscribe((type) => this.applyRegionType(type));
    try {
      this.regions.set(await firstValueFrom(this.campaignsApi.regions()));
    } catch {
      this.error.set('The regions could not be loaded.');
    }
  }

  protected addSeed(event: MatChipInputEvent): void {
    const term = event.value.trim();
    if (term) {
      this.addTo(this.keywords.controls.seeds, term);
    }
    event.chipInput.clear();
  }

  protected addOsmTag(event: MatChipInputEvent): void {
    const tag = event.value.trim();
    if (!tag) {
      return;
    }
    if (!OSM_TAG.test(tag)) {
      this.osmTagError.set(`"${tag}" is not an OSM tag. Use key=value, e.g. building=warehouse.`);
      return; // keep the text so it can be corrected
    }
    this.osmTagError.set(null);
    this.addTo(this.keywords.controls.osmTags, tag);
    event.chipInput.clear();
  }

  protected remove(control: 'seeds' | 'osmTags', term: string): void {
    const list = this.keywords.controls[control];
    list.setValue(list.value.filter((t) => t !== term));
    list.markAsTouched();
  }

  protected regionLabel(): string {
    const { type, regionCode, latitude, longitude, radiusKm } = this.region.getRawValue();
    if (type === 'RADIUS') {
      return `${radiusKm} km around ${latitude}, ${longitude}`;
    }
    return this.regions().find((r) => r.code === regionCode)?.name ?? regionCode;
  }

  protected selectedSources(): Source[] {
    return this.sources.getRawValue().OSM ? ['OSM'] : [];
  }

  /**
   * Creates the campaign, then saves its keywords. Two calls because the API keeps them apart (docs/10); if the
   * second fails the campaign exists without keywords, and the message says so rather than pretending nothing
   * happened.
   */
  protected async save(startRun: boolean): Promise<void> {
    if (this.keywords.invalid || this.region.invalid || this.selectedSources().length === 0) {
      return;
    }
    this.saving.set(true);
    this.error.set(null);
    let campaignId: string | undefined;
    try {
      const campaign = await firstValueFrom(this.campaignsApi.create(this.toCreateCampaign()));
      campaignId = campaign.id!;
      await firstValueFrom(
        this.runsApi.saveCampaignKeywords(campaignId, { keywords: this.toKeywords() }),
      );
      if (startRun) {
        await firstValueFrom(this.runsApi.startCampaignRun(campaignId));
      }
      await this.router.navigate(['/campaigns']);
    } catch (e) {
      const detail = e instanceof HttpErrorResponse ? e.error?.detail : undefined;
      this.error.set(
        campaignId
          ? `The campaign was created, but ${startRun ? 'its keywords or the run' : 'its keywords'} failed: ${detail ?? 'unknown error'}.`
          : `The campaign could not be created: ${detail ?? 'unknown error'}.`,
      );
    } finally {
      this.saving.set(false);
    }
  }

  private toCreateCampaign(): CreateCampaign {
    const { name, description } = this.keywords.getRawValue();
    const { type, regionCode, latitude, longitude, radiusKm } = this.region.getRawValue();
    const base = {
      name: name.trim(),
      description: description.trim() || undefined,
      sources: this.selectedSources(),
    };
    return type === 'RADIUS'
      ? {
          ...base,
          regionType: 'RADIUS',
          centerLatitude: latitude ?? undefined,
          centerLongitude: longitude ?? undefined,
          radiusKm,
        }
      : { ...base, regionType: 'ADMIN_AREA', regionCode };
  }

  private toKeywords(): CampaignKeyword[] {
    const { seeds, osmTags } = this.keywords.getRawValue();
    return [
      ...seeds.map((term) => ({ term, kind: 'SEED', language: 'de', approved: true })),
      ...osmTags.map((term) => ({ term, kind: 'OSM_TAG', approved: true })),
    ];
  }

  private addTo(control: AbstractControl<string[]>, term: string): void {
    if (!control.value.includes(term)) {
      control.setValue([...control.value, term]);
    }
    control.markAsTouched();
  }

  /** Only the fields of the chosen region type are required, as the backend checks (CampaignService). */
  private applyRegionType(type: 'ADMIN_AREA' | 'RADIUS'): void {
    const { regionCode, latitude, longitude } = this.region.controls;
    if (type === 'RADIUS') {
      regionCode.clearValidators();
      latitude.setValidators([Validators.required, Validators.min(-90), Validators.max(90)]);
      longitude.setValidators([Validators.required, Validators.min(-180), Validators.max(180)]);
    } else {
      regionCode.setValidators(Validators.required);
      latitude.clearValidators();
      longitude.clearValidators();
    }
    for (const control of [regionCode, latitude, longitude]) {
      control.updateValueAndValidity();
    }
  }
}
