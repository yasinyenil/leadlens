import { render, screen } from '@testing-library/angular';
import { describe, expect, it } from 'vitest';
import { StatusChip } from './status-chip';

describe('StatusChip', () => {
  it.each([
    ['NEW', 'New', 'open'],
    ['CONTACTED', 'Contacted', 'progress'],
    ['WON', 'Won', 'won'],
    ['DISQUALIFIED', 'Disqualified', 'closed'],
  ])('shows %s as a word with its group', async (status, label, group) => {
    await render(StatusChip, { inputs: { status } });

    const chip = screen.getByText(label);
    expect(chip.classList).toContain(`status-chip--${group}`);
  });
});
