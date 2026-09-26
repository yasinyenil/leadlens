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
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatSelectModule } from '@angular/material/select';
import { MatTableModule } from '@angular/material/table';
import { RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { CampaignControllerService } from '../../api/api/campaign-controller.service';
import { CsvImportControllerService } from '../../api/api/csv-import-controller.service';
import { CampaignView } from '../../api/model/campaign-view';
import { CsvImport } from '../../api/model/csv-import';
import { CSV_FIELDS, CsvField, CsvPreview, readPreview, suggestMapping } from './csv-preview';

/** docs/08 row 4. */
const MAX_BYTES = 10 * 1024 * 1024;

/**
 * The CSV import of docs/11 (S2-10): a list the operator legitimately has, e.g. a trade fair's exhibitors, with a
 * label saying where it comes from. The first rows are read in the browser, so the columns can be mapped before
 * anything is uploaded; the upload then runs every row through the same pipeline as OpenStreetMap.
 */
@Component({
  selector: 'app-imports',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    DatePipe,
    ReactiveFormsModule,
    RouterLink,
    MatButtonModule,
    MatCardModule,
    MatFormFieldModule,
    MatIconModule,
    MatInputModule,
    MatProgressBarModule,
    MatSelectModule,
    MatTableModule,
  ],
  templateUrl: './imports.html',
  styleUrl: './imports.scss',
})
export class Imports implements OnInit {
  private readonly campaignsApi = inject(CampaignControllerService);
  private readonly importsApi = inject(CsvImportControllerService);
  private readonly fb = inject(FormBuilder).nonNullable;

  protected readonly fields = CSV_FIELDS;
  protected readonly campaigns = signal<CampaignView[]>([]);
  protected readonly file = signal<File | null>(null);
  protected readonly preview = signal<CsvPreview | null>(null);
  protected readonly result = signal<CsvImport | null>(null);
  protected readonly history = signal<CsvImport[]>([]);
  protected readonly uploading = signal(false);
  protected readonly error = signal<string | null>(null);

  protected readonly form = this.fb.group({
    campaignId: ['', Validators.required],
    sourceLabel: ['', [Validators.required, Validators.maxLength(200)]],
  });

  /** One control per LeadLens field; the value is a CSV column, '' for "not in this file". */
  protected readonly mapping = this.fb.group(
    Object.fromEntries(CSV_FIELDS.map((f) => [f.key, this.fb.control('')])) as Record<
      CsvField,
      ReturnType<typeof this.fb.control<string>>
    >,
  );

  private readonly mappingValue = toSignal(this.mapping.valueChanges, {
    initialValue: this.mapping.getRawValue(),
  });
  private readonly formValue = toSignal(this.form.valueChanges, {
    initialValue: this.form.getRawValue(),
  });

  /** The mapped fields, for the preview table. */
  protected readonly mappedFields = computed(() =>
    CSV_FIELDS.filter((f) => (this.mappingValue() as Record<string, string>)[f.key]),
  );
  protected readonly previewColumns = computed(() => this.mappedFields().map((f) => f.key));

  protected readonly canImport = computed(
    () =>
      !this.uploading() &&
      !!this.preview() &&
      !!this.formValue().campaignId &&
      !!this.formValue().sourceLabel?.trim() &&
      !!(this.mappingValue() as Record<string, string>)['name'],
  );

  async ngOnInit(): Promise<void> {
    try {
      const page = await firstValueFrom(this.campaignsApi.list());
      this.campaigns.set(page.items ?? []);
      const first = this.campaigns()[0]?.id;
      if (first) {
        this.form.controls.campaignId.setValue(first);
        await this.loadHistory(first);
      }
    } catch {
      this.error.set($localize`The campaigns could not be loaded.`);
    }
  }

  protected async selectCampaign(campaignId: string): Promise<void> {
    this.form.controls.campaignId.setValue(campaignId);
    await this.loadHistory(campaignId);
  }

  protected async chooseFile(event: Event): Promise<void> {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0] ?? null;
    this.result.set(null);
    this.error.set(null);
    this.preview.set(null);
    this.file.set(null);
    if (!file) {
      return;
    }
    if (file.size > MAX_BYTES) {
      this.error.set($localize`${file.name} is larger than 10 MB. Split it into smaller files.`);
      return;
    }
    const preview = readPreview(await readBytes(file));
    if (preview.columns.length === 0) {
      this.error.set($localize`${file.name} has no header row.`);
      return;
    }
    this.file.set(file);
    this.preview.set(preview);
    const suggested = suggestMapping(preview.columns);
    this.mapping.setValue(
      Object.fromEntries(CSV_FIELDS.map((f) => [f.key, suggested[f.key] ?? ''])) as Record<
        CsvField,
        string
      >,
    );
  }

  /** "tabs", or the separator in quotes. */
  protected separatorLabel(delimiter: string): string {
    return delimiter === '\t' ? $localize`tabs` : `"${delimiter}"`;
  }

  /** A preview cell: the value of the column mapped to this field. */
  protected cell(row: string[], field: CsvField): string {
    const column = (this.mappingValue() as Record<string, string>)[field];
    const index = this.preview()?.columns.indexOf(column) ?? -1;
    return index >= 0 ? (row[index] ?? '') : '';
  }

  protected label(field: string): string {
    return CSV_FIELDS.find((f) => f.key === field)?.label ?? field;
  }

  protected async upload(): Promise<void> {
    const file = this.file();
    const preview = this.preview();
    if (!file || !preview || !this.canImport()) {
      return;
    }
    const { campaignId, sourceLabel } = this.form.getRawValue();
    const mapping = Object.fromEntries(
      Object.entries(this.mapping.getRawValue()).filter(([, column]) => column),
    );
    this.uploading.set(true);
    this.error.set(null);
    try {
      const result = await firstValueFrom(
        this.importsApi.importCsv(
          campaignId,
          sourceLabel.trim(),
          JSON.stringify(mapping),
          file,
          preview.delimiter,
        ),
      );
      this.result.set(result);
      this.history.update((rows) => [result, ...rows]);
    } catch (e) {
      const detail = e instanceof HttpErrorResponse ? e.error?.detail : undefined;
      this.error.set(detail ?? $localize`The file could not be imported.`);
    } finally {
      this.uploading.set(false);
    }
  }

  private async loadHistory(campaignId: string): Promise<void> {
    try {
      this.history.set(await firstValueFrom(this.importsApi.listImports(campaignId)));
    } catch {
      this.history.set([]);
    }
  }
}

/** FileReader rather than Blob.arrayBuffer(): the latter is missing from some test DOMs. */
function readBytes(file: File): Promise<ArrayBuffer> {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => resolve(reader.result as ArrayBuffer);
    reader.onerror = () => reject(reader.error);
    reader.readAsArrayBuffer(file);
  });
}
