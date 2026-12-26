import {tr} from './preferences';
import { Block, blocks, content, defaults, listDates, Session, when } from './practice';
import { Component, DestroyRef, afterNextRender, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { environment } from '../environments/environment';
import { ClassSlot, api } from './api';
import { BILLING, BRAND, CLASSES, FAQS, NEEDS, PLANS, PROGRAMMES, STORIES, inr } from './brand';
import { nextClass, recommend } from './logic';
import { Art, Registration } from './ui';

@Component({
  selector: 'app-home',
  imports: [RouterLink, Art],
  templateUrl: './home.html',
})
export class Home {
  tr=tr;
  protected readonly brand = BRAND;
  protected readonly needs = NEEDS;
  protected readonly programmes = PROGRAMMES;
  protected readonly plans = PLANS;
  protected readonly billing = BILLING;
  protected readonly stories = STORIES;
  protected readonly faqs = FAQS;
  protected readonly inr = inr;
  protected readonly days = ['Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat', 'Sun'];
  protected readonly benefits = ['Greater mobility', 'Gentle strength', 'Body awareness', 'Mindful breathing', 'Better balance', 'A daily routine'];
  protected readonly reg = inject(Registration);

  protected readonly need = signal('');
  protected readonly match = computed(() => (this.need() ? recommend(this.need()) : null));
  /** The live site shows only the saved schedule, never the sample one. */
  private readonly classes = signal<ClassSlot[]>(environment.live ? [] : CLASSES);
  protected readonly scheduleNote = signal(environment.live ? 'Loading the schedule…' : 'Sample schedule.');
  protected readonly day = signal(1);
  protected readonly dayClasses = computed(() => this.classes().filter((c) => c.day === this.day()).sort((a, b) => a.time.localeCompare(b.time)));
  protected readonly next = signal<ReturnType<typeof nextClass>>(null);
  protected readonly cycle = signal(BILLING[0]);
  protected readonly story = signal(0);

  /** One-minute breathing pause: 4s in, 6s out, six rounds. */
  protected readonly breath = signal<'' | 'Breathe in' | 'Breathe out' | 'Well done'>('');
  private timer?: ReturnType<typeof setTimeout>;

  copy=signal(defaults);
  editorial=signal<Block[]>([]);
  section(kind:string){return this.editorial().filter(b=>b.kind===kind);}
  dates=signal<Session[]>([]);
  when=when;
  offerings=signal<{plan:string;months:number}[]>([]);
  available(name:string){return this.offerings().some(o=>o.plan===name && o.months===this.cycle().months);}
  datesFailed=signal(false);
  constructor() {
    // Clock-dependent values run in the browser so prerendered HTML never goes stale.
    afterNextRender(() => {
      if(environment.live)void api<{plan:string;months:number}[]>('GET','/api/student/membership/options').then(v=>this.offerings.set(v)).catch(()=>{});
      void this.loadSchedule();
      void blocks().then(data=>this.editorial.set(data)).catch(()=>{});
      void content().then(v=>this.copy.set(v)).catch(()=>{});
      void listDates().then(v=>this.dates.set(v)).catch(()=>this.datesFailed.set(true));
      this.day.set(new Date().getDay() || 7);
    });
    inject(DestroyRef).onDestroy(() => clearTimeout(this.timer));
  }
  private async loadSchedule() {
    try {
      // In the demo this returns the sample data, including any demo studio edits.
      this.classes.set(await api<ClassSlot[]>('GET', '/api/classes'));
      if (environment.live) this.scheduleNote.set('');
      this.next.set(nextClass(new Date(), this.classes()));
    } catch {
      this.scheduleNote.set('The schedule could not be loaded. Please try again shortly.');
    }
  }
  protected price(monthly: number) {
    const c = this.cycle();
    return inr(Math.round(monthly * c.months * (100 - Math.round(c.off*100))/100));
  }
  protected move(step: number) {
    this.story.update((i) => (i + step + STORIES.length) % STORIES.length);
  }
  protected toggleBreath() {
    clearTimeout(this.timer);
    if (this.breath() && this.breath() !== 'Well done') return this.breath.set('');
    const run = (i: number) => {
      if (i === 12) return this.breath.set('Well done');
      this.breath.set(i % 2 ? 'Breathe out' : 'Breathe in');
      this.timer = setTimeout(() => run(i + 1), i % 2 ? 6000 : 4000);
    };
    run(0);
  }
}
