import { Block, blocks, content, defaults } from './practice';
import { Component, afterNextRender, signal, computed, inject, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { environment } from '../environments/environment';
import { BRAND, FAQS, PROGRAMMES, inr } from './brand';
import { Pay } from './pay';
import { Art, Registration } from './ui';

@Component({
  selector: 'app-programme',
  imports: [RouterLink, Art, Pay],
  template: `
    @if (p(); as p) {
      <article class="wrap detail">
        <app-art [scene]="p.art" [photo]="p.photo ?? ''" [alt]="p.name" [eager]="true" />
        <div>
          <p class="eyebrow">{{ p.format }} · {{ p.level }}</p>
          <h1>{{ p.name }}</h1>
          <p class="lead">{{ p.short }}</p>
          <p class="price">{{ inr(p.price) }}<small>{{ p.unit }}</small></p>
          @for (s of [p.slug]; track s) { <app-pay [slug]="s" /> }
          <button class="link" (click)="reg.open(p.name)">Ask about this programme</button>
          <dl>
            <dt>Duration</dt><dd>{{ p.duration }}</dd>
            <dt>Schedule</dt><dd>{{ p.schedule }}</dd>
            <dt>Language</dt><dd>{{ p.language }}</dd>
            <dt>Instructor</dt><dd>{{ brand.instructor }}</dd>
            <dt>Suits</dt><dd>{{ p.suits }}</dd>
            <dt>Equipment</dt><dd>{{ p.equipment }}</dd>
          </dl>
          <h2>What you'll learn</h2>
          <ul>@for (x of p.learn; track x) { <li>{{ x }}</li> }</ul>
          <h2>Curriculum</h2>
          <ol>@for (x of p.curriculum; track x) { <li>{{ x }}</li> }</ol>
          <h2>Questions</h2>
          @for (f of faqs; track f[0]) { <details><summary>{{ f[0] }}</summary><p>{{ f[1] }}</p></details> }
          <p class="note">Cancellation and refunds: see the <a routerLink="/legal/refunds">refund policy</a>.</p>
        </div>
      </article>
    } @else {
      <section class="wrap simple"><h1>That practice isn't here.</h1><a class="btn" routerLink="/">Back home</a></section>
    }
  `,
})
export class ProgrammePage {
  slug = input('');
  protected p = computed(() => PROGRAMMES.find((x) => x.slug === this.slug()));
  protected readonly brand = BRAND;
  protected readonly faqs = FAQS.slice(0, 4);
  protected readonly inr = inr;
  protected readonly reg = inject(Registration);
}

@Component({
  selector: 'app-challenge',
  imports: [Art],
  template: `
    <section class="wrap detail campaign">
      <app-art scene="sun" [photo]="brand.photos.challenge" alt="Morning yoga" [eager]="true" />
      <div>
        <p class="eyebrow">Free · Live online</p>
        <h1>14 mornings. <em>A little time for you.</em></h1>
        <p class="lead">Starts {{ brand.challenge.startLabel }}. {{ brand.challenge.minutes }} minutes a day with {{ brand.instructor }}.</p>
        <button class="btn" (click)="reg.open('Free 14-Day Challenge')">Reserve my free spot</button>
        <p>Beginners welcome. Choose 7:00 AM or 6:30 PM IST. Bring a mat or a soft floor space.</p>
      </div>
    </section>
    <div class="sticky"><button class="btn" (click)="reg.open('Free 14-Day Challenge')">Reserve my free spot</button></div>
  `,
})
export class ChallengePage {
  protected readonly brand = BRAND;
  protected readonly reg = inject(Registration);
}

@Component({
  selector: 'app-bio',
  imports: [RouterLink, Art],
  template: `
    <section class="bio">
      <app-art scene="sit" [photo]="brand.photos.portrait" [alt]="brand.instructor" [eager]="true" />
      <h1>{{ brand.instructor }}</h1>
      <p>{{ brand.tagline }}</p>
      @for(c of promotions();track c.tag){
        <section class="bio-offer">
          <small>Through {{c.ends}} · IST</small>
          <h2>{{c.headline}}</h2><p>{{c.caption}}</p>
          @if(c.coupon){<p><strong>{{c.percent}}% off · {{c.coupon}}</strong></p>}
          <a class="btn" [href]="destination(c)">{{c.destination==='challenge'?'Join the free challenge':'View programme'}}</a>
        </section>
      }
      @for(b of links();track b.id){<a class="btn ghost" rel="noreferrer" [href]="b.body">{{ b.heading }}</a>}
      <a class="btn" routerLink="/free-yoga-challenge">Free 14-day challenge</a>
      <a class="btn ghost" routerLink="/" fragment="programmes">Programmes</a>
      <a class="btn ghost" routerLink="/" fragment="classes">Live class schedule</a>
      <a class="btn ghost" routerLink="/programmes/personal-coaching">Private sessions</a>
      <a class="btn ghost" routerLink="/student-login">My student space</a>
      @if(copy().instagram){ <a class="link" [href]="copy().instagram" rel="noreferrer">Instagram</a> }
      @if(copy().youtube){ <a class="link" [href]="copy().youtube" rel="noreferrer">YouTube</a> }
      @if(copy().whatsapp){ <a class="link" [href]="'https://wa.me/'+copy().whatsapp" rel="noreferrer">WhatsApp</a> }
      <a class="btn ghost" routerLink="/">Visit my website</a>
      @if(brand.demo){<p class="note">Demonstration page · AI-generated portrait</p>}
    </section>
  `,
})
export class BioPage {
  promotions=signal<BioPromotion[]>([]);
  destination(c:BioPromotion){
    const params=new URLSearchParams({utm_source:'instagram',utm_campaign:c.tag});
    if(c.coupon)params.set('coupon',c.coupon);
    return (c.destination==='challenge'?'/free-yoga-challenge/':'/programmes/'+c.destination+'/')+'?'+params;
  }
  async loadPromotions(){
    if(!environment.live)return;
    try{
      const response=await fetch('/api/promotions',{cache:'no-store'});
      if(!response.ok)return;
      const tag=new URLSearchParams(location.search).get('utm_campaign');
      const cards:BioPromotion[]=await response.json();
      this.promotions.set(cards.sort((a,b)=>Number(b.tag===tag)-Number(a.tag===tag)));
    }catch{}
  }
  links=signal<Block[]>([]);
  copy=signal(defaults);
  constructor(){afterNextRender(()=>{void this.loadPromotions();void blocks().then(data=>this.links.set(data.filter(b=>b.kind==='link'))).catch(()=>{});void content().then(v=>this.copy.set(v)).catch(()=>{});});}
  protected readonly brand = BRAND;
}

import { identity } from './identity';
const LEGAL: Record<string, [string, string]> = {
  privacy: ['Privacy policy', environment.live
    ? 'When you register or buy, your name, phone number, email and chosen offer are stored so you can be contacted about it. Student access uses emailed login codes. The studio stores reservations, attendance and lesson completion and sends transactional class reminders. Payments are processed by Razorpay; card and bank details are never stored here. This is sample text: publish a full policy, including retention and deletion, before launch.'
    : 'This demo sends no personal data to any server. Only the chosen offer and batch are kept in your browser.'],
  terms: ['Terms and conditions', 'Demonstration site. No services are sold and no contract is formed.'],
  refunds: ['Refund policy', environment.live
    ? 'Sample text: publish your cancellation and refund terms here before accepting payments.'
    : 'No payments are collected. The creator must publish their own cancellation and refund terms before launch.'],
  wellness: ['Wellness disclaimer', 'Classes are for general wellbeing and are not medical advice. Speak to a qualified professional before starting if you have a health concern, and stop if something hurts.'],
};

@Component({
  selector: 'app-legal',
  imports: [RouterLink],
  template: `<section class="wrap simple"><h1>{{ page()[0] }}</h1><p>{{ page()[1] }}</p><a class="btn" routerLink="/">Back home</a></section>`,
})
export class LegalPage {
  slug = input('');
  protected page = computed(() => identity.fields[this.slug()] && LEGAL[this.slug()] ? [LEGAL[this.slug()][0],identity.fields[this.slug()]] : LEGAL[this.slug()] ?? ['Page not found', 'This page does not exist.']);
}



export const LEGAL_SLUGS = Object.keys(LEGAL);

interface BioPromotion {tag:string;headline:string;caption:string;destination:string;coupon:string|null;percent:number;ends:string}
