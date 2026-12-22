import { Component, computed, input } from '@angular/core';
import { hue, initials } from './format';

/** A round badge with the initials of a sender, in a colour that stays the same per address. */
@Component({
  selector: 'app-avatar',
  template: '{{ letters() }}',
  host: {
    'aria-hidden': 'true',
    '[style.--hue]': 'hue()',
    '[style.--size.px]': 'size()',
  },
  styles: `
    :host {
      --size: 36px;
      display: inline-grid;
      place-items: center;
      flex: none;
      width: var(--size);
      height: var(--size);
      border-radius: 50%;
      background: hsl(var(--hue) 75% 92%);
      color: hsl(var(--hue) 50% 32%);
      box-shadow: inset 0 0 0 1px hsl(var(--hue) 60% 50% / 0.15);
      font-size: calc(var(--size) * 0.38);
      font-weight: 650;
      letter-spacing: 0.02em;
      user-select: none;
    }

    @media (prefers-color-scheme: dark) {
      :host {
        background: hsl(var(--hue) 35% 24%);
        color: hsl(var(--hue) 80% 82%);
      }
    }
  `,
})
export class Avatar {
  /** "Name <address>" or a bare address. */
  readonly address = input.required<string>();
  readonly size = input(36);

  protected readonly letters = computed(() => initials(this.address()));
  protected readonly hue = computed(() => hue(this.address()));
}
