import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { MessageDetail, MessageSummary, messageUrl } from '../messages';
import { MessageView } from './message-view';

const first: MessageSummary = {
  id: '20261222-100000-000-0002',
  received: '2026-12-22T09:00:00Z',
  size: 100,
  from: 'alice@example.com',
  to: ['bob@example.com'],
  subject: 'First',
  envelopeFrom: 'alice@example.com',
  envelopeTo: ['bob@example.com'],
};
const second: MessageSummary = { ...first, id: '20261222-100000-000-0001', subject: 'Second' };
const detail: MessageDetail = {
  ...first,
  cc: [],
  replyTo: [],
  date: null,
  text: 'Hello',
  hasHtml: false,
  headers: [],
  attachments: [],
  parseError: null,
};

/** Stands in for the browser's EventSource, so a test can send the server's events. */
class FakeEventSource extends EventTarget {
  static last: FakeEventSource;
  onopen: (() => void) | null = null;
  onerror: (() => void) | null = null;
  private readonly listeners = new Map<string, number>();

  constructor(readonly url: string) {
    super();
    FakeEventSource.last = this;
  }

  override addEventListener(type: string, listener: EventListenerOrEventListenerObject | null): void {
    super.addEventListener(type, listener);
    this.listeners.set(type, this.listenerCount(type) + 1);
  }

  override removeEventListener(type: string, listener: EventListenerOrEventListenerObject | null): void {
    super.removeEventListener(type, listener);
    this.listeners.set(type, this.listenerCount(type) - 1);
  }

  listenerCount(type: string): number {
    return this.listeners.get(type) ?? 0;
  }

  emit(type: string): void {
    this.dispatchEvent(new Event(type));
  }

  close(): void {}
}

describe('MessageView', () => {
  let http: HttpTestingController;
  let fixture: ComponentFixture<MessageView>;
  let element: HTMLElement;
  let navigate: ReturnType<typeof vi.spyOn>;

  const deleteButton = () =>
    [...element.querySelectorAll('button')].find((b) => b.textContent?.trim() === 'Delete') as HTMLButtonElement;
  /** The request to this URL, once it is sent. */
  const request = (url: string) => vi.waitFor(() => http.expectOne(url));
  /** Answers the reload of the message list that follows a delete or a server event. */
  const flushListReload = async (list: MessageSummary[]) => (await request('/api/messages')).flush(list);

  beforeEach(async () => {
    vi.stubGlobal('EventSource', FakeEventSource);
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    http = TestBed.inject(HttpTestingController);
    navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    fixture = TestBed.createComponent(MessageView);
    fixture.componentRef.setInput('id', first.id);
    element = fixture.nativeElement;
    TestBed.tick();
    http.expectOne('/api/messages').flush([first, second]);
    http.expectOne(messageUrl(first.id)).flush(detail);
    await fixture.whenStable();
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('deletes the message and shows the next one', async () => {
    deleteButton().click();
    http.expectOne({ method: 'DELETE', url: messageUrl(first.id) }).flush(null, { status: 204, statusText: 'No Content' });
    await flushListReload([second]);
    await fixture.whenStable();

    expect(navigate).toHaveBeenCalledWith(['/messages', second.id]);
  });

  it('moves on when the message was already deleted elsewhere', async () => {
    deleteButton().click();
    http.expectOne({ method: 'DELETE', url: messageUrl(first.id) }).flush(null, { status: 404, statusText: 'Not Found' });
    await flushListReload([second]);
    await fixture.whenStable();

    expect(navigate).toHaveBeenCalledWith(['/messages', second.id]);
    expect(element.querySelector('[role=alert]')).toBeNull();
  });

  it('says why the message could not be deleted', async () => {
    deleteButton().click();
    http
      .expectOne({ method: 'DELETE', url: messageUrl(first.id) })
      .flush({ detail: 'Permission denied' }, { status: 500, statusText: 'Internal Server Error' });
    await fixture.whenStable();

    expect(navigate).not.toHaveBeenCalled();
    expect(element.querySelector('[role=alert]')?.textContent).toContain('Could not delete this message: Permission denied');
  });

  it('shows that the message is gone when it was deleted elsewhere', async () => {
    FakeEventSource.last.emit('messages');
    await flushListReload([second]);
    (await request(messageUrl(first.id))).flush(null, { status: 404, statusText: 'Not Found' });
    await fixture.whenStable();

    expect(element.textContent).toContain('This message no longer exists.');
    expect(deleteButton()).toBeUndefined();
  });

  it('keeps the open tab when the message is reloaded', async () => {
    const tab = (name: string) =>
      [...element.querySelectorAll('[role=tab]')].find((t) => t.textContent?.trim() === name) as HTMLButtonElement;
    tab('Headers').click();
    await fixture.whenStable();

    FakeEventSource.last.emit('messages');
    await flushListReload([first, second]);
    (await request(messageUrl(first.id))).flush({ ...detail });
    await fixture.whenStable();

    expect(tab('Headers').getAttribute('aria-selected')).toBe('true');
  });

  it('stops listening for server events when closed', () => {
    expect(FakeEventSource.last.listenerCount('messages')).toBe(2); // the message list and this view
    fixture.destroy();
    expect(FakeEventSource.last.listenerCount('messages')).toBe(1);
  });
});
