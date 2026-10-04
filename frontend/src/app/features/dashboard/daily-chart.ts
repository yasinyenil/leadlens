import { ChangeDetectionStrategy, Component, computed, input, signal } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { DayCount } from '../../api/model/day-count';

const WIDTH = 640;
const HEIGHT = 240;
/** viewBox units one digit takes at the label size of 17. */
const DIGIT = 10;
const TOP = 12;
const BOTTOM = 30;

/**
 * New leads per day (docs/11): one series, so no legend; the heading names it. A 2px line over a 10 % wash,
 * hairline grid, the last value labelled at the end, and the rest on hover or in the table view.
 *
 * Plain SVG instead of a chart library: two charts do not justify a dependency, and CLAUDE.md allows no UI kit
 * beside Angular Material.
 */
@Component({
  selector: 'app-daily-chart',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [MatButtonModule],
  templateUrl: './daily-chart.html',
  styleUrl: './daily-chart.scss',
})
export class DailyChart {
  readonly days = input.required<DayCount[]>();

  protected readonly width = WIDTH;
  protected readonly height = HEIGHT;
  protected readonly baseline = HEIGHT - BOTTOM;
  protected readonly showTable = signal(false);
  protected readonly hovered = signal<number | null>(null);

  /** A clean top of the axis: 1, 2, 5, 10, 20, 50 … at or above the highest day. */
  protected readonly yMax = computed(() =>
    niceMax(Math.max(0, ...this.days().map((d) => d.count ?? 0))),
  );

  private readonly margins = computed(() =>
    margins(this.yMax(), this.days().at(-1)?.count ?? 0),
  );
  protected readonly left = computed(() => this.margins().left);
  protected readonly plotRight = computed(() => WIDTH - this.margins().right);

  protected readonly points = computed(() => {
    const days = this.days();
    const step = days.length > 1 ? (this.plotRight() - this.left()) / (days.length - 1) : 0;
    return days.map((day, i) => ({
      x: this.left() + i * step,
      y: this.baseline - ((day.count ?? 0) / this.yMax()) * (this.baseline - TOP),
      day,
    }));
  });

  protected readonly line = computed(() =>
    this.points()
      .map((p, i) => `${i === 0 ? 'M' : 'L'}${p.x.toFixed(1)},${p.y.toFixed(1)}`)
      .join(' '),
  );

  protected readonly area = computed(() => {
    const points = this.points();
    if (points.length === 0) {
      return '';
    }
    return `${this.line()} L${points.at(-1)!.x.toFixed(1)},${this.baseline} L${points[0].x.toFixed(1)},${this.baseline} Z`;
  });

  protected readonly ticks = computed(() =>
    [0, this.yMax() / 2, this.yMax()].map((value) => ({
      value,
      y: this.baseline - (value / this.yMax()) * (this.baseline - TOP),
    })),
  );

  /** First, middle and last day on the x axis; the rest is in the tooltip and the table. */
  protected readonly xLabels = computed(() => {
    const points = this.points();
    if (points.length === 0) {
      return [];
    }
    const picks = [0, Math.floor((points.length - 1) / 2), points.length - 1];
    return [...new Set(picks)].map((i) => ({
      x: points[i].x,
      text: shortDate(points[i].day.date!),
      anchor: i === 0 ? 'start' : i === points.length - 1 ? 'end' : 'middle',
    }));
  });

  protected readonly last = computed(() => this.points().at(-1));
  protected readonly total = computed(() =>
    this.days().reduce((sum, d) => sum + (d.count ?? 0), 0),
  );
  protected readonly summary = computed(
    () =>
      $localize`New leads per day over the last ${this.days().length} days: ${this.total()} in total, ${
        this.days().at(-1)?.count ?? 0
      } today.`,
  );

  protected readonly hover = computed(() => {
    const index = this.hovered();
    return index === null ? null : this.points()[index];
  });

  protected onPointerMove(event: PointerEvent): void {
    const svg = event.currentTarget as SVGElement;
    const box = svg.getBoundingClientRect();
    if (box.width === 0 || this.points().length === 0) {
      return;
    }
    const x = ((event.clientX - box.left) / box.width) * WIDTH;
    const points = this.points();
    const step = points.length > 1 ? points[1].x - points[0].x : 1;
    const index = Math.round((x - this.left()) / step);
    this.hovered.set(Math.min(points.length - 1, Math.max(0, index)));
  }

  /** Kept away from the edges so the tooltip, centred on the day, never spills out of the card. */
  protected tooltipLeft(x: number): string {
    return `${Math.min(88, Math.max(12, (x / WIDTH) * 100))}%`;
  }

  protected shortDate(date: string): string {
    return shortDate(date);
  }
}

/**
 * Room for the numbers beside the plot: the axis labels on the left and the last value on the right. Both grow
 * with the number of digits, because a campaign that finds thousands of leads in a day needs "5000" and "1893" to
 * fit, and a fixed margin sized for two digits cut them off.
 */
export function margins(yMax: number, lastValue: number): { left: number; right: number } {
  const widest = Math.max(String(yMax).length, String(yMax / 2).length);
  return {
    left: Math.max(44, widest * DIGIT + 16),
    right: Math.max(40, String(lastValue).length * DIGIT + 20),
  };
}

export function niceMax(value: number): number {
  if (value <= 1) {
    return 1;
  }
  const magnitude = 10 ** Math.floor(Math.log10(value));
  for (const factor of [1, 2, 5, 10]) {
    if (factor * magnitude >= value) {
      return factor * magnitude;
    }
  }
  return 10 * magnitude;
}

/** "26.09." - the German short date the users read. */
function shortDate(iso: string): string {
  const [, month, day] = iso.split('-');
  return `${day}.${month}.`;
}
