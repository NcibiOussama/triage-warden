import { Component, inject } from '@angular/core';
import { RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';

import { Logo } from './logo';
import { Theme, ThemeService } from './theme';

const THEME_LABELS: Record<Theme, string> = {
  system: 'System',
  light: 'Light',
  dark: 'Dark',
};

/** The frame around every page: brand, navigation and theme switch. */
@Component({
  imports: [Logo, RouterLink, RouterLinkActive, RouterOutlet],
  selector: 'app-root',
  styleUrl: './app.css',
  templateUrl: './app.html',
})
export class App {
  protected readonly themes = inject(ThemeService);
  protected readonly themeLabels = THEME_LABELS;

  protected readonly links = [
    { path: '/', label: 'Status', exact: true },
    { path: '/how-it-works', label: 'How it works', exact: false },
    { path: '/design-system', label: 'Design system', exact: false },
  ];
}
