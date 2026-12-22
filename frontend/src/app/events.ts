import { DestroyRef, inject, Injectable, signal } from '@angular/core';

export type ServerEventType = 'messages' | 'smtp';

/** The server's event stream (/api/events), shared by everything that needs to stay current. */
@Injectable({ providedIn: 'root' })
export class ServerEvents {
  /** Whether the event stream is connected. */
  readonly live = signal(false);

  private readonly source = typeof EventSource === 'undefined' ? undefined : new EventSource('/api/events');
  private readonly handlers: (() => void)[] = [];

  constructor() {
    const source = this.source;
    if (!source) {
      return;
    }
    let connectedBefore = false;
    source.onopen = () => {
      this.live.set(true);
      if (connectedBefore) {
        this.handlers.forEach((handler) => handler()); // events may have been missed meanwhile
      }
      connectedBefore = true;
    };
    source.onerror = () => this.live.set(false);
    inject(DestroyRef).onDestroy(() => source.close());
  }

  /**
   * Calls the handler on each event of this type, and after a reconnect, until the returned
   * function is called.
   */
  on(type: ServerEventType, handler: () => void): () => void {
    this.source?.addEventListener(type, handler);
    this.handlers.push(handler);
    return () => {
      this.source?.removeEventListener(type, handler);
      const index = this.handlers.indexOf(handler);
      if (index >= 0) {
        this.handlers.splice(index, 1);
      }
    };
  }
}
