import { render, screen } from '@testing-library/angular';
import { describe, expect, it } from 'vitest';
import { ScoreBadge, scoreExplanation } from './score-badge';

const breakdown = [
  {
    code: 'categoryFit',
    label: 'Category fit',
    points: 24,
    max: 30,
    reason: 'Kontraktlogistik (80 %)',
  },
  { code: 'region', label: 'Region', points: 15, max: 15, reason: 'Inside the campaign region' },
  {
    code: 'jobPostings',
    label: 'Job postings',
    points: 0,
    max: 25,
    reason: 'No job posting in the last 30 days',
  },
];

describe('ScoreBadge', () => {
  it('shows the score coloured by its band', async () => {
    await render(ScoreBadge, { inputs: { score: 74, breakdown } });

    const badge = screen.getByRole('img', { name: 'Score 74 of 100' });
    expect(badge.textContent?.trim()).toBe('74');
    expect(badge.classList).toContain('lead-marker--high');
  });

  it('shows a dash for a lead that was never scored', async () => {
    await render(ScoreBadge, { inputs: { score: 0, breakdown: [] } });

    expect(screen.getByRole('img', { name: 'Not scored yet' }).textContent?.trim()).toBe('–');
  });

  it('explains every component in the tooltip', () => {
    expect(scoreExplanation(breakdown)).toBe(
      'Category fit 24/30: Kontraktlogistik (80 %)\n' +
        'Region 15/15: Inside the campaign region\n' +
        'Job postings 0/25: No job posting in the last 30 days',
    );
  });
});
