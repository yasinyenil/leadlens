import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { TooltipProvider } from '@/components/ui/tooltip';
import { ProvenanceIcon, provenanceText } from './provenance-icon';
import { ScoreBadge, scoreExplanation } from './score-badge';
import { StatusChip, statusGroup, statusLabel } from './status-chip';

describe('ScoreBadge', () => {
  const breakdown = [
    { label: 'Job postings', points: 15, max: 25, reason: '2 job postings in the last 30 days' },
    { label: 'Register', points: 10, max: 10, reason: 'register entry known' },
  ];

  it('shows the score of a scored lead', () => {
    render(
      <TooltipProvider>
        <ScoreBadge score={72} breakdown={breakdown} />
      </TooltipProvider>,
    );

    expect(screen.getByRole('img', { name: 'Score 72 of 100' })).toHaveTextContent('72');
  });

  it('shows a dash for a lead that was never scored, which is not the same as scoring 0', () => {
    render(
      <TooltipProvider>
        <ScoreBadge score={0} breakdown={[]} />
      </TooltipProvider>,
    );

    expect(screen.getByRole('img', { name: 'Not scored yet' })).toHaveTextContent('–');
  });

  it('explains every component of the score on its own line', () => {
    expect(scoreExplanation(breakdown)).toBe(
      'Job postings 15/25: 2 job postings in the last 30 days\nRegister 10/10: register entry known',
    );
    expect(scoreExplanation([])).toBe('Not scored yet');
  });
});

describe('StatusChip', () => {
  it('says the status in words, so the colour is never the only signal', () => {
    render(<StatusChip status="QUALIFIED" />);

    expect(screen.getByText('Qualified')).toHaveAttribute('data-group', 'progress');
  });

  it('groups the statuses of leads, runs and campaigns by what they mean', () => {
    expect(statusGroup('NEW')).toBe('open');
    expect(statusGroup('WON')).toBe('good');
    expect(statusGroup('PARTIAL')).toBe('attention');
    expect(statusGroup('FAILED')).toBe('failed');
    expect(statusGroup('ARCHIVED')).toBe('closed');
  });

  it('shows an unknown status readably and a missing one as a dash', () => {
    expect(statusLabel('SOMETHING_ELSE')).toBe('Something_else');
    expect(statusLabel(undefined)).toBe('—');
  });
});

describe('ProvenanceIcon', () => {
  it('says where a field came from, how, when and what was read', () => {
    const text = provenanceText({
      source: 'WEBSITE',
      method: 'RULE',
      observedAt: '2026-09-26T10:00:00Z',
      evidence: 'Geschäftsführer: Max Muster',
    });

    expect(text).toContain('WEBSITE · rule · ');
    expect(text).toContain('\n"Geschäftsführer: Max Muster"');
  });

  it('renders nothing for a field without provenance', () => {
    const { container } = render(
      <TooltipProvider>
        <ProvenanceIcon entry={undefined} />
      </TooltipProvider>,
    );

    expect(container).toBeEmptyDOMElement();
  });
});
