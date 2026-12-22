import { DatePipe } from '@angular/common';
import { Component, computed, inject, signal } from '@angular/core';
import { RouterLink, RouterLinkActive } from '@angular/router';
import { Avatar } from '../avatar';
import { parseAddress } from '../format';
import { matchesQuery, Messages } from '../messages';
import { Smtp } from '../smtp';

@Component({
  selector: 'app-message-list',
  imports: [RouterLink, RouterLinkActive, DatePipe, Avatar],
  templateUrl: './message-list.html',
  styleUrl: './message-list.css',
})
export class MessageList {
  protected readonly messages = inject(Messages);
  protected readonly smtp = inject(Smtp);
  protected readonly query = signal('');
  protected readonly filtered = computed(() => this.messages.all().filter((m) => matchesQuery(m, this.query())));

  /** The sender's name, or the address if there is none. */
  protected senderName(from: string): string {
    const { name, address } = parseAddress(from);
    return name ?? (address || '(unknown sender)');
  }

  protected isToday(received: string): boolean {
    return new Date(received).toDateString() === new Date().toDateString();
  }
}
