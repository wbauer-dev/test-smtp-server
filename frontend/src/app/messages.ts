import { HttpClient, HttpErrorResponse, httpResource } from '@angular/common/http';
import { computed, inject, Injectable } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { ServerEvents } from './events';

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

  readonly all = computed(() => (this.list.hasValue() ? this.list.value() : []));
  readonly loading = this.list.isLoading;
  readonly error = this.list.error;

  constructor() {
    inject(ServerEvents).on('messages', () => this.reload());
  }

  reload(): void {
    this.list.reload();
  }

  /** Deletes a message. One that no longer exists, e.g. deleted in another tab, counts as deleted. */
  async delete(id: string): Promise<void> {
    try {
      await firstValueFrom(this.http.delete(messageUrl(id)));
    } catch (error) {
      if (!(error instanceof HttpErrorResponse && error.status === 404)) {
        throw error;
      }
    }
    this.reload();
  }

  async deleteAll(): Promise<void> {
    await firstValueFrom(this.http.delete('/api/messages'));
    this.reload();
  }
}
