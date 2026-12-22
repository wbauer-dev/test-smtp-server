import { Component, inject } from '@angular/core';
import { Router, RouterLink, RouterOutlet } from '@angular/router';
import { MessageList } from './message-list/message-list';
import { Messages } from './messages';

@Component({
  selector: 'app-root',
  imports: [RouterOutlet, RouterLink, MessageList],
  templateUrl: './app.html',
  styleUrl: './app.css',
})
export class App {
  protected readonly messages = inject(Messages);
  private readonly router = inject(Router);

  protected async deleteAll(): Promise<void> {
    if (!confirm(`Delete all ${this.messages.all().length} messages?`)) {
      return;
    }
    await this.messages.deleteAll();
    await this.router.navigate(['/']);
  }
}
