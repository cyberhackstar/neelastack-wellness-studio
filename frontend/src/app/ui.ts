import { Component, ElementRef, Injectable, effect, inject, input, signal, viewChild } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { BRAND, Scene } from './brand';
import { challengeIcs } from './logic';

/** Shows the licensed photo when configured, otherwise original line art. */
@Component({
  selector: 'app-art',
  host: { class: 'art' },
  template: `
    @if (photo()) {
      <img [src]="photo()" [alt]="alt()" width="1200" height="1500" [attr.loading]="eager() ? 'eager' : 'lazy'" />
    } @else {
      <svg viewBox="0 0 400 500" preserveAspectRatio="xMidYMax slice" aria-hidden="true">
        <rect width="400" height="500" fill="var(--sand)" />
        <path d="M60 500V210a140 140 0 0 1 280 0v290Z" fill="var(--ivory)" />
        <circle cx="200" cy="190" r="62" fill="var(--gold)" opacity=".45" />
        <rect y="410" width="400" height="90" fill="var(--sage)" />
        <g fill="none" stroke="var(--forest)" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round">
          @switch (scene()) {
            @case ('sit') {
              <circle cx="200" cy="245" r="23" />
              <path d="M200 268v92M200 290c-30 8-38 45-58 82M200 290c30 8 38 45 58 82M200 360c-45 2-95 25-92 48 25 12 68-4 92-22 24 18 67 34 92 22 3-23-47-46-92-48" />
            }
            @case ('stretch') {
              <circle cx="248" cy="275" r="21" />
              <path d="M235 293c-25 18-52 35-62 62l-62 52M173 355c28 4 45 20 55 52h62M235 298c-8-45-4-85 22-118M235 300c22 26 40 62 48 105" />
            }
            @case ('pair') {
              <circle cx="145" cy="265" r="20" /><circle cx="262" cy="235" r="22" />
              <path d="M145 285v80c-30 5-55 22-50 40h105l-55-40M262 257v95l-28 55M262 352l34 55M262 285c-35 5-62 20-90 30" />
            }
            @case ('breathe') {
              <circle cx="200" cy="300" r="34" /><circle cx="200" cy="300" r="66" opacity=".55" /><circle cx="200" cy="300" r="102" opacity=".25" />
            }
            @case ('leaf') {
              <path d="M200 420C195 340 205 270 235 205M208 345c-55 4-80-25-84-65 48-2 80 22 84 65M214 295c45 0 70-30 72-70-45 2-70 28-72 70M224 240c-30-15-36-45-26-75 28 18 36 45 26 75" />
            }
            @default {
              <path d="M90 360h220M125 360a75 75 0 0 1 150 0M200 250v-30M135 280l-22-20M265 280l22-20M130 385h140M160 405h80" />
            }
          }
          <path d="M28 420c4-60 14-95 34-130M40 362c-20-4-28-18-28-32 18 0 30 12 28 32M48 330c18 0 30-12 30-30-20 0-30 12-30 30" opacity=".7" />
        </g>
      </svg>
    }
  `,
})
export class Art {
  scene = input<Scene>('sit');
  photo = input('');
  alt = input('');
  eager = input(false);
}

@Injectable({ providedIn: 'root' })
export class Registration {
  /** null = closed; otherwise what the visitor is registering for. */
  readonly offer = signal<string | null>(null);
  open(offer: string) { this.offer.set(offer); }
  close() { this.offer.set(null); }
}

