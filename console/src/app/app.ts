import { Component, effect, inject, signal } from '@angular/core';
import { Title } from '@angular/platform-browser';
import {
  ActivatedRouteSnapshot,
  NavigationEnd,
  Router,
  RouterLink,
  RouterLinkActive,
  RouterOutlet,
} from '@angular/router';

import { MessageKey } from './i18n/en';
import { I18n } from './i18n/i18n';
import { Logo } from './logo';
import { ThemeService } from './theme';

interface NavLink {
  path: string;
  label: MessageKey;
  exact: boolean;
}

/** The frame around every page: brand and navigation. */
@Component({
  imports: [Logo, RouterLink, RouterLinkActive, RouterOutlet],
  selector: 'app-root',
  styleUrl: './app.css',
  templateUrl: './app.html',
})
export class App {
  protected readonly t = inject(I18n).t;

  protected readonly links: NavLink[] = [
    { path: '/', label: 'nav.status', exact: true },
    { path: '/how-it-works', label: 'nav.howItWorks', exact: false },
    { path: '/design-system', label: 'nav.designSystem', exact: false },
  ];

  protected readonly settingsLink: NavLink = {
    path: '/settings',
    label: 'nav.settings',
    exact: false,
  };

  private readonly pageTitle = signal<MessageKey | null>(null);

  constructor() {
    // Creating the service applies the remembered theme at start-up.
    inject(ThemeService);

    const router = inject(Router);
    const title = inject(Title);
    router.events.subscribe((event) => {
      if (event instanceof NavigationEnd) {
        this.pageTitle.set(titleKey(router.routerState.snapshot.root));
      }
    });
    // Runs again when the page or the language changes.
    effect(() => {
      const key = this.pageTitle();
      title.setTitle(key ? `${this.t(key)} · Triage Warden` : 'Triage Warden');
    });
  }
}

/** The title key of the deepest active route. */
function titleKey(route: ActivatedRouteSnapshot): MessageKey | null {
  let current = route;
  while (current.firstChild) {
    current = current.firstChild;
  }
  return (current.data['titleKey'] as MessageKey | undefined) ?? null;
}
