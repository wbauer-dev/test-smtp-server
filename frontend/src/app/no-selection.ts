import { Component, inject } from '@angular/core';
import { Messages } from './messages';

@Component({
  selector: 'app-no-selection',
  template: `
    <div class="placeholder">
      <span class="badge">
        <svg class="icon" viewBox="0 0 24 24" aria-hidden="true">
          <path d="M3 13h5l1.5 3h5l1.5-3h5" />
          <path d="M5.6 5h12.8L21 13v5a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-5z" />
        </svg>
      </span>
      @if (messages.all().length) {
        <p class="title">Select a message to read it.</p>
        <p class="hint">{{ messages.all().length }} {{ messages.all().length === 1 ? 'message' : 'messages' }} in the inbox.</p>
      } @else {
        <p class="title">Waiting for mail.</p>
        <p class="hint">Messages appear here as soon as they arrive.</p>
      }
    </div>
  `,
  styles: ':host { flex: 1; display: flex; }',
})
export class NoSelection {
  protected readonly messages = inject(Messages);
}
