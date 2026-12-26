import {Routine} from './routine';
import {tr} from './preferences';
import {loadCheckout,Result} from './pay';
import { identity } from './identity';
import { Component, afterNextRender, computed, inject, signal, DestroyRef } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { environment } from '../environments/environment';
import { ApiError, api } from './api';
import { BRAND } from './brand';
import { Dashboard, Session, calendar, dashboard, future, localTime, reserve, student, when, withdraw } from './practice';

@Component({
  selector:'app-student',imports:[FormsModule,RouterLink,Routine],templateUrl:'./student.html'
})
export class Student {
  live=environment.live;
  brand=BRAND;
  email=''; code=''; requested=signal(false);
  tr=tr; protected key='';
  data=signal<Dashboard|null>(null);
  busy=signal(false);
  note=signal('');
  moving=signal<number|undefined>(undefined);
  cancelling=signal(0);
  requestedPlan=inject(ActivatedRoute).snapshot.queryParamMap.get('plan');
  requestedMonths=Number(inject(ActivatedRoute).snapshot.queryParamMap.get('months'));
  selected=Number(inject(ActivatedRoute).snapshot.queryParamMap.get('class'));
  when=when; calendar=calendar; localTime=localTime; money=(value:number)=>(value/100).toLocaleString('en-IN',{style:'currency',currency:'INR'}); future=future;
  clock=signal(Date.now());
  local=false;
  upcoming=computed(()=>this.data()?.bookings.filter(s=>!s.cancelled && Date.parse(s.starts)+s.minutes*60000>this.clock())??[]);
  history=computed(()=>this.data()?.bookings.filter(s=>!this.upcoming().includes(s))??[]);
  savedOnly=signal(false);
  hasSaved=computed(()=>this.data()?.lessons.some(l=>l.favourite));
  private progressQueue=Promise.resolve();
  private lastSave=0;
  async updateLesson(id:number,change:{seconds?:number;favourite?:boolean}){
    const key=this.key;
    const response=await fetch('/api/student/lessons/'+id,{method:'PUT',headers:{'Content-Type':'application/json','X-Student':key},body:JSON.stringify(change),keepalive:true});
    if(!response.ok)throw new ApiError(response.status);
    if(key===this.key)this.data.update(d=>d?{...d,lessons:d.lessons.map(l=>l.id===id?{...l,...change}:l)}:null);
  }
  favourite(id:number,value:boolean){return this.run(()=>this.updateLesson(id,{favourite:value}));}
  resume(video:HTMLVideoElement,seconds=0){
    this.lastSave=Date.now();
    if(seconds>0 && seconds<video.duration-1) video.currentTime=seconds;
  }
  remember(id:number,video:HTMLVideoElement,force=false){
    if(!this.key || !this.live || !Number.isFinite(video.duration) || (!force && Date.now()-this.lastSave<15000))return;
    this.lastSave=Date.now();
    const key=this.key,seconds=video.ended?0:Math.floor(video.currentTime);
    this.progressQueue=this.progressQueue.then(async()=>{
      if(key===this.key)await this.updateLesson(id,{seconds});
    }).catch(()=>{if(key===this.key)this.note.set('Playback position could not be saved.');});
  }
  playing=signal(0);
  play(id:number){return this.run(async()=>{
    this.playing.set(0);
    await student("play/"+id,this.key,{});
    this.playing.set(id);
  });}
  options=computed(()=>this.data()?.dates.filter(s=>(!this.moving() || !!s.personal===!!this.upcoming().find(b=>b.id===this.moving())?.personal) && !this.upcoming().some(b=>b.id===s.id) && Date.parse(s.starts)>this.clock())
    .sort((a,b)=>Number(b.id===this.selected)-Number(a.id===this.selected))??[]);
  done=computed(()=>this.data()?.lessons.filter(s=>s.done).length??0);
  certificates=computed(()=>{
    const lessons=this.data()?.lessons??[];
    return [...new Set(lessons.map(l=>l.slug))].flatMap(slug=>{
      const group=lessons.filter(l=>l.slug===slug);
      return group.every(l=>l.done)?[group[0]]:[];
    });
  });
  rewards=identity.fields['rewards']==='yes';
  invoice=signal(0);
  referralUrl(code:string){return location.origin+'/?ref='+code;}
  printInvoice(id:number){
    this.receipt.set('');this.printing.set('');this.invoice.set(id);
    setTimeout(()=>window.print(),100);
  }
  receipt=signal('');
  receiptOrder=computed(()=>this.data()?.orders.find(o=>o.order_id===this.receipt() && o.status!=='pending'));
  printReceipt(order:string){this.invoice.set(0);
    this.printing.set('');
    this.receipt.set(order);
    setTimeout(()=>window.print(),100);
  }
  printing=signal('');
  print(title:string){this.invoice.set(0);
    this.receipt.set('');
    this.printing.set(title);
    setTimeout(()=>window.print(),100);
  }
  constructor() {
    const destroy=inject(DestroyRef);
    afterNextRender(()=>{
      this.local=Intl.DateTimeFormat().resolvedOptions().timeZone!=='Asia/Calcutta' &&
        Intl.DateTimeFormat().resolvedOptions().timeZone!=='Asia/Kolkata';
      this.key=this.live ? sessionStorage.getItem('studio-session')??'' : 'demo';
      if(this.key) void this.run(()=>this.refresh());
      const timer=setInterval(()=>{
        this.clock.set(Date.now());
        if(this.data() && !this.busy() && !document.hidden) void this.refresh().catch(e=>this.failure(e));
      },60000);
      destroy.onDestroy(()=>clearInterval(timer));
    });
  }

