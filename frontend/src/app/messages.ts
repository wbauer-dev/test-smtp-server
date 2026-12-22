import { HttpClient, httpResource } from '@angular/common/http';
import { computed, DestroyRef, inject, Injectable, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';

export interface MessageSummary {
  id: string;
  received: string;
  size: number;
  from: string;
  to: string[];
  subject: string | null;
  /** SMTP sender (MAIL FROM). */
  envelopeFrom: string | null;
  /** SMTP recipients (RCPT TO), Bcc recipients included. */
  envelopeTo: string[];
}

export interface MessageHeader {
  name: string;
  value: string;
}

export interface Attachment {
  index: number;
  filename: string;
  contentType: string;
  size: number;
  contentId: string | null;
}

export interface MessageDetail extends MessageSummary {
  cc: string[];
  replyTo: string[];
  date: string | null;
  text: string | null;
  hasHtml: boolean;
  headers: MessageHeader[];
  attachments: Attachment[];
  parseError: string | null;
}

export interface ServerInfo {
  smtpPort: number;
}

export function messageUrl(id: string): string {
  return `/api/messages/${encodeURIComponent(id)}`;
}

/** Case-insensitive match against subject, senders and recipients. */
export function matchesQuery(message: MessageSummary, query: string): boolean {
  const q = query.trim().toLowerCase();
  if (!q) {
    return true;
  }
  return [message.subject, message.from, message.envelopeFrom, ...message.to, ...message.envelopeTo].some((value) =>
    value?.toLowerCase().includes(q),
  );
}

/** Envelope recipients that appear in neither To nor Cc, i.e. Bcc recipients. */
export function hiddenRecipients(message: MessageDetail): string[] {
  const visible = [...message.to, ...message.cc].map((address) => address.toLowerCase());
  return message.envelopeTo.filter((address) => !visible.some((header) => header.includes(address.toLowerCase())));
}

/**
 * The message list, kept current through the server's event stream: new mail shows up without
 * reloading the page.
 */
@Injectable({ providedIn: 'root' })
export class Messages {
  private readonly http = inject(HttpClient);
  private readonly list = httpResource<MessageSummary[]>(() => '/api/messages', { defaultValue: [] });

  readonly server = httpResource<ServerInfo>(() => '/api/server');
  readonly all = computed(() => (this.list.hasValue() ? this.list.value() : []));
  readonly loading = this.list.isLoading;
  readonly error = this.list.error;
  /** Whether the event stream is connected. */
  readonly live = signal(false);

  constructor() {
    if (typeof EventSource === 'undefined') {
      return;
    }
    const events = new EventSource('/api/events');
    let connectedBefore = false;
    events.onopen = () => {
      this.live.set(true);
      if (connectedBefore) {
        this.reload(); // changes may have been missed while disconnected
      }
      connectedBefore = true;
    };
    events.onerror = () => this.live.set(false);
    events.addEventListener('changed', () => this.reload());
    inject(DestroyRef).onDestroy(() => events.close());
  }

  reload(): void {
    this.list.reload();
  }

  async delete(id: string): Promise<void> {
    await firstValueFrom(this.http.delete(messageUrl(id)));
    this.reload();
  }

  async deleteAll(): Promise<void> {
    await firstValueFrom(this.http.delete('/api/messages'));
    this.reload();
  }
}
