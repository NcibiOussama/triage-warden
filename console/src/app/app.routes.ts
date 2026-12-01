import { Routes } from '@angular/router';

// titleKey is a translation key: the shell turns it into the browser tab title.
export const routes: Routes = [
  {
    path: '',
    pathMatch: 'full',
    data: { titleKey: 'nav.status' },
    loadComponent: () => import('./pages/status').then((m) => m.StatusPage),
  },
  {
    path: 'how-it-works',
    data: { titleKey: 'nav.howItWorks' },
    loadComponent: () => import('./pages/how-it-works').then((m) => m.HowItWorksPage),
  },
  {
    path: 'design-system',
    data: { titleKey: 'nav.designSystem' },
    loadComponent: () => import('./pages/design-system').then((m) => m.DesignSystemPage),
  },
  {
    path: 'settings',
    data: { titleKey: 'nav.settings' },
    loadComponent: () => import('./pages/settings').then((m) => m.SettingsPage),
  },
  { path: '**', redirectTo: '' },
];
