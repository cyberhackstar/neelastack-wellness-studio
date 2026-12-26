import {licence,preview} from './identity';
import {hindi,night,preferences,tr} from './preferences';
import { afterNextRender, Component, inject, signal } from '@angular/core';
import { NavigationEnd, Router, RouterLink, RouterOutlet } from '@angular/router';
import { BRAND, PROGRAMMES } from './brand';
import { Registration, Sheet } from './ui';

@Component({
  selector: 'app-root',
  imports: [RouterOutlet, RouterLink, Sheet],
  templateUrl: './app.html',
})
export class App {
  licence=licence;
  protected readonly brand = BRAND;
  protected readonly programmes = PROGRAMMES;
  protected readonly reg = inject(Registration);
  protected readonly menu = signal(false);
  protected readonly bare = signal(false);
  protected readonly nav = [
    ['My Story', 'story'], ['Programmes', 'programmes'], ['Live Classes', 'classes'],
    ['Membership', 'membership'], ['Testimonials', 'stories'],
  ];
  tr=tr; night=night;
  labels=['मेरी कहानी','कार्यक्रम','लाइव कक्षाएँ','सदस्यता','अनुभव'];
  language(){hindi.update(v=>!v);preferences();}
  theme(){night.update(v=>!v);preferences();}
  constructor() {
    afterNextRender(()=>{if(!preview.active)preferences(true);});
    inject(Router).events.subscribe((e) => {
      if (e instanceof NavigationEnd) {
        if(typeof document!=='undefined') queueMicrotask(()=>{document.title=BRAND.fullName+' · '+BRAND.instructor;});
        this.menu.set(false);
        this.reg.close();
        this.bare.set(/^\/(link-in-bio|admin)/.test(e.urlAfterRedirects));
      }
    });
  }
}
