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
    path: 'findings',
    data: { titleKey: 'nav.findings' },
    loadComponent: () => import('./pages/findings').then((m) => m.FindingsPage),
  },
  {
    path: 'projects',
    data: { titleKey: 'nav.projects' },
    loadComponent: () => import('./pages/projects').then((m) => m.ProjectsPage),
  },
  {
    path: 'how-it-works',
    data: { titleKey: 'nav.howItWorks' },
    loadComponent: () => import('./pages/how-it-works').then((m) => m.HowItWorksPage),
  },
  {
    path: 'organisation',
    data: { titleKey: 'nav.organisation' },
    loadComponent: () => import('./pages/organisation').then((m) => m.OrganisationPage),
  },
  {
    path: 'platform',
    data: { titleKey: 'nav.platform' },
    loadComponent: () => import('./pages/platform').then((m) => m.PlatformPage),
  },
  {
    path: 'settings',
    data: { titleKey: 'nav.settings' },
    loadComponent: () => import('./pages/settings').then((m) => m.SettingsPage),
  },
  // An invitation link. The shell shows the invitation page itself, outside
  // the pages; this route only keeps the address from being redirected.
  { path: 'invite', children: [] },
  { path: '**', redirectTo: '' },
];
