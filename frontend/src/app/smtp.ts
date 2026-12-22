import { HttpClient, HttpErrorResponse, httpResource } from '@angular/common/http';
import { computed, inject, Injectable } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { ServerEvents } from './events';

export interface SmtpStatus {
  running: boolean;
  /** The port the server listens on, or will listen on when started. */
  port: number;
  bindAddress: string;
}

/** Fields left out stay as they are. */
export interface SmtpSettings {
  running?: boolean;
  port?: number;
}

/** The server's explanation of a failed request, e.g. "Port 25 is not available: ...". */
export function errorMessage(error: unknown): string {
  if (error instanceof HttpErrorResponse) {
    return error.error?.detail ?? error.message;
  }
  return error instanceof Error ? error.message : String(error);
}

/** Status and settings of the SMTP server, kept current through the server's event stream. */
@Injectable({ providedIn: 'root' })
export class Smtp {
  private readonly http = inject(HttpClient);
  private readonly resource = httpResource<SmtpStatus>(() => '/api/smtp');

  readonly status = computed(() => (this.resource.hasValue() ? this.resource.value() : undefined));

  constructor() {
    inject(ServerEvents).on('smtp', () => this.resource.reload());
  }

  /** Applies the settings. Rejects with the server's explanation, e.g. when the port is taken. */
  async update(settings: SmtpSettings): Promise<SmtpStatus> {
    try {
      const status = await firstValueFrom(this.http.put<SmtpStatus>('/api/smtp', settings));
      this.resource.set(status);
      return status;
    } catch (error) {
      throw new Error(errorMessage(error));
    }
  }
}
