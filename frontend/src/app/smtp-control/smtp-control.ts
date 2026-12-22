import { Component, computed, inject, linkedSignal, signal } from '@angular/core';
import { Smtp, SmtpSettings } from '../smtp';

/** Shows whether the SMTP server runs, and starts, stops or moves it to another port. */
@Component({
  selector: 'app-smtp-control',
  templateUrl: './smtp-control.html',
  styleUrl: './smtp-control.css',
})
export class SmtpControl {
  protected readonly smtp = inject(Smtp);

  /** The port field; follows the server's port until edited. */
  protected readonly portInput = linkedSignal(() => String(this.smtp.status()?.port ?? ''));
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);

  private readonly port = computed(() => Number(this.portInput()));
  protected readonly portValid = computed(() => Number.isInteger(this.port()) && this.port() >= 1 && this.port() <= 65535);
  protected readonly portChanged = computed(() => this.portValid() && this.port() !== this.smtp.status()?.port);

  protected applyPort(): void {
    if (this.portChanged()) {
      this.update({ port: this.port() });
    }
  }

  /** Stops the server, or starts it, on the port in the field if that was changed. */
  protected toggle(): void {
    const status = this.smtp.status();
    if (!status) {
      return;
    }
    if (status.running) {
      this.update({ running: false });
    } else {
      this.update(this.portChanged() ? { running: true, port: this.port() } : { running: true });
    }
  }

  private async update(settings: SmtpSettings): Promise<void> {
    this.busy.set(true);
    this.error.set(null);
    try {
      await this.smtp.update(settings);
    } catch (error) {
      this.error.set((error as Error).message);
    } finally {
      this.busy.set(false);
    }
  }
}
