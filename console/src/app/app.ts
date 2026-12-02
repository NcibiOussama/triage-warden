import { Component, computed, effect, inject, signal } from '@angular/core';
import { DOCUMENT } from '@angular/common';
import { Title } from '@angular/platform-browser';
import {
  ActivatedRouteSnapshot,
  NavigationEnd,
  Router,
  RouterLink,
  RouterLinkActive,
  RouterOutlet,
} from '@angular/router';

import { AuthService } from './auth';
import { MessageKey } from './i18n/en';
import { I18n } from './i18n/i18n';
import { Logo } from './logo';
import { InvitePage } from './pages/invite';
import { SuspendedPage } from './pages/suspended';
import { OnboardingPage } from './pages/onboarding';
import { SignInPage } from './pages/sign-in';
import { ThemeService } from './theme';

interface NavLink {
  path: string;
  label: MessageKey;
  exact: boolean;
}

/**
 * The frame around every page: brand, navigation and who is logged in.
 * A visitor who is not logged in sees only the sign-in page.
 */
@Component({
  imports: [Logo, RouterLink, RouterLinkActive, RouterOutlet, SignInPage, OnboardingPage, InvitePage, SuspendedPage],
  selector: 'app-root',
  styleUrl: './app.css',
  templateUrl: './app.html',
})
export class App {
  protected readonly t = inject(I18n).t;
  protected readonly auth = inject(AuthService);

  /** An invitation link is opened outside the shell, before any other page. */
  protected readonly onInvitePage = inject(DOCUMENT).location.pathname === '/invite';

  private readonly organisationLinks: NavLink[] = [
    { path: '/', label: 'nav.status', exact: true },
    { path: '/findings', label: 'nav.findings', exact: false },
    { path: '/projects', label: 'nav.projects', exact: false },
    { path: '/how-it-works', label: 'nav.howItWorks', exact: false },
    { path: '/organisation', label: 'nav.organisation', exact: false },
  ];

  /**
   * The pages of the organisation, and the Platform page for platform admins.
   * A platform admin without an organisation sees only the Platform page.
   */
  protected readonly visibleLinks = computed<NavLink[]>(() => {
    const me = this.auth.me();
    const links = me?.organisation ? [...this.organisationLinks] : [];
    if (me?.platformAdmin) {
      links.push({ path: '/platform', label: 'nav.platform', exact: false });
    }
    return links;
  });

  protected readonly settingsLink: NavLink = {
    path: '/settings',
    label: 'nav.settings',
    exact: false,
  };

  private readonly pageTitle = signal<MessageKey | null>(null);

  constructor() {
    // Creating the service applies the remembered theme at start-up.
    inject(ThemeService);
    this.auth.check();

    const router = inject(Router);
    const title = inject(Title);
    router.events.subscribe((event) => {
      if (event instanceof NavigationEnd) {
        this.pageTitle.set(titleKey(router.routerState.snapshot.root));
      }
    });
    // Runs again when the page or the language changes.
    effect(() => {
      // A visitor who is not logged in sees only the sign-in page.
      const key = this.auth.state() === 'signed-out' ? 'signIn.title' : this.pageTitle();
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
