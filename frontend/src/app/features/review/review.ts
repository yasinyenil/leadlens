import { ChangeDetectionStrategy, Component } from '@angular/core';

/** Placeholder page. The real feature arrives with its own story (docs/13). */
@Component({
  selector: 'app-review',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h1>Review</h1>
    <p>Coming with a later story.</p>
  `,
})
export class Review {}
