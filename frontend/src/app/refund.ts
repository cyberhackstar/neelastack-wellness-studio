import { Component, computed, input, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ApiError, Purchase, api } from './api';

export function paise(raw:string) {
  const value=raw.trim();
  if(!/^\d{1,8}(?:\.\d{1,2})?$/.test(value)) return 0;
  const [rupees,fraction='']=value.split('.');
  return Number(rupees)*100+Number(fraction.padEnd(2,'0'));
}

@Component({
  selector:'app-refund',
  imports:[FormsModule],
  styles:[`
    :host {display:block; overflow-wrap:anywhere; margin-top:.75rem;}
    fieldset {display:grid; gap:.65rem; padding:1rem; border:1px solid var(--sand); min-width:0;}
    label {display:grid; gap:.35rem;}
    input {width:100%; min-width:0; border-bottom:1px solid var(--forest); padding:.6rem;}
    .links {display:flex; flex-wrap:wrap; gap:1rem; margin:.75rem 0;}
    .warn {color:var(--terra-ink); font-weight:500;}
  `],
  template:`
    @let o=order();
    @if(o.refundState){
      <p>Last request · {{ money(o.requestAmount || 0) }} · {{ o.refundState }}</p>
      <small>{{ o.refundId || o.receipt }}</small>
    }
    @if(o.checkFailed){<p class="warn">Last check failed. Verify in Razorpay before making changes.</p>}
    @else if(o.checkedAt){<small>Checked {{ time(o.checkedAt) }}</small>}
    @if(held()){<p class="warn">Refund awaiting confirmation. Check its status before taking any further action.</p>}
    <div class="links">
      <button class="link" [disabled]="busy()" (click)="check()">Check Razorpay</button>
      @if(eligible() && !editing()){
        <button class="link" [disabled]="busy()" (click)="begin()">Refund payment</button>
      }
    </div>
    <p role="status">{{ message() }}</p>
    @if(editing() && eligible()){
      <fieldset [disabled]="busy()">
        <legend>Available · {{ money(left()) }}</legend>
        @if(review(); as r){
          <strong>Return {{ money(r.amount) }} to {{ o.name }}?</strong>
          <p>{{ o.orderId }} · {{ o.paymentId }}</p>
          <p>{{ r.reason }}</p>
          <p>{{ r.amount===left()?'This will remove access from this purchase once processed.':'Access will remain active.' }} This action cannot be undone.</p>
          <button class="btn small" (click)="submit()">Confirm refund of {{ money(r.amount) }}</button>
        } @else {
          <label>Amount in rupees<input type="text" inputmode="decimal" [(ngModel)]="amount" /></label>
          <label>Internal reason<input maxlength="180" [(ngModel)]="reason" /></label>
          <button class="btn small" (click)="prepare()">Review refund</button>
        }
        <button class="link" (click)="editing.set(false)">Cancel</button>
      </fieldset>
    }
  `
})
export class Refund {
  order=input.required<Purchase>();
  changed=output<void>();
  busy=signal(false);
  editing=signal(false);
  message=signal('');
  review=signal<{amount:number;expectedRefunded:number;reason:string;requestId:string}|null>(null);
  amount='';
  reason='';
  left=computed(()=>this.order().amount-(this.order().refunded??0));
  held=computed(()=>['unknown','pending'].includes(this.order().refundState??''));
  eligible=computed(()=>this.order().canRefund && this.order().paymentId && this.left()>=100 &&
    !this.order().checkFailed && !this.held() && ['paid','partial'].includes(this.order().status));
  money=(n:number)=>(n/100).toLocaleString('en-IN',{style:'currency',currency:'INR'});
  time=(s:string)=>new Date(s).toLocaleString('en-IN');
  begin(){
    this.message.set(''); this.amount=(this.left()/100).toFixed(2); this.reason='';
    this.review.set(null); this.editing.set(true);
  }
  prepare(){
    const amount=paise(this.amount);
    if(amount<100 || amount>this.left() || !this.reason.trim())
      return this.message.set('Enter at least ₹1 within the available balance and provide a reason.');
    if(!window.isSecureContext) return this.message.set('Use HTTPS to submit refunds.');
    this.review.set({amount,reason:this.reason.trim(),expectedRefunded:this.order().refunded??0,requestId:crypto.randomUUID()});
    this.message.set('');
  }
  async check(){ await this.call('check'); }
  async submit(){
    if(!this.review() || !this.eligible()) return;
    await this.call('refund');
  }
  private async call(action:'check'|'refund'){
    if(this.busy()) return;
    this.busy.set(true); this.message.set('Checking with Razorpay…');
    try{
      await api('POST','/api/admin/orders/'+this.order().orderId+'/'+action,action==='refund'?this.review():undefined);
      this.message.set(action==='check'?'Check complete.':'Request submitted. See the latest status above.');
    }catch(e){
      this.message.set(e instanceof ApiError && e.status===409?'Balance changed or another request is in progress. Check the latest status.':
        action==='refund'?'Outcome unconfirmed. Check Razorpay before taking further action.':'Check failed. Verify the order in Razorpay.');
    }finally{
      this.editing.set(false); this.busy.set(false); this.changed.emit();
    }
  }
}
