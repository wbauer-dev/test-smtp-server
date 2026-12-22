import { DatePipe } from '@angular/common';
import { Component, computed, inject, signal } from '@angular/core';
import { RouterLink, RouterLinkActive } from '@angular/router';
import { matchesQuery, Messages } from '../messages';

@Component({
  selector: 'app-message-list',
  imports: [RouterLink, RouterLinkActive, DatePipe],
  templateUrl: './message-list.html',
  styleUrl: './message-list.css',
})
export class MessageList {
  protected readonly messages = inject(Messages);
  protected readonly query = signal('');
  protected readonly filtered = computed(() => this.messages.all().filter((m) => matchesQuery(m, this.query())));
}
