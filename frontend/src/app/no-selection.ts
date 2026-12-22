import { Component, inject } from '@angular/core';
import { Messages } from './messages';

@Component({
  selector: 'app-no-selection',
  template: `
    <div class="placeholder">
      @if (messages.all().length) {
        <p>Select a message to read it.</p>
      } @else {
        <p>Waiting for mail.</p>
        <p class="hint">Messages appear here as soon as they arrive.</p>
      }
    </div>
  `,
  styles: ':host { flex: 1; display: flex; }',
})
export class NoSelection {
  protected readonly messages = inject(Messages);
}
