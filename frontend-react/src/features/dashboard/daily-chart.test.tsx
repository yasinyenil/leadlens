import { render } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { DailyChart } from './daily-chart';

/** viewBox units: the chart is drawn 640 wide, and one digit takes about 10 at the label size. */
const WIDTH = 640;
const DIGIT = 10;

describe('DailyChart', () => {
  it('keeps four-digit axis labels and the last value inside the drawing', () => {
    const { container } = render(
      <DailyChart
        days={[
          { date: '2026-10-01', count: 0 },
          { date: '2026-10-02', count: 3870 },
          { date: '2026-10-03', count: 2510 },
          { date: '2026-10-04', count: 1893 },
        ]}
      />,
    );
    const texts = [...container.querySelectorAll('svg text')];
    const top = texts.find((text) => text.textContent === '5000')!;
    const last = texts.find((text) => text.textContent === '1893')!;

    // right-aligned at x, so the label begins its own width to the left of it
    expect(top.getAttribute('text-anchor')).toBe('end');
    expect(Number(top.getAttribute('x')) - 4 * DIGIT).toBeGreaterThanOrEqual(0);
    // left-aligned at x, so it ends its own width to the right of it
    expect(Number(last.getAttribute('x')) + 4 * DIGIT).toBeLessThanOrEqual(WIDTH);
  });
});
