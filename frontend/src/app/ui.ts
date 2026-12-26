import { Component, ElementRef, Injectable, effect, inject, input, signal, viewChild } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { environment } from '../environments/environment';
import { BRAND, Scene } from './brand';
import { challengeIcs } from './logic';

/** Shows the licensed photo when configured, otherwise original line art. */
@Component({
  selector: 'app-art',
  host: { class: 'art' },
  template: `
    @if (photo()) {
      <img [src]="photo()" [alt]="alt()" [attr.srcset]="small() ? small() + ' 640w, ' + photo() + ' 1122w' : null"
           [attr.sizes]="small() ? '(min-width: 900px) 55vw, 100vw' : null"
           [attr.fetchpriority]="eager() ? 'high' : 'auto'"
           [attr.loading]="eager() ? 'eager' : 'lazy'" />
    } @else {
      <svg viewBox="0 0 400 500" preserveAspectRatio="xMidYMax slice" aria-hidden="true">
        <rect width="400" height="500" fill="var(--sand)" />
        <path d="M60 410V210a140 140 0 0 1 280 0v200Z" fill="var(--ivory)" />
        <circle cx="200" cy="190" r="72" fill="#e3b992" opacity=".55" />
        <path d="M200 70v340M60 232h280" stroke="var(--sand)" stroke-width="5" />
        <path d="M0 0h58C40 140 72 280 34 412H0Z" fill="#fff" opacity=".6" />
        <rect y="410" width="400" height="90" fill="#d9c2a0" />
        <path d="M0 438h400M0 470h400M90 410v28M250 438v32M160 470v30" stroke="#c6aa83" stroke-width="1.5" />
        <g opacity=".8"><g transform="translate(354 378) scale(0.62)" fill="#8fa389"><path d="M0 0C-60 -20 -78 -70 -70 -105C-28 -92 -2 -50 0 0Z" /><path d="M0 -10C55 -30 80 -80 74 -118C30 -102 4 -62 0 -10Z" /><path d="M0 -30C-30 -80 -20 -135 6 -165C32 -128 28 -76 0 -30Z" opacity=".85" /></g><path d="M324 372h60l-9 48h-42Z" fill="#b87556" /></g>
        @switch (scene()) {
            @case ('sit') { <svg:g transform="translate(0 16)"><ellipse cx="200" cy="420" rx="125" ry="13" fill="#b87556" opacity=".55" /><path d="M96 406C108 372 160 362 200 372C240 362 292 372 304 406C282 432 232 418 200 408C168 418 118 432 96 406Z" fill="#3f574b" /><path d="M174 283Q200 268 226 283L218 340L224 382Q200 392 176 382L182 340Z" fill="#6f866c" /><path d="M176 290Q156 330 164 344Q150 368 132 378" fill="none" stroke="#b98062" stroke-width="13" stroke-linecap="round" stroke-linejoin="round" /><path d="M224 290Q244 330 236 344Q250 368 268 378" fill="none" stroke="#b98062" stroke-width="13" stroke-linecap="round" stroke-linejoin="round" /><path d="M193 254h14v22h-14Z" fill="#a96f52" /><circle cx="200" cy="240" r="22" fill="#b98062" /><circle cx="203" cy="213" r="12" fill="#2f2320" /><path d="M177 244C172 210 228 208 223 244C214 228 194 232 177 244Z" fill="#2f2320" /></svg:g> }
            @case ('breathe') { <svg:g transform="translate(0 16)"><g fill="none" stroke="#b59a70"><circle cx="200" cy="300" r="105" opacity=".55" /><circle cx="200" cy="300" r="140" opacity=".3" /></g><ellipse cx="200" cy="420" rx="125" ry="13" fill="#b87556" opacity=".55" /><path d="M96 406C108 372 160 362 200 372C240 362 292 372 304 406C282 432 232 418 200 408C168 418 118 432 96 406Z" fill="#3f574b" /><path d="M174 283Q200 268 226 283L218 340L224 382Q200 392 176 382L182 340Z" fill="#6f866c" /><path d="M176 290Q150 345 196 318" fill="none" stroke="#b98062" stroke-width="13" stroke-linecap="round" stroke-linejoin="round" /><path d="M224 290Q250 355 204 338" fill="none" stroke="#b98062" stroke-width="13" stroke-linecap="round" stroke-linejoin="round" /><path d="M193 254h14v22h-14Z" fill="#a96f52" /><circle cx="200" cy="240" r="22" fill="#b98062" /><circle cx="203" cy="213" r="12" fill="#2f2320" /><path d="M177 244C172 210 228 208 223 244C214 228 194 232 177 244Z" fill="#2f2320" /></svg:g> }
            @case ('stretch') { <svg:g><rect x="55" y="410" width="290" height="14" rx="7" fill="#b87556" opacity=".55" /><path d="M188 335L140 396L76 402" fill="none" stroke="#3f574b" stroke-width="30" stroke-linecap="round" stroke-linejoin="round" /><path d="M194 335L264 346L266 402" fill="none" stroke="#3f574b" stroke-width="32" stroke-linecap="round" stroke-linejoin="round" /><path d="M194 332Q192 300 201 268" fill="none" stroke="#6f866c" stroke-width="40" stroke-linecap="round" stroke-linejoin="round" /><path d="M188 270Q160 222 184 168" fill="none" stroke="#b98062" stroke-width="13" stroke-linecap="round" stroke-linejoin="round" /><path d="M214 270Q240 222 218 168" fill="none" stroke="#b98062" stroke-width="13" stroke-linecap="round" stroke-linejoin="round" /><path d="M196 244h14v22h-14Z" fill="#a96f52" /><circle cx="203" cy="230" r="22" fill="#b98062" /><circle cx="206" cy="203" r="12" fill="#2f2320" /><path d="M180 234C175 200 231 198 226 234C217 218 197 222 180 234Z" fill="#2f2320" /></svg:g> }
            @case ('pair') { <svg:g><rect x="55" y="410" width="290" height="14" rx="7" fill="#b87556" opacity=".55" /><path d="M270 312L262 402" fill="none" stroke="#d3bb98" stroke-width="24" stroke-linecap="round" stroke-linejoin="round" /><path d="M284 312L302 402" fill="none" stroke="#d3bb98" stroke-width="24" stroke-linecap="round" stroke-linejoin="round" /><path d="M276 312L272 250" fill="none" stroke="#b87556" stroke-width="38" stroke-linecap="round" stroke-linejoin="round" /><path d="M262 254Q228 292 180 300" fill="none" stroke="#b98062" stroke-width="12" stroke-linecap="round" stroke-linejoin="round" /><path d="M265 226h14v22h-14Z" fill="#a96f52" /><circle cx="272" cy="212" r="22" fill="#b98062" /><circle cx="275" cy="185" r="12" fill="#2f2320" /><path d="M249 216C244 182 300 180 295 216C286 200 266 204 249 216Z" fill="#2f2320" /><path d="M84 408C96 376 140 378 160 384C184 376 218 384 222 408C190 424 120 424 84 408Z" fill="#3f574b" /><path d="M152 384L156 316" fill="none" stroke="#6f866c" stroke-width="36" stroke-linecap="round" stroke-linejoin="round" /><path d="M146 320Q126 356 112 384" fill="none" stroke="#b98062" stroke-width="12" stroke-linecap="round" stroke-linejoin="round" /><path d="M166 320Q190 356 204 384" fill="none" stroke="#b98062" stroke-width="12" stroke-linecap="round" stroke-linejoin="round" /><path d="M149 292h14v22h-14Z" fill="#a96f52" /><circle cx="156" cy="278" r="22" fill="#b98062" /><circle cx="159" cy="251" r="12" fill="#2f2320" /><path d="M133 282C128 248 184 246 179 282C170 266 150 270 133 282Z" fill="#2f2320" /></svg:g> }
            @case ('leaf') { <svg:g><g transform="translate(200 375) scale(1.35)" fill="#6f866c"><path d="M0 0C-60 -20 -78 -70 -70 -105C-28 -92 -2 -50 0 0Z" /><path d="M0 -10C55 -30 80 -80 74 -118C30 -102 4 -62 0 -10Z" /><path d="M0 -30C-30 -80 -20 -135 6 -165C32 -128 28 -76 0 -30Z" opacity=".85" /></g><path d="M170 372h60l-9 48h-42Z" fill="#b87556" /></svg:g> }
            @default { <svg:g><g stroke="#b59a70" stroke-width="3" stroke-linecap="round"><path d="M200 92v-22M270 120l15-16M130 120l-15-16" /></g><rect x="112" y="388" width="150" height="34" rx="17" fill="#6f866c" /><circle cx="262" cy="405" r="17" fill="#3f574b" /><circle cx="262" cy="405" r="7" fill="#6f866c" /><path d="M286 382h36v26a14 14 0 0 1-14 14h-8a14 14 0 0 1-14-14Z" fill="#b87556" /><path d="M298 370q-8-12 2-22M312 370q-8-12 2-22" fill="none" stroke="#b59a70" stroke-width="2.5" /><g transform="translate(105 375) scale(0.55)" fill="#6f866c"><path d="M0 0C-60 -20 -78 -70 -70 -105C-28 -92 -2 -50 0 0Z" /><path d="M0 -10C55 -30 80 -80 74 -118C30 -102 4 -62 0 -10Z" /><path d="M0 -30C-30 -80 -20 -135 6 -165C32 -128 28 -76 0 -30Z" opacity=".85" /></g><path d="M75 372h60l-9 48h-42Z" fill="#b87556" /></svg:g> }
        }
      </svg>
    }
  `,
})
export class Art {
  scene = input<Scene>('sit');
  photo = input('');
  small = input('');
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
          <p class="eyebrow">{{ live ? 'Request received' : 'Saved on this device' }}</p>
          <h2 id="sheet-title">Thank you, <em>{{ done() }}</em>.</h2>
          @if (live) {
            <p>Your details are saved. If this number was already registered, your earlier choice stays. If you provided an email, check your inbox for updates.</p>
          } @else {
            <p>This is a demonstration: nothing was sent and no seat was booked on a server.</p>
          }
          @if (isChallenge()) {
            <p>{{ brand.challenge.startLabel }} · {{ batchLabel() }} · {{ brand.challenge.minutes }} minutes</p>
            <button type="button" class="btn" (click)="calendar()">Add to calendar</button>
          }
        } @else {
          <p class="eyebrow">{{ live ? 'Registration' : 'Demo registration' }}</p>
          <h2 id="sheet-title">{{ reg.offer() }}</h2>
          <form [formGroup]="form" (ngSubmit)="submit()" novalidate>
            <label>Full name<input formControlName="name" autocomplete="name" [attr.aria-invalid]="bad('name')" /></label>
            @if (bad('name')) { <small role="alert">Please enter your name.</small> }
            <label>Mobile with country code<input formControlName="phone" type="tel" autocomplete="tel" placeholder="+91 98765 43210" [attr.aria-invalid]="bad('phone')" /></label>
            @if (bad('phone')) { <small role="alert">Start with + and your country code, for example +91.</small> }
            <label>Email (optional)<input formControlName="email" type="email" autocomplete="email" [attr.aria-invalid]="bad('email')" /></label>
            @if (bad('email')) { <small role="alert">That email address looks incomplete.</small> }
            @if (isChallenge()) {
              <label>Preferred batch
                <select formControlName="batch">
                  @for (b of brand.challenge.batches; track b.id) { <option [value]="b.id">{{ b.label }}</option> }
                </select>
              </label>
            }
            <label class="check"><input type="checkbox" formControlName="consent" /> I agree to be contacted about this registration.</label>
            @if(challengeReminder() && form.controls.email.value){
              <label class="check"><input type="checkbox" formControlName="followup"> {{isChallenge()?'Email me once after the challenge about continuing with a paid class or membership.':'Email me once in 24 hours about my programme enquiry.'}}</label>
            }
            @if (bad('consent')) { <small role="alert">We need your consent to register you.</small> }
            @if (error()) { <small role="alert">{{ error() }}</small> }
            <button class="btn" type="submit" [disabled]="busy()">{{ busy() ? 'Saving…' : 'Reserve my spot' }}</button>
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
  protected readonly busy = signal(false);
  protected readonly error = signal('');
  protected readonly live = environment.live;
  challengeReminder=signal(false);
  protected form = inject(FormBuilder).nonNullable.group({
    name: ['', [Validators.required, Validators.pattern(/.*\S.*/)]],
    phone: ['', [Validators.required, Validators.pattern(/^\+[1-9][\d ]{7,16}$/)]],
    followup:[false],email: ['', Validators.email],
    batch: ['am'],
    consent: [false, Validators.requiredTrue],
  });

  constructor() {
    effect(() => {
      const el = this.dlg().nativeElement;
      if (typeof el.showModal !== 'function') return; // server render
      if (this.reg.offer() && !el.open) {
        this.form.controls.followup.reset(false);
        this.challengeReminder.set(false);
        const key=this.isChallenge()?'challenge':'interest';
        if(this.live)void fetch('/api/followups',{cache:'no-store'})
          .then(async r=>r.ok && (await r.json())[key]===true)
          .then(enabled=>this.challengeReminder.set(enabled)).catch(()=>this.challengeReminder.set(false));
        this.done.set(''); this.error.set(''); el.showModal();
      }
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
  protected async submit() {
    this.form.markAllAsTouched();
    if (this.form.invalid || this.busy()) return;
    const v = this.form.getRawValue();
    const offer = this.reg.offer()!;
    this.error.set('');
    if (environment.live) {
      this.busy.set(true);
      try {
        let tags:{source?:string;campaign?:string}={};
        try{tags=JSON.parse(sessionStorage.getItem('campaign')||'{}')??{};}catch{}
        const res = await fetch('/api/registrations', {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ ...v,source:tags.source,campaign:tags.campaign, offer, kind: this.isChallenge() ? 'challenge' : 'interest' }),
        });
        if (!res.ok) {
          this.error.set(
            res.status === 409 ? 'That batch is full. Please choose the other one.'
              : res.status === 429 ? 'Too many attempts. Please wait a minute.'
              : 'We could not save your request. Please check your details and try again.',
          );
          return;
        }
      } catch {
        this.error.set('No connection. Your details are still here, so please try again.');
        return;
      } finally {
        this.busy.set(false);
      }
    } else {
      try {
        // Demo mode keeps no phone or email.
        localStorage.setItem('demo-registration', JSON.stringify({ offer, batch: v.batch }));
      } catch { /* storage blocked in some in-app browsers */ }
    }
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
