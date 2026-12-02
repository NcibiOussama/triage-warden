import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, inject, signal } from '@angular/core';

import { AuthService } from '../auth';
import { ModelAccuracyCard } from './model-accuracy';
import { TopModels } from './top-models';
import { MessageKey, en } from '../i18n/en';
import { I18n, LANGUAGES, Lang } from '../i18n/i18n';
import { THEMES, Theme, ThemeService } from '../theme';

type Kind = 'OPENAI_COMPATIBLE' | 'ANTHROPIC';

/** A provider as the server returns it. There is no key in it, by design. */
interface Provider {
  id: string;
  name: string;
  kind: Kind;
  baseUrl: string;
  model: string;
  hasApiKey: boolean;
  apiKeyLast4: string | null;
  isDefault: boolean;
  /** Decided by the qualification on the platform benchmark, with this key. */
  level: Level;
  qualificationStatus: 'RUNNING' | 'DONE' | 'FAILED' | null;
  /** The numbers of the last qualification, as JSON. */
  qualification: string | null;
  qualificationError: string | null;
  /** Who accepted the risk of using it below the bar, or null. */
  warningAcceptedBy?: string | null;
}

type Level = 'UNMEASURED' | 'RECOMMENDED' | 'ALLOWED' | 'BLOCKED';

interface QualificationNumbers {
  cases: number;
  correct: number;
  missed: number;
  tricks: number;
  fooled: number;
}

const LEVEL_BADGES: Record<Level, string> = {
  RECOMMENDED: 'tw-badge--success',
  ALLOWED: 'tw-badge--medium',
  BLOCKED: 'tw-badge--critical',
  UNMEASURED: '',
};

/** While a qualification runs, the list is read again this often. */
const QUALIFICATION_POLL_MS = 3000;

interface Form {
  /** null while adding a new provider. */
  id: string | null;
  editedName: string;
  name: string;
  kind: Kind;
  baseUrl: string;
  model: string;
  apiKey: string;
}

interface Preset {
  name: string;
  kind: Kind;
  baseUrl: string;
}

/** Known services, to save typing. The model is left to the user: names change often. */
const PRESETS: readonly Preset[] = [
  { name: 'Groq', kind: 'OPENAI_COMPATIBLE', baseUrl: 'https://api.groq.com/openai/v1' },
  { name: 'OpenRouter', kind: 'OPENAI_COMPATIBLE', baseUrl: 'https://openrouter.ai/api/v1' },
  {
    name: 'Google Gemini',
    kind: 'OPENAI_COMPATIBLE',
    baseUrl: 'https://generativelanguage.googleapis.com/v1beta/openai',
  },
  { name: 'Hugging Face', kind: 'OPENAI_COMPATIBLE', baseUrl: 'https://router.huggingface.co/v1' },
  { name: 'Anthropic', kind: 'ANTHROPIC', baseUrl: 'https://api.anthropic.com' },
];

const KINDS: readonly Kind[] = ['OPENAI_COMPATIBLE', 'ANTHROPIC'];
const API = '/api/settings/llm-providers';

@Component({
  imports: [ModelAccuracyCard, TopModels],
  selector: 'app-settings-page',
  templateUrl: './settings.html',
  styleUrl: './settings.css',
})
export class SettingsPage {
  private readonly http = inject(HttpClient);

  protected readonly i18n = inject(I18n);
  protected readonly t = this.i18n.t;
  protected readonly themes = inject(ThemeService);

  protected readonly languages = LANGUAGES;
  protected readonly themeChoices = THEMES;
  protected readonly kinds = KINDS;
  protected readonly presets = PRESETS;

  protected readonly providers = signal<Provider[]>([]);
  protected readonly loadState = signal<'loading' | 'loaded' | 'failed'>('loading');
  protected readonly form = signal<Form | null>(null);
  protected readonly saving = signal(false);
  protected readonly formError = signal<MessageKey | null>(null);
  protected readonly listError = signal<MessageKey | null>(null);
  protected readonly confirmingDelete = signal<string | null>(null);

  /** The LLM providers are for admins and owners only. */
  protected readonly isAdmin = inject(AuthService).can('ADMIN');

  constructor() {
    if (this.isAdmin) {
      this.reload();
    }
    inject(DestroyRef).onDestroy(() => {
      if (this.pollTimer !== null) {
        clearTimeout(this.pollTimer);
      }
    });
  }

  protected setLanguage(value: string): void {
    const language = LANGUAGES.find((candidate) => candidate.code === value);
    if (language) {
      this.i18n.lang.set(language.code as Lang);
    }
  }

  protected setTheme(value: string): void {
    const theme = THEMES.find((candidate) => candidate === value);
    if (theme) {
      this.themes.theme.set(theme as Theme);
    }
  }

  protected themeLabel(theme: Theme): MessageKey {
    return `settings.theme.${theme}`;
  }

  protected kindLabel(kind: Kind): MessageKey {
    return `settings.llm.kind.${kind}`;
  }

  protected startAdding(): void {
    this.formError.set(null);
    this.form.set({
      id: null,
      editedName: '',
      name: '',
      kind: 'OPENAI_COMPATIBLE',
      baseUrl: '',
      model: '',
      apiKey: '',
    });
  }

