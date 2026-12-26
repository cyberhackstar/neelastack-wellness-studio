import { Routes } from '@angular/router';

const pages = () => import('./pages');

export const routes: Routes = [
  { path: '', title: 'AĀRA Wellness · Live online yoga', loadComponent: () => import('./home').then((m) => m.Home) },
  { path: 'programmes/:slug', title: 'Programme · AĀRA Wellness', loadComponent: () => pages().then((m) => m.ProgrammePage) },
  { path: 'free-yoga-challenge', title: 'Free 14-Day Yoga Challenge · AĀRA', loadComponent: () => pages().then((m) => m.ChallengePage) },
  { path: 'start', redirectTo: 'free-yoga-challenge' },
  { path: 'link-in-bio', title: 'Anaya Mehra · Links', loadComponent: () => pages().then((m) => m.BioPage) },
  { path: 'student-login', title: 'Student login · AĀRA', loadComponent: () => import('./student').then((m) => m.Student) },
  { path: 'admin', title: 'Studio · AĀRA', loadComponent: () => import('./admin').then((m) => m.Admin) },
  { path: 'legal/:slug', title: 'Policies · AĀRA', loadComponent: () => pages().then((m) => m.LegalPage) },
  { path: '**', redirectTo: '' },
];
