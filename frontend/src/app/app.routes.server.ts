import { RenderMode, ServerRoute } from '@angular/ssr';
import { PROGRAMMES } from './brand';
import { LEGAL_SLUGS } from './pages';

export const serverRoutes: ServerRoute[] = [
  { path: 'programmes/:slug', renderMode: RenderMode.Prerender, getPrerenderParams: async () => PROGRAMMES.map((p) => ({ slug: p.slug })) },
  { path: 'legal/:slug', renderMode: RenderMode.Prerender, getPrerenderParams: async () => LEGAL_SLUGS.map((slug) => ({ slug })) },
  { path: '**', renderMode: RenderMode.Prerender },
];
