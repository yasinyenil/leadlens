import { screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { useState } from 'react';
import { describe, expect, it } from 'vitest';
import { renderApp, stubApi } from '@/test-support';
import { TypePicker } from './type-picker';

function Harness({ initial = [] }: { initial?: string[] }) {
  const [values, setValues] = useState(initial);
  return (
    <>
      <TypePicker values={values} onChange={setValues} />
      <output aria-label="chosen">{values.join('|')}</output>
    </>
  );
}

const chosen = () => screen.getByLabelText('chosen').textContent;

describe('TypePicker (S3-24)', () => {
  it('ticks an existing type from the menu', async () => {
    stubApi({ 'GET /api/v1/campaigns/types': { body: ['Bayern', 'Windenergie'] } });
    renderApp(<Harness />);

    // the first render of the file also loads the menu's code, which takes longer than the default second
    const menu = await screen.findByRole('button', { name: 'Existing types' }, { timeout: 5000 });
    await userEvent.click(menu);
    await userEvent.click(await screen.findByRole('menuitemcheckbox', { name: 'Windenergie' }));

    expect(chosen()).toBe('Windenergie');
  });

  it('adds a type that does not exist yet', async () => {
    stubApi({ 'GET /api/v1/campaigns/types': { body: ['Bayern'] } });
    renderApp(<Harness initial={['Bayern']} />);

    await userEvent.type(screen.getByLabelText('New type'), 'Wasserstoff{Enter}');

    expect(chosen()).toBe('Bayern|Wasserstoff');
    expect(screen.getByLabelText('New type')).toHaveValue('');
    expect(screen.getByRole('button', { name: 'Remove Wasserstoff' })).toBeInTheDocument();
  });

  it('picks the existing type when its name is typed in another spelling', async () => {
    stubApi({ 'GET /api/v1/campaigns/types': { body: ['Windenergie'] } });
    renderApp(<Harness />);
    await screen.findByRole('button', { name: 'Existing types' });

    await userEvent.type(screen.getByLabelText('New type'), 'windenergie');
    await userEvent.click(screen.getByRole('button', { name: 'Add the type' }));

    expect(chosen()).toBe('Windenergie');
  });

  it('offers only the box for a new type while there are no types at all', async () => {
    stubApi({ 'GET /api/v1/campaigns/types': { body: [] } });
    renderApp(<Harness />);

    expect(await screen.findByLabelText('New type')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Existing types' })).not.toBeInTheDocument();
  });
});
