import { Routes } from '@angular/router';

export const routes: Routes = [
  {
    path: '',
    pathMatch: 'full',
    title: 'Status · Triage Warden',
    loadComponent: () => import('./pages/status').then((m) => m.StatusPage),
  },
  {
    path: 'how-it-works',
    title: 'How it works · Triage Warden',
    loadComponent: () => import('./pages/how-it-works').then((m) => m.HowItWorksPage),
  },
  {
    path: 'design-system',
    title: 'Design system · Triage Warden',
    loadComponent: () => import('./pages/design-system').then((m) => m.DesignSystemPage),
  },
  { path: '**', redirectTo: '' },
];
