import { type PointerEvent, useState } from 'react';
import type { Schemas } from '@/api/client';
import { Button } from '@/components/ui/button';
import { plural, t } from '@/i18n';

type DayCount = Schemas['DayCount'];

const WIDTH = 640;
const HEIGHT = 240;
const TOP = 12;
const BOTTOM = 30;
/** viewBox units one digit takes at the label size of 17. */
const DIGIT = 10;
const BASELINE = HEIGHT - BOTTOM;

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

/** A clean top of the axis: 1, 2, 5, 10, 20, 50 … at or above the highest day. */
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

/**
 * New leads per day (docs/11): one series, so no legend; the heading names it. A 2px line over a 10 % wash,
 * hairline grid, the last value labelled at the end, and the rest on hover or in the table view.
 *
 * Plain SVG instead of a chart library, like the Angular app: one chart does not justify a dependency.
 */
export function DailyChart({ days }: { days: DayCount[] }) {
  const [showTable, setShowTable] = useState(false);
  const [hovered, setHovered] = useState<number | null>(null);

  const yMax = niceMax(Math.max(0, ...days.map((d) => d.count ?? 0)));
  const { left: LEFT, right: RIGHT } = margins(yMax, days.at(-1)?.count ?? 0);
  const PLOT_RIGHT = WIDTH - RIGHT;
  const step = days.length > 1 ? (PLOT_RIGHT - LEFT) / (days.length - 1) : 0;
  const points = days.map((day, i) => ({
    x: LEFT + i * step,
    y: BASELINE - ((day.count ?? 0) / yMax) * (BASELINE - TOP),
    day,
  }));
  const line = points
    .map((p, i) => `${i === 0 ? 'M' : 'L'}${p.x.toFixed(1)},${p.y.toFixed(1)}`)
    .join(' ');
  const area =
    points.length === 0
      ? ''
      : `${line} L${points.at(-1)!.x.toFixed(1)},${BASELINE} L${points[0].x.toFixed(1)},${BASELINE} Z`;
  const ticks = [0, yMax / 2, yMax].map((value) => ({
    value,
    y: BASELINE - (value / yMax) * (BASELINE - TOP),
  }));
  // First, middle and last day on the x axis; the rest is in the tooltip and the table.
  const xLabels =
    points.length === 0
      ? []
      : [...new Set([0, Math.floor((points.length - 1) / 2), points.length - 1])].map((i) => ({
          x: points[i].x,
          text: shortDate(points[i].day.date!),
          anchor:
            i === 0
              ? ('start' as const)
              : i === points.length - 1
                ? ('end' as const)
                : ('middle' as const),
        }));
  const last = points.at(-1);
  const hover = hovered === null ? undefined : points[hovered];
  const total = days.reduce((sum, d) => sum + (d.count ?? 0), 0);

  const onPointerMove = (event: PointerEvent<SVGSVGElement>) => {
    const box = event.currentTarget.getBoundingClientRect();
    if (box.width === 0 || points.length === 0) {
      return;
    }
    const x = ((event.clientX - box.left) / box.width) * WIDTH;
    const index = Math.round((x - LEFT) / (step || 1));
    setHovered(Math.min(points.length - 1, Math.max(0, index)));
  };

  return (
    <div>
      <div className="relative">
        <svg
          viewBox={`0 0 ${WIDTH} ${HEIGHT}`}
          role="img"
          aria-label={t(
            'New leads per day over the last {days} days: {total} in total, {today} today.',
            { days: days.length, total, today: days.at(-1)?.count ?? 0 },
          )}
          className="block h-auto w-full touch-pan-y"
          onPointerMove={onPointerMove}
          onPointerLeave={() => setHovered(null)}
        >
          {ticks.map((tick) => (
            <g key={tick.value}>
              <line x1={LEFT} x2={PLOT_RIGHT} y1={tick.y} y2={tick.y} className="stroke-border" />
              {/* viewBox units: drawn 640 wide and scaled to its card, so 17 lands near 11-12px on screen */}
              <text
                x={LEFT - 8}
                y={tick.y + 6}
                textAnchor="end"
                fontSize={17}
                className="fill-muted-foreground tabular-nums"
              >
                {tick.value}
              </text>
            </g>
          ))}
          {xLabels.map((label) => (
            <text
              key={label.x}
              x={label.x}
              y={HEIGHT - 6}
              textAnchor={label.anchor}
              fontSize={17}
              className="fill-muted-foreground tabular-nums"
            >
              {label.text}
            </text>
          ))}
          <path d={area} className="fill-primary opacity-10" />
          <path
            d={line}
            fill="none"
            strokeWidth={2}
            strokeLinejoin="round"
            strokeLinecap="round"
            className="stroke-primary"
          />
          {hover ? (
            <>
              <line
                x1={hover.x}
                x2={hover.x}
                y1={TOP}
                y2={BASELINE}
                className="stroke-muted-foreground"
              />
              <circle
                cx={hover.x}
                cy={hover.y}
                r={4}
                strokeWidth={2}
                className="fill-primary stroke-background"
              />
            </>
          ) : (
            last && (
              <>
                <circle
                  cx={last.x}
                  cy={last.y}
                  r={4}
                  strokeWidth={2}
                  className="fill-primary stroke-background"
                />
                <text
                  x={last.x + 8}
                  y={last.y + 6}
                  fontSize={17}
                  className="fill-foreground font-semibold tabular-nums"
                >
                  {last.day.count}
                </text>
              </>
            )
          )}
        </svg>
        {hover && (
          <div
            role="status"
            className="pointer-events-none absolute top-0 -translate-x-1/2 rounded bg-foreground px-2 py-1 text-xs whitespace-nowrap text-background"
            // kept away from the edges so the tooltip, centred on the day, never spills out of the card
            style={{ left: `${Math.min(88, Math.max(12, (hover.x / WIDTH) * 100))}%` }}
          >
            <span className="mr-2 opacity-80">{shortDate(hover.day.date!)}</span>
            {plural(hover.day.count ?? 0, '{count} new lead', '{count} new leads')}
          </div>
        )}
      </div>

      <Button variant="ghost" className="mt-2" onClick={() => setShowTable((shown) => !shown)}>
        {showTable ? t('Hide table') : t('Show as table')}
      </Button>
      {showTable && (
        <table className="mt-2 border-collapse text-sm tabular-nums">
          <caption className="sr-only">{t('New leads per day')}</caption>
          <thead>
            <tr>
              <th scope="col" className="py-0.5 pr-4 text-left font-medium">
                {t('Day')}
              </th>
              <th scope="col" className="py-0.5 pr-4 text-left font-medium">
                {t('New leads')}
              </th>
            </tr>
          </thead>
          <tbody>
            {days.map((day) => (
              <tr key={day.date}>
                <td className="py-0.5 pr-4">{shortDate(day.date!)}</td>
                <td className="py-0.5 pr-4">{day.count}</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </div>
  );
}
