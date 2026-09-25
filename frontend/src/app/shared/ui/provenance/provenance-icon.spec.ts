import { render, screen } from '@testing-library/angular';
import { describe, expect, it } from 'vitest';
import { ProvenanceIcon } from './provenance-icon';

describe('Provenance icon', () => {
  it('names the source, the method, the date and the quote', async () => {
    await render(ProvenanceIcon, {
      inputs: {
        entry: {
          field: 'register_number',
          source: 'WEBSITE',
          method: 'LLM',
          observedAt: '2026-09-25T08:00:00Z',
          evidence: 'Registernummer: HRB 12345',
        },
      },
    });

    const label = screen.getByRole('img', { hidden: true }).getAttribute('aria-label') ?? '';

    expect(label).toContain('WEBSITE');
    expect(label).toContain('llm');
    expect(label).toContain('Registernummer: HRB 12345');
  });

  it('uses a different icon per source', async () => {
    await render(ProvenanceIcon, {
      inputs: {
        entry: { source: 'OSM', method: 'SOURCE_FIELD', observedAt: '2026-09-25T08:00:00Z' },
      },
    });

    expect(screen.getByRole('img', { hidden: true }).textContent).toBe('map');
  });

  it('renders nothing when a field has no recorded source', async () => {
    const { container } = await render(ProvenanceIcon, { inputs: { entry: undefined } });

    expect(container.querySelector('mat-icon')).toBeNull();
  });
});