  private failure(e:unknown) {
    const status=e instanceof ApiError?e.status:0;
    if(status===401 && this.key) {
      this.clear(); this.note.set('Session expired. Please sign in again.'); return;
    }
    this.note.set(status===401?'Code expired or incorrect. Try again or request a new code.':
      status===429?'Please wait a minute before trying again.':
      status===402?'Purchase personal coaching with this email, then return to accept the invitation.':status===409?'Time conflict or availability changed. Refresh and choose another time.':
      status===503?'Email sign-in is unavailable. Please contact the studio.':
      'Could not complete this request. Check your connection and refresh.');
  }
  async run(work:()=>Promise<void>) {
    if(this.busy()) return;
    this.busy.set(true); this.note.set('');
    try { await work(); } catch(e){ this.failure(e); } finally { this.busy.set(false); }
  }
  whatsapp='';
  waConsent=false;
  preference(stop:boolean){
    return this.run(async()=>{
      await student(stop?'reminders/stop':'reminders',this.key,stop?{}:{phone:this.whatsapp,consent:this.waConsent});
      this.whatsapp=''; this.waConsent=false;
      await this.refresh();
    });
  }
  stopFollowups(){return this.run(async()=>{
    await student('stop-followups',this.key,{});
    await this.refresh();this.note.set('Optional email follow-ups stopped. Class and payment notices stay on.');
  });}
  recent(created:string){return Date.parse(created)>Date.now()-48*3600000;}
  recover(id:string){
    if(this.busy())return;
    this.busy.set(true);this.note.set('Checking payment status…');
    const key=this.key;
    const finish=async(result?:Result)=>{
      try{
        if(result)await api('POST','/api/payments/verify',{orderId:id,paymentId:result.razorpay_payment_id,signature:result.razorpay_signature});
        await this.refresh();
        this.note.set(this.data()?.orders.find(o=>o.order_id===id)?.status==='paid'?'Payment verified.':'Check the order status below. If debited, contact the studio before retrying.');
      }catch{this.note.set('Payment status is uncertain. Do not pay again until confirmed.');}
      finally{this.busy.set(false);}
    };
    void (async()=>{
      try{
        const Razorpay=await loadCheckout();
        const order=await student<{keyId:string;orderId:string;amount:number}>('recover/'+id,key,{});
        new Razorpay({key:order.keyId,order_id:order.orderId,amount:order.amount,currency:'INR',
          name:BRAND.fullName,prefill:{email:this.data()?.email},handler:(result:Result)=>void finish(result),
          modal:{ondismiss:()=>void finish()}}).open();
      }catch{
        await this.refresh().catch(()=>{});
        this.note.set('Checkout could not be reopened. Check the current status before paying.');this.busy.set(false);
      }
    })();
  }
  consent=false;
  stop=signal(false);
  changeBilling(id:string,action:'pause'|'resume'|'switch',option?:{plan:string;months:number;amount:number}){
    const text=option?'Stop the current mandate now and save '+option.plan+' at '+this.money(option.amount)+' every '+option.months+' month(s)? Paid access continues until expiry. You must return and approve a new mandate.':
      action==='pause'?'Pause recurring billing now? Already paid access keeps its original expiry.':'Resume billing now? Razorpay may collect payment immediately.';
    if(!window.confirm(text))return;
    return this.run(async()=>{
      try{
        await student('membership/'+id+'/'+action,this.key,option?{...option,consent:true}:{});
      }catch{
        await this.refresh().catch(()=>{});
        this.note.set('Billing change could not be confirmed. Check with your instructor before retrying.');
        return;
      }
      this.stop.set(false);await this.refresh();
      this.note.set(option?'Current mandate stopped. Return after expiry to authorise the new plan.':'Billing updated.');
    });
  }
  subscribe(plan:string,amount:number,months:number){
    if(!this.consent) return;
    return this.run(async()=>{
      await student('membership',this.key,{plan,amount,months,consent:true});
      this.consent=false;
      await this.refresh();
    });
  }
  endPlan(id:string){
    return this.run(async()=>{
      await student('membership/'+id+'/cancel',this.key,{});
      this.stop.set(false);
      await this.refresh();
      this.note.set('Future charges stopped. Any paid access continues through its expiry.');
    });
  }
  send() { return this.run(async()=>{
    await api('POST','/api/student/code',{email:this.email.trim()});
    this.requested.set(true); this.note.set('Check your inbox. Your code expires in ten minutes.');
  }); }
  login() { return this.run(async()=>{
    const result=await api<{key:string}>('POST','/api/student/verify',{email:this.email.trim(),code:this.code});
    this.key=result.key; this.code=''; sessionStorage.setItem('studio-session',this.key);
    await this.refresh();
  }); }
  private clear(){
    this.savedOnly.set(false);this.key=''; sessionStorage.removeItem('studio-session'); this.consent=false; this.stop.set(false); this.data.set(null); this.playing.set(0);
    this.requested.set(false); this.email=''; this.code=''; this.moving.set(undefined); this.cancelling.set(0);
  }
  logout(){return this.run(async()=>{
    try { await student('logout',this.key,{}); } finally {this.clear();}
  });}
  async refresh(){
    const key=this.key;
    const result=await dashboard(key);
    if(key===this.key) this.data.set(result);
  }
  reload(){return this.run(()=>this.refresh());}
  move(id:number){
    this.moving.set(id);
    this.cancelling.set(0);
    document.getElementById('available')?.focus();
  }
  book(s:Session){return this.run(async()=>{
    const result=await reserve(this.key,s.id,this.moving());
    this.moving.set(undefined); this.cancelling.set(0);
    await this.refresh();
    window.scrollTo({top:0,behavior:'instant'});
    this.note.set(result.state==='waiting'?'You’re on the waitlist. We’ll offer the seat automatically.':'Your place is reserved.');
  });}
  cancel(s:Session){return this.run(async()=>{
    await withdraw(this.key,s.id); this.cancelling.set(0); this.moving.set(undefined);
    await this.refresh(); this.note.set('Reservation cancelled.');
  });}
  complete(id:number){return this.run(async()=>{
    await student('complete/'+id,this.key,{}); await this.refresh();
  });}
}
