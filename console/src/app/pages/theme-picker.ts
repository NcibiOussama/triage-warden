import { ChangeDetectionStrategy, Component, inject, input, model } from '@angular/core';

import { I18n } from '../i18n/i18n';

/** A list a scan can look for (roadmap B7), as GET /api/themes gives it. */
export interface ThemeList {
  id: string;
  title: string;
  edition: string;
  source: string;
  items: { id: string; title: string }[];
}

/** The readable name of a theme key ("owasp-top10-2025/A05"), or the key itself. */
export function themeLabel(lists: ThemeList[], key: string | null | undefined): string {
  if (!key) {
    return '';
  }
  const [listId, itemId] = key.split('/', 2);
  const list = lists.find((candidate) => candidate.id === listId);
  if (!list) {
    return key;
  }
  const name = `${list.title} ${list.edition}`;
  const item = itemId ? list.items.find((candidate) => candidate.id === itemId) : undefined;
  return item ? `${name}: ${item.id} ${item.title}` : name;
}

/**
 * "What to look for": everything, a whole list, or one item of it. The list
 * and item names are the official English names, kept as they are.
 */
@Component({
  selector: 'app-theme-picker',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="tw-field theme-picker">
      <label [for]="inputId()">{{ t('findings.theme.label') }}</label>
      <select [id]="inputId()" class="tw-input" (change)="value.set($any($event.target).value)">
        <option value="" [selected]="value() === ''">{{ t('findings.theme.all') }}</option>
        @for (list of lists(); track list.id) {
          <optgroup [label]="list.title + ' ' + list.edition">
            <option [value]="list.id" [selected]="value() === list.id">
              {{ t('findings.theme.wholeList', { list: list.title + ' ' + list.edition }) }}
            </option>
            @for (item of list.items; track item.id) {
              <option [value]="list.id + '/' + item.id" [selected]="value() === list.id + '/' + item.id">
                {{ item.id }} {{ item.title }}
              </option>
            }
          </optgroup>
        }
      </select>
      <span class="tw-field__help">{{ t('findings.theme.help') }}</span>
    </div>
  `,
})
export class ThemePicker {
  protected readonly t = inject(I18n).t;

  readonly inputId = input.required<string>();
  readonly lists = input.required<ThemeList[]>();
  /** The chosen theme key; '' for everything. */
  readonly value = model('');
}
