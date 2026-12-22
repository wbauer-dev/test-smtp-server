import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { App } from './app';
import { MessageSummary } from './messages';

describe('App', () => {
  let http: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [App],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);
  });

  it('lists received messages', async () => {
    const fixture = TestBed.createComponent(App);
    TestBed.tick(); // starts the HTTP requests; whenStable() would wait for them

    const message: MessageSummary = {
      id: '20261222-100000-000-0001',
      received: '2026-12-22T09:00:00Z',
      size: 1234,
      from: 'Alice <alice@example.com>',
      to: ['bob@example.com'],
      subject: 'Welcome aboard',
      envelopeFrom: 'alice@example.com',
      envelopeTo: ['bob@example.com'],
    };
    http.expectOne('/api/messages').flush([message]);
    http.expectOne('/api/server').flush({ smtpPort: 2525 });
    await fixture.whenStable();

    const page = fixture.nativeElement as HTMLElement;
    expect(page.querySelector('.item .subject')?.textContent).toContain('Welcome aboard');
    expect(page.querySelector('.item')?.getAttribute('href')).toBe('/messages/20261222-100000-000-0001');
    expect(page.querySelector('.smtp')?.textContent).toContain('2525');
  });

  it('shows how to send mail when there is none', async () => {
    const fixture = TestBed.createComponent(App);
    TestBed.tick(); // starts the HTTP requests; whenStable() would wait for them
    http.expectOne('/api/messages').flush([]);
    http.expectOne('/api/server').flush({ smtpPort: 2526 });
    await fixture.whenStable();

    expect((fixture.nativeElement as HTMLElement).querySelector('.empty')?.textContent).toContain('localhost:2526');
  });
});
