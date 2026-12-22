import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { SmtpControl } from './smtp-control';

describe('SmtpControl', () => {
  let http: HttpTestingController;
  let fixture: ComponentFixture<SmtpControl>;
  let element: HTMLElement;

  const button = (text: string) =>
    [...element.querySelectorAll('button')].find((b) => b.textContent?.trim() === text) as HTMLButtonElement;

  beforeEach(async () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(SmtpControl);
    element = fixture.nativeElement;
    TestBed.tick();
    http.expectOne('/api/smtp').flush({ running: true, port: 2525, bindAddress: '127.0.0.1' });
    await fixture.whenStable();
  });

  it('moves the server to the entered port', async () => {
    expect(button('Apply')).toBeUndefined();
    const input = element.querySelector('input')!;
    input.value = '2600';
    input.dispatchEvent(new Event('input'));
    await fixture.whenStable();

    button('Apply').click();
    const request = http.expectOne({ method: 'PUT', url: '/api/smtp' });
    expect(request.request.body).toEqual({ port: 2600 });
    request.flush({ running: true, port: 2600, bindAddress: '127.0.0.1' });
    await fixture.whenStable();

    expect(input.value).toBe('2600');
    expect(button('Apply')).toBeUndefined();
  });

  it('stops the server', async () => {
    button('Stop').click();
    const request = http.expectOne({ method: 'PUT', url: '/api/smtp' });
    expect(request.request.body).toEqual({ running: false });
    request.flush({ running: false, port: 2525, bindAddress: '127.0.0.1' });
    await fixture.whenStable();

    expect(element.querySelector('.state')?.textContent).toContain('SMTP stopped');
    expect(button('Start')).toBeDefined();
  });

  it("shows the server's explanation when the port is taken", async () => {
    const input = element.querySelector('input')!;
    input.value = '25';
    input.dispatchEvent(new Event('input'));
    await fixture.whenStable();

    button('Apply').click();
    http
      .expectOne({ method: 'PUT', url: '/api/smtp' })
      .flush({ detail: 'Port 25 is not available: Permission denied' }, { status: 409, statusText: 'Conflict' });
    await fixture.whenStable();

    expect(element.querySelector('[role=alert]')?.textContent).toContain('Port 25 is not available');
  });
});
