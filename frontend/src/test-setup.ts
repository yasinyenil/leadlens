import { configure } from '@testing-library/dom';

/**
 * The default one second for `findBy*` is not enough for the heaviest components (the campaign wizard) while the
 * suite runs its files in parallel: the test that timed out passed on its own every time. Five seconds still fails
 * fast when something is really broken.
 */
configure({ asyncUtilTimeout: 5000 });
