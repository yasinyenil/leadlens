import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { MatIconModule } from '@angular/material/icon';
import { MatTooltipModule } from '@angular/material/tooltip';
import { FieldProvenance } from '../../../api/model/field-provenance';

/**
 * The little source marker of docs/11: hover it and you learn where a field came from, when, and the line of the
 * page it was read from.
 *
 * It exists because this product asserts things about companies. "Where did you get my data?" is a question
 * docs/12 requires an answer to, and the answer belongs next to the value, not in a log file.
 */
@Component({
  selector: 'app-provenance-icon',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [MatIconModule, MatTooltipModule],
  template: `
    @if (entry(); as source) {
      <mat-icon
        class="provenance-icon"
        [attr.aria-label]="tooltip()"
        [matTooltip]="tooltip()"
        matTooltipClass="provenance-tooltip"
        >{{ icon() }}</mat-icon
      >
    }
  `,
  styles: `
    .provenance-icon {
      font-size: 1rem;
      height: 1rem;
      width: 1rem;
      vertical-align: middle;
      margin-left: 0.35rem;
      opacity: 0.55;
      cursor: help;
    }
  `,
})
export class ProvenanceIcon {
  readonly entry = input<FieldProvenance | undefined>();

  protected readonly icon = computed(() => {
    switch (this.entry()?.source) {
      case 'WEBSITE':
        return 'language';
      case 'OSM':
        return 'map';
      case 'JOBSUCHE':
        return 'work';
      case 'CSV':
        return 'upload_file';
      case 'WIKIDATA':
        return 'public';
      default:
        return 'help_outline';
    }
  });

  protected readonly tooltip = computed(() => {
    const source = this.entry();
    if (!source) {
      return '';
    }
    const when = source.observedAt
      ? new Date(source.observedAt).toLocaleDateString()
      : $localize`unknown date`;
    const how =
      source.method === 'SOURCE_FIELD'
        ? $localize`source field`
        : (source.method?.toLowerCase() ?? 'unknown');
    const quote = source.evidence ? `\n"${source.evidence}"` : '';
    return `${source.source ?? 'unknown'} · ${how} · ${when}${quote}`;
  });
}
