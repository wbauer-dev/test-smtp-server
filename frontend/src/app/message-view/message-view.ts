import { HttpErrorResponse, httpResource } from '@angular/common/http';
import { DatePipe } from '@angular/common';
import { Component, computed, inject, input, linkedSignal } from '@angular/core';
import { DomSanitizer } from '@angular/platform-browser';
import { Router } from '@angular/router';
import { formatSize } from '../format';
import { hiddenRecipients, MessageDetail, messageUrl, Messages } from '../messages';

type Tab = 'html' | 'text' | 'headers' | 'raw';

@Component({
  selector: 'app-message-view',
  imports: [DatePipe],
  templateUrl: './message-view.html',
  styleUrl: './message-view.css',
})
export class MessageView {
  /** Bound from the route parameter. */
  readonly id = input.required<string>();

  private readonly messages = inject(Messages);
  private readonly router = inject(Router);
  private readonly sanitizer = inject(DomSanitizer);

  protected readonly detail = httpResource<MessageDetail>(() => messageUrl(this.id()));
  protected readonly tab = linkedSignal<Tab>(() =>
    this.detail.hasValue() && this.detail.value().hasHtml ? 'html' : 'text',
  );
  /** Loaded only when the Raw tab is open. */
  protected readonly raw = httpResource.text(() => (this.tab() === 'raw' ? `${messageUrl(this.id())}/raw` : undefined));

  protected readonly rawUrl = computed(() => `${messageUrl(this.id())}/raw`);
  /** Our own API URL; the server sends the HTML with a sandboxing Content-Security-Policy. */
  protected readonly htmlUrl = computed(() =>
    this.sanitizer.bypassSecurityTrustResourceUrl(`${messageUrl(this.id())}/html`),
  );
  protected readonly bcc = computed(() => (this.detail.hasValue() ? hiddenRecipients(this.detail.value()) : []));
  protected readonly notFound = computed(() => {
    const error: unknown = this.detail.error();
    const cause = error instanceof HttpErrorResponse ? error : (error as { cause?: unknown } | undefined)?.cause;
    return cause instanceof HttpErrorResponse && cause.status === 404;
  });
  protected readonly formatSize = formatSize;

  protected attachmentUrl(index: number): string {
    return `${messageUrl(this.id())}/attachments/${index}`;
  }

  /** Deletes the message and moves on to the next one in the list. */
  protected async delete(): Promise<void> {
    const list = this.messages.all();
    const index = list.findIndex((m) => m.id === this.id());
    const next = index < 0 ? undefined : (list[index + 1] ?? list[index - 1]);
    await this.messages.delete(this.id());
    await this.router.navigate(next ? ['/messages', next.id] : ['/']);
  }
}
