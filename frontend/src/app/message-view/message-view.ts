import { HttpErrorResponse, httpResource } from '@angular/common/http';
import { DatePipe } from '@angular/common';
import { Component, computed, DestroyRef, inject, input, linkedSignal } from '@angular/core';
import { DomSanitizer } from '@angular/platform-browser';
import { Router } from '@angular/router';
import { Avatar } from '../avatar';
import { ServerEvents } from '../events';
import { fileType, formatSize, parseAddress } from '../format';
import { hiddenRecipients, MessageDetail, messageUrl, Messages } from '../messages';
import { errorMessage } from '../smtp';

type Tab = 'html' | 'text' | 'headers' | 'raw';

@Component({
  selector: 'app-message-view',
  imports: [DatePipe, Avatar],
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
  /** Stays the same while the message is reloaded, so the open tab does not reset. */
  private readonly hasHtml = computed(() => this.detail.hasValue() && this.detail.value().hasHtml);
  protected readonly tab = linkedSignal<Tab>(() => (this.hasHtml() ? 'html' : 'text'));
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
  protected readonly fileType = fileType;
  protected readonly parseAddress = parseAddress;
  /** Why the last Delete failed; cleared when another message is shown. */
  protected readonly deleteError = linkedSignal<string, string | null>({ source: this.id, computation: () => null });

  constructor() {
    // Asks the server again whenever messages change, so a message deleted elsewhere (another
    // tab, Delete all, the .eml file removed) shows as gone instead of lingering.
    const off = inject(ServerEvents).on('messages', () => this.detail.reload());
    inject(DestroyRef).onDestroy(off);
  }

  protected attachmentUrl(index: number): string {
    return `${messageUrl(this.id())}/attachments/${index}`;
  }

  /** Deletes the message and moves on to the next one in the list. */
  protected async delete(): Promise<void> {
    const list = this.messages.all();
    const index = list.findIndex((m) => m.id === this.id());
    const next = index < 0 ? undefined : (list[index + 1] ?? list[index - 1]);
    this.deleteError.set(null);
    try {
      await this.messages.delete(this.id());
    } catch (error) {
      this.deleteError.set(errorMessage(error));
      return;
    }
    await this.router.navigate(next ? ['/messages', next.id] : ['/']);
  }
}