@Component({
  selector: 'app-sheet',
  imports: [ReactiveFormsModule],
  template: `
    <dialog #dlg class="sheet" (close)="reg.close()" (click)="backdrop($event)" aria-labelledby="sheet-title">
      <div class="sheet-body">
        <button type="button" class="close" (click)="reg.close()" aria-label="Close">×</button>
        @if (done()) {
          <p class="eyebrow">Saved on this device</p>
          <h2 id="sheet-title">Thank you, <em>{{ done() }}</em>.</h2>
          <p>This is a demonstration: nothing was sent and no seat was booked on a server.</p>
          @if (isChallenge()) {
            <p>{{ brand.challenge.startLabel }} · {{ batchLabel() }} · {{ brand.challenge.minutes }} minutes</p>
            <button type="button" class="btn" (click)="calendar()">Add to calendar</button>
          }
        } @else {
          <p class="eyebrow">Demo registration</p>
          <h2 id="sheet-title">{{ reg.offer() }}</h2>
          <form [formGroup]="form" (ngSubmit)="submit()" novalidate>
            <label>Full name<input formControlName="name" autocomplete="name" [attr.aria-invalid]="bad('name')" /></label>
            @if (bad('name')) { <small role="alert">Please enter your name.</small> }
            <label>Mobile with country code<input formControlName="phone" type="tel" autocomplete="tel" placeholder="+91 98765 43210" [attr.aria-invalid]="bad('phone')" /></label>
            @if (bad('phone')) { <small role="alert">Start with + and your country code, for example +91.</small> }
            <label>Email (optional)<input formControlName="email" type="email" autocomplete="email" [attr.aria-invalid]="bad('email')" /></label>
            @if (bad('email')) { <small role="alert">That email address looks incomplete.</small> }
            <label>Preferred batch
              <select formControlName="batch">
                @for (b of brand.challenge.batches; track b.id) { <option [value]="b.id">{{ b.label }}</option> }
              </select>
            </label>
            <label class="check"><input type="checkbox" formControlName="consent" /> I agree to be contacted about this registration.</label>
            @if (bad('consent')) { <small role="alert">We need your consent to register you.</small> }
            <button class="btn" type="submit">Reserve my spot</button>
          </form>
        }
      </div>
    </dialog>
  `,
})
export class Sheet {
  protected readonly brand = BRAND;
  protected readonly reg = inject(Registration);
  private dlg = viewChild.required<ElementRef<HTMLDialogElement>>('dlg');
  protected readonly done = signal('');
  protected form = inject(FormBuilder).nonNullable.group({
    name: ['', [Validators.required, Validators.pattern(/.*\S.*/)]],
    phone: ['', [Validators.required, Validators.pattern(/^\+[1-9][\d ]{7,16}$/)]],
    email: ['', Validators.email],
    batch: ['am'],
    consent: [false, Validators.requiredTrue],
  });

  constructor() {
    effect(() => {
      const el = this.dlg().nativeElement;
      if (typeof el.showModal !== 'function') return; // server render
      if (this.reg.offer() && !el.open) { this.done.set(''); el.showModal(); }
      else if (!this.reg.offer() && el.open) el.close();
    });
  }
  protected isChallenge() { return /challenge/i.test(this.reg.offer() ?? ''); }
  protected bad(n: keyof typeof this.form.controls) {
    const c = this.form.controls[n];
    return c.touched && c.invalid;
  }
  protected backdrop(e: MouseEvent) { if (e.target === this.dlg().nativeElement) this.reg.close(); }
  private batch() { return BRAND.challenge.batches.find((b) => b.id === this.form.controls.batch.value)!; }
  protected batchLabel() { return this.batch().label; }
  protected submit() {
    this.form.markAllAsTouched();
    if (this.form.invalid) return;
    const v = this.form.getRawValue();
    try {
      // Demo mode keeps no phone or email.
      localStorage.setItem('demo-registration', JSON.stringify({ offer: this.reg.offer(), batch: v.batch }));
    } catch { /* storage blocked in some in-app browsers */ }
    this.done.set(v.name.trim().split(' ')[0]);
  }
  protected calendar() {
    const b = this.batch();
    const ics = challengeIcs(BRAND.challenge.start, b.hour, b.minute ?? 0, BRAND.challenge.minutes, '14-Day Yoga Challenge');
    const a = document.createElement('a');
    a.href = 'data:text/calendar;charset=utf-8,' + encodeURIComponent(ics);
    a.download = 'yoga-challenge.ics';
    a.click();
  }
}
