import { Component, ElementRef, effect, inject, input, model, signal, viewChild } from '@angular/core';

import { I18n } from '../i18n/i18n';

/**
 * A file field with a drop zone: drop a file on it, or click to choose one.
 *
 * The real <input type="file"> stays in the page, hidden but focusable, so
 * the keyboard and screen readers work as with a normal field. The zone is
 * its label: clicking anywhere on it opens the file chooser.
 */
@Component({
  selector: 'app-file-drop',
  template: `
    <div class="tw-field">
      <span class="name" [id]="inputId() + '-label'">{{ label() }}</span>
      @if (file(); as chosen) {
        <div class="chosen">
          <svg viewBox="0 0 24 24" width="20" height="20" aria-hidden="true">
            <path d="M6 2h8l6 6v14H6z M14 2v6h6" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linejoin="round" />
          </svg>
          <span class="file">
            <span class="file__name">{{ chosen.name }}</span>
            <span class="tw-muted">{{ size(chosen.size) }}</span>
          </span>
          <button type="button" class="tw-btn tw-btn--ghost tw-btn--sm" (click)="clear()">
            {{ t('filedrop.remove') }}
          </button>
        </div>
      }
      <label
        class="zone"
        [for]="inputId()"
        [class.zone--over]="over()"
        [class.zone--hidden]="file() !== null"
        (dragenter)="onDrag($event)"
        (dragover)="onDrag($event)"
        (dragleave)="over.set(false)"
        (drop)="onDrop($event)"
      >
        <svg viewBox="0 0 24 24" width="24" height="24" aria-hidden="true">
          <path d="M12 16V4 M7 9l5-5 5 5 M4 15v5h16v-5" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round" />
        </svg>
        <span>
          {{ t('filedrop.drop') }} <span class="link">{{ t('filedrop.browse') }}</span>
        </span>
        <input
          #field
          class="tw-sr-only"
          type="file"
          [id]="inputId()"
          [accept]="accept()"
          [attr.aria-labelledby]="inputId() + '-label'"
          [attr.aria-describedby]="inputId() + '-help'"
          (change)="onChoose(field)"
        />
      </label>
      <span class="tw-field__help" [id]="inputId() + '-help'">{{ help() }}</span>
      @if (rejected()) {
        <span class="tw-field__help rejected" role="alert">{{ t('filedrop.wrongType') }}</span>
      }
    </div>
  `,
  styles: `
    .name {
      font-size: var(--tw-text-sm);
      font-weight: 500;
    }

    .zone {
      display: flex;
      flex-direction: column;
      align-items: center;
      justify-content: center;
      gap: var(--tw-space-2);
      min-height: 7rem;
      padding: var(--tw-space-4);
      border: 1.5px dashed var(--tw-border-strong);
      border-radius: var(--tw-radius-lg);
      background: var(--tw-surface);
      color: var(--tw-text-muted);
      font-size: var(--tw-text-sm);
      text-align: center;
      cursor: pointer;
      transition:
        border-color var(--tw-transition),
        background-color var(--tw-transition);
    }

    .zone:hover,
    .zone--over {
      border-color: var(--tw-brand-text);
      background: var(--tw-surface-2);
      color: var(--tw-text);
    }

    .zone--hidden {
      display: none;
    }

    /* The hidden input takes the focus; the zone shows it. */
    .zone:focus-within {
      box-shadow: var(--tw-focus-ring);
    }

    .link {
      color: var(--tw-brand-text);
      font-weight: 600;
      text-decoration: underline;
      text-underline-offset: 0.15em;
    }

    .chosen {
      display: flex;
      align-items: center;
      gap: var(--tw-space-3);
      min-height: 3.5rem;
      padding: var(--tw-space-2) var(--tw-space-3);
      border: 1px solid var(--tw-border-strong);
      border-radius: var(--tw-radius-lg);
      background: var(--tw-surface-2);
      color: var(--tw-text-muted);
    }

    .file {
      display: grid;
      flex: 1;
      min-width: 0;
      font-size: var(--tw-text-sm);
    }

    .file__name {
      overflow: hidden;
      color: var(--tw-text);
      font-family: var(--tw-font-mono);
      text-overflow: ellipsis;
      white-space: nowrap;
    }

    .rejected {
      color: var(--tw-danger);
    }
  `,
})
export class FileDrop {
  protected readonly t = inject(I18n).t;

  readonly inputId = input.required<string>();
  readonly label = input.required<string>();
  readonly help = input('');
  /** Same format as the accept attribute: ".sarif,.json,application/json". */
  readonly accept = input('');
  readonly file = model<File | null>(null);

  protected readonly over = signal(false);
  protected readonly rejected = signal(false);

  private readonly field = viewChild.required<ElementRef<HTMLInputElement>>('field');

  constructor() {
    // When the parent clears the file, clear the real input too.
    effect(() => {
      if (this.file() === null) {
        this.field().nativeElement.value = '';
      }
    });
  }

  protected onChoose(field: HTMLInputElement): void {
    this.take(field.files?.item(0) ?? null);
  }

  protected onDrag(event: DragEvent): void {
    // Without this, the browser opens the dropped file instead.
    event.preventDefault();
    this.over.set(true);
  }

  protected onDrop(event: DragEvent): void {
    event.preventDefault();
    this.over.set(false);
    this.take(event.dataTransfer?.files.item(0) ?? null);
  }

  protected clear(): void {
    this.rejected.set(false);
    this.file.set(null);
  }

  protected size(bytes: number): string {
    if (bytes < 1024) {
      return `${bytes} B`;
    }
    if (bytes < 1024 * 1024) {
      return `${(bytes / 1024).toFixed(1)} KB`;
    }
    return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
  }

  private take(file: File | null): void {
    if (file && !this.accepted(file)) {
      this.rejected.set(true);
      return;
    }
    this.rejected.set(false);
    this.file.set(file);
  }

  /**
   * The file chooser filters by type, but a dropped file is not filtered.
   * Only the extension is checked here; the server checks the content.
   */
  private accepted(file: File): boolean {
    const extensions = this.accept()
      .split(',')
      .map((entry) => entry.trim().toLowerCase())
      .filter((entry) => entry.startsWith('.'));
    const name = file.name.toLowerCase();
    return extensions.length === 0 || extensions.some((extension) => name.endsWith(extension));
  }
}
