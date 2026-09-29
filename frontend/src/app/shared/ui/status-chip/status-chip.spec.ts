import { render, screen } from '@testing-library/angular';
import { describe, expect, it } from 'vitest';
import { StatusChip } from './status-chip';

describe('StatusChip', () => {
  it.each([
    ['NEW', 'New', 'open'],
    ['CONTACTED', 'Contacted', 'progress'],
    ['WON', 'Won', 'good'],
    ['DISQUALIFIED', 'Disqualified', 'closed'],
    // every status of the product wears the same chip now (S3-17)
    ['ACTIVE', 'Active', 'good'],
    ['PAUSED', 'Paused', 'attention'],
    ['ARCHIVED', 'Archived', 'closed'],
    ['RUNNING', 'Running', 'progress'],
    ['SUCCEEDED', 'Succeeded', 'good'],
    ['PARTIAL', 'Partial', 'attention'],
    ['FAILED', 'Failed', 'failed'],
  ])('shows %s as a word with its group', async (status, label, group) => {
    await render(StatusChip, { inputs: { status } });

    const chip = screen.getByText(label);
    expect(chip.classList).toContain(`status-chip--${group}`);
  });
});
