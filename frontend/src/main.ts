import { bootstrapApplication } from '@angular/platform-browser';
import { appConfig } from './app/app.config';
import { App } from './app/app';

import { configure } from './app/identity';
configure().then(()=>bootstrapApplication(App, appConfig)).catch(()=>{
  const root=document.querySelector('app-root');
  if(root) root.textContent='The studio is temporarily unavailable. Please refresh to try again.';
});
