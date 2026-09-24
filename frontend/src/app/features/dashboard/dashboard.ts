import { ChangeDetectionStrategy, Component } from '@angular/core';

/** Placeholder page. The real feature arrives with its own story (docs/13). */
@Component({
  selector: 'app-dashboard',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h1>Dashboard</h1>
    <p>Coming with a later story.</p>
  `,
})
export class Dashboard {}