  protected startEditing(provider: Provider): void {
    this.formError.set(null);
    this.form.set({
      id: provider.id,
      editedName: provider.name,
      name: provider.name,
      kind: provider.kind,
      baseUrl: provider.baseUrl,
      model: provider.model,
      // Always empty: the saved key is never sent to the browser.
      apiKey: '',
    });
  }

  protected closeForm(): void {
    this.form.set(null);
    this.formError.set(null);
  }

  protected applyPreset(name: string): void {
    const preset = PRESETS.find((candidate) => candidate.name === name);
    if (preset) {
      this.patch({ name: preset.name, kind: preset.kind, baseUrl: preset.baseUrl });
    }
  }

  protected patch(change: Partial<Form>): void {
    this.form.update((form) => (form ? { ...form, ...change } : form));
  }

  protected setKind(value: string): void {
    const kind = KINDS.find((candidate) => candidate === value);
    if (kind) {
      this.patch({ kind });
    }
  }

  protected save(event: Event): void {
    event.preventDefault();
    const form = this.form();
    if (!form || this.saving()) {
      return;
    }
    if (!form.name.trim() || !form.baseUrl.trim() || !form.model.trim()) {
      this.formError.set('settings.error.required');
      return;
    }
    const body = {
      name: form.name,
      kind: form.kind,
      baseUrl: form.baseUrl,
      model: form.model,
      apiKey: form.apiKey,
    };
    const request = form.id
      ? this.http.put<Provider>(`${API}/${form.id}`, body)
      : this.http.post<Provider>(API, body);
    this.saving.set(true);
    this.formError.set(null);
    request.subscribe({
      next: () => {
        this.saving.set(false);
        // Closing the form also drops the typed key from memory.
        this.closeForm();
        this.reload();
      },
      error: (error: HttpErrorResponse) => {
        this.saving.set(false);
        this.formError.set(errorKey(error));
      },
    });
  }

  /** Below the bar or not measured, and nobody accepted the risk yet. */
  protected needsAcceptance(provider: Provider): boolean {
    return (provider.level === 'ALLOWED' || provider.level === 'UNMEASURED' || !provider.level)
      && !provider.warningAcceptedBy && provider.qualificationStatus !== 'RUNNING';
  }

  protected readonly confirmingRisk = signal<string | null>(null);

  protected acceptRisk(provider: Provider): void {
    this.listError.set(null);
    this.confirmingRisk.set(null);
    this.http.post(`${API}/${provider.id}/accept-warning`, null).subscribe({
      next: () => this.reload(),
      error: (error: HttpErrorResponse) => this.listError.set(errorKey(error)),
    });
  }

  protected makeDefault(provider: Provider): void {
    this.listError.set(null);
    this.http.post(`${API}/${provider.id}/default`, null).subscribe({
      next: () => this.reload(),
      error: (error: HttpErrorResponse) => this.listError.set(errorKey(error)),
    });
  }

  protected remove(provider: Provider): void {
    this.listError.set(null);
    this.confirmingDelete.set(null);
    this.http.delete(`${API}/${provider.id}`).subscribe({
      next: () => this.reload(),
      error: (error: HttpErrorResponse) => {
        this.listError.set(errorKey(error));
        this.reload();
      },
    });
  }

  protected levelBadge(level: Level): string {
    return LEVEL_BADGES[level] ?? '';
  }

  protected levelLabel(level: Level): MessageKey {
    const key = `level.${level}`;
    return key in en ? (key as MessageKey) : 'level.UNMEASURED';
  }

  /** The numbers of the last qualification; null when there are none or they are not readable. */
  protected numbers(provider: Provider): QualificationNumbers | null {
    if (!provider.qualification) {
      return null;
    }
    try {
      const parsed = JSON.parse(provider.qualification) as QualificationNumbers;
      return typeof parsed.cases === 'number' ? parsed : null;
    } catch {
      return null;
    }
  }

  protected qualificationError(provider: Provider): MessageKey {
    const key = `level.error.${provider.qualificationError}`;
    return key in en ? (key as MessageKey) : 'level.error.generic';
  }

  /** Measures the provider again on the platform benchmark, with its own key. */
  protected qualify(provider: Provider): void {
    this.http.post(`${API}/${provider.id}/qualify`, null).subscribe({
      next: () => this.reload(),
      error: () => this.reload(),
    });
  }

  private pollTimer: ReturnType<typeof setTimeout> | null = null;

  private reload(): void {
    if (this.pollTimer !== null) {
      clearTimeout(this.pollTimer);
      this.pollTimer = null;
    }
    this.http.get<Provider[]>(API).subscribe({
      next: (providers) => {
        this.providers.set(providers);
        this.loadState.set('loaded');
        // A qualification runs in the background: look again until it ends.
        if (providers.some((provider) => provider.qualificationStatus === 'RUNNING')) {
          this.pollTimer = setTimeout(() => this.reload(), QUALIFICATION_POLL_MS);
        }
      },
      error: () => this.loadState.set('failed'),
    });
  }
}

/** Turns a server error code into a translation key, with a safe fallback. */
function errorKey(error: HttpErrorResponse): MessageKey {
  const body: unknown = error.error;
  const code =
    typeof body === 'object' && body !== null && 'code' in body ? String(body.code) : '';
  const key = `settings.error.${code}`;
  // The code comes from the network: use it only if it is one of our own keys.
  return key in en ? (key as MessageKey) : 'settings.error.generic';
}
