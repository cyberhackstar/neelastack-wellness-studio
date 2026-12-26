import { Component, afterNextRender, inject, input, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { environment } from '../environments/environment';
import { ApiError, Order, Product, api } from './api';
import { BRAND, inr } from './brand';

export interface Result { razorpay_order_id: string; razorpay_payment_id: string; razorpay_signature: string }
type Checkout = new (options: Record<string, unknown>) => { open(): void };

export function loadCheckout(): Promise<Checkout> {
  const w = window as unknown as { Razorpay?: Checkout };
  if (w.Razorpay) return Promise.resolve(w.Razorpay);
  return new Promise((resolve, reject) => {
    const script = document.createElement('script');
    script.src = 'https://checkout.razorpay.com/v1/checkout.js';
    script.onload = () => (w.Razorpay ? resolve(w.Razorpay) : reject(new Error('checkout')));
    script.onerror = () => { script.remove(); reject(new Error('checkout')); };
    document.head.append(script);
  });
}

/** Buy button for programmes that the server says can be paid for online. */
@Component({
  selector: 'app-pay',
  imports: [ReactiveFormsModule],
  template: `
    @if (product(); as p) {
      <div class="pay">
        @if (state() === 'paid') {
          <p role="status"><strong>{{ live ? 'Payment received.' : 'Demonstration complete.' }}</strong>
            {{ live ? 'Sign in to your student space with this email to see your purchase.' : 'No money was taken and nothing was saved.' }}</p>
        } @else if (state() === 'pending') {
          <p role="status"><strong>Payment is being confirmed.</strong> Please do not pay again. We will update your order once the bank confirms.</p>
        } @else if (!open()) {
          <button class="btn" (click)="open.set(true)">{{ live ? 'Buy for ' + inr((quoted() ?? p.price) / 100) : 'Try demo checkout' }}</button>
        } @else {
          <form [formGroup]="form" (ngSubmit)="pay()" novalidate>
            <label>Full name<input formControlName="name" autocomplete="name" /></label>
            <label>Mobile with country code<input formControlName="phone" type="tel" autocomplete="tel" placeholder="+91 98765 43210" /></label>
            <label>Email for student access<input formControlName="email" type="email" autocomplete="email" /></label>
            @if(live && slug()==='personal-coaching'){
              <label>Private class credits<select formControlName="units" (change)="quoted.set(null)">
                @for(n of [1,5,10,20];track n){<option [ngValue]="n">{{n}} · {{inr(n*p.price/100)}}</option>}
              </select></label>
              <p>Each accepted paid invitation uses one credit. Use your student sign-in email. Cancel before class to return the credit. A refund disables remaining credits on the pack.</p>
            }
            @if(live){<label>Discount code (optional)<input formControlName="coupon" maxlength="20" (input)="quoted.set(null)"></label>
              @if(form.controls.coupon.value.trim()){
                <button type="button" class="link" (click)="apply()" [disabled]="busy()">Apply discount</button>
                @if(quoted()!==null){<p>Revised price ₹{{(quoted()!/100).toFixed(2)}}</p>}
              }}
            @if(reminder()){
              <label class="check"><input type="checkbox" formControlName="followup"> Email me one reminder if checkout is unfinished after two hours.</label>
            }
            <label class="check"><input type="checkbox" formControlName="consent" /> I agree to be contacted about this purchase and accept the refund policy.</label>
            @if (error()) { <p class="error" role="alert">{{ error() }}</p> }
            <button class="btn" type="submit" [disabled]="busy()">{{ busy() ? 'Please wait…' : live ? 'Pay ₹' + (((quoted() ?? p.price*form.controls.units.value)/100).toFixed(2)) : 'Simulate payment' }}</button>
          </form>
        }
      </div>
    }
  `,
})
export class Pay {
  slug = input.required<string>();
  protected readonly live = environment.live;
  protected readonly inr = inr;
  protected readonly product = signal<Product | null>(null);
  protected readonly open = signal(false);
  protected readonly busy = signal(false);
  protected readonly error = signal('');
  reminder=signal(false);
  protected readonly state = signal<'' | 'paid' | 'pending'>('');
  protected form = inject(FormBuilder).nonNullable.group({
    name: ['', [Validators.required, Validators.pattern(/.*\S.*/)]],
    phone: ['', [Validators.required, Validators.pattern(/^\+[1-9][\d ]{7,16}$/)]],
    email: ['', [Validators.required, Validators.email]],
    followup:[false],units:[1],coupon:[''],
    consent: [false, Validators.requiredTrue],
  });

  constructor() {
    afterNextRender(async () => {
      try {
        if(this.live)void api<{recovery:boolean}>('GET','/api/followups').then(o=>this.reminder.set(o.recovery)).catch(()=>{});
        const all = await api<Product[]>('GET', '/api/products');
        this.product.set(all.find((p) => p.slug === this.slug()) ?? null);
        const coupon=new URLSearchParams(location.search).get('coupon');
        if(this.live && coupon && /^[A-Z0-9]{3,20}$/.test(coupon) && this.product()){
          this.form.controls.coupon.setValue(coupon);
          await this.apply();
        }
      } catch { /* The enquiry button on the page still works. */ }
    });
  }

  quoted=signal<number|null>(null);
  async apply(){
    const coupon=this.form.controls.coupon.value.trim().toUpperCase();
    this.busy.set(true);this.error.set('');this.quoted.set(null);
    try{
      const units=this.form.controls.units.value;
      const quote=await api<{amount:number}>('POST','/api/payments/quote',{slug:this.slug(),coupon,units});
      if(this.form.controls.units.value!==units)return;
      if(this.form.controls.units.value===units && this.form.controls.coupon.value.trim().toUpperCase()===coupon)this.quoted.set(quote.amount);
    }catch{this.error.set('Code unavailable or expired.');}finally{this.busy.set(false);}
  }
  protected async pay() {
    if (this.busy()) return;
    if (this.form.invalid) return this.error.set('Enter your name, mobile with country code (+91…), a valid email, and tick the box.');
    this.busy.set(true);
    this.error.set('');
    try {
      const details = this.form.getRawValue();
      const coupon=details.coupon.trim().toUpperCase();
      if(coupon && !this.quoted()){
        this.busy.set(false);return this.error.set('Apply the discount before paying.');
      }
      let attribution={};
      try{attribution=JSON.parse(sessionStorage.getItem('campaign')||'{}');}catch{}
      const order = await api<Order>('POST', '/api/payments/order', { ...attribution,...details,coupon,expected:this.quoted()??this.product()!.price*details.units, slug: this.slug() });
      if (!this.live) return this.state.set('paid');
      const Razorpay = await loadCheckout();
      new Razorpay({
        key: order.keyId, order_id: order.orderId, amount: order.amount, currency: 'INR',
        name: BRAND.fullName, description: this.product()!.name,
        prefill: { name: details.name, contact: details.phone, email: details.email },
        theme: { color: '#263f35' },
        handler: (r: Result) => void this.confirm(r),
        modal: { ondismiss: () => {
          this.busy.set(false);
          this.error.set('Checkout closed. Payment has not been confirmed here. If debited, check your student space before retrying.');
        } },
      }).open();
      return;
    } catch (e) {
      this.error.set(e instanceof ApiError && e.status === 429 ? 'Too many attempts. Please wait a minute.' : 'Checkout could not start. Refresh and check the current price and discount.');
    }
    this.busy.set(false);
  }

  private async confirm(r: Result) {
    try {
      const res = await api<{ status: 'paid' | 'pending' }>('POST', '/api/payments/verify', {
        orderId: r.razorpay_order_id, paymentId: r.razorpay_payment_id, signature: r.razorpay_signature,
      });
      this.state.set(res.status);
    } catch {
      // Money may have moved; the webhook is the fallback, so never invite a second payment.
      this.state.set('pending');
    }
    this.busy.set(false);
  }
}
