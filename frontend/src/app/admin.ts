import {identity} from './identity';
import {Desk} from './desk';
import {FormsModule} from '@angular/forms';
interface Lead {id:number;stage:string;due:string|null;note:string;revision:number;actor?:string;pending?:boolean}
import { Refund } from './refund';
import {Settings} from './settings';
import { Manage } from './manage';
import { Component, computed, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { environment } from '../environments/environment';
import { ApiError, ClassSlot, Purchase, Seats, SignUp, api, csvCell, authenticate, endSession, setLogin } from './api';
import { BRAND } from './brand';

@Component({
  selector: 'app-admin',
  imports: [Desk, FormsModule, Settings, Refund, Manage, ReactiveFormsModule, RouterLink],
  templateUrl: './admin.html',
})
export class Admin {
  protected readonly brand = BRAND;
  identity=identity;
  sections=[
    ['signups','Sign-ups','M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2 M13 7a4 4 0 1 1-8 0 4 4 0 0 1 8 0 M19 8v6m-3-3h6'],
    ['desk','Today','M3 6h18v15H3z M7 3v6 M17 3v6 M3 11h18 M8 16h3'],
    ['practice','Live studio','M2 6h13v12H2z M15 10l7-4v12l-7-4'],
    ['classes','Classes','M12 7v5l4 2 M22 12a10 10 0 1 1-20 0 10 10 0 0 1 20 0'],
    ['seats','Seats','M5 4h14v10H5z M3 14h18v4H3z M6 18v3m12-3v3'],
    ['payments','Payments','M2 5h20v14H2z M2 10h20 M6 15h4'],
    ['settings','Brand & website','M3 18l-.5 3.5L6 21 21 6l-3-3z M14 7l3 3']
  ] as const;
  visibleSections=computed(()=>this.sections.filter(([key])=>{
    if(this.role()==='SCHEDULE')return key==='classes'||key==='seats';
    if(this.role()==='SALES')return key==='signups';
    return this.live || (key!=='settings' && key!=='desk');
  }));
  date=new Intl.DateTimeFormat('en-IN',{weekday:'long',day:'numeric',month:'long',timeZone:'Asia/Kolkata'}).format(new Date());
  savingDraft=signal(false);
  private session=0;
  protected readonly live = environment.live;
  protected readonly days = ['Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday', 'Saturday', 'Sunday'];
  private fb = inject(FormBuilder).nonNullable;

  protected readonly signedIn = signal(false);
  protected readonly busy = signal(false);
  protected readonly error = signal('');
  protected readonly tab = signal<'signups' | 'classes' | 'seats' | 'payments' | 'practice' | 'settings' | 'desk'>('signups');
  protected readonly signUps = signal<SignUp[]>([]);
  protected readonly classes = signal<ClassSlot[]>([]);
  protected readonly seats = signal<Seats[]>([]);
  protected readonly orders = signal<Purchase[]>([]);
  protected readonly orderSearch=signal('');
  protected readonly orderFilter=signal('all');
  protected readonly visibleOrders=computed(()=>{
    const query=this.orderSearch().trim().toLowerCase();
    const filter=this.orderFilter();
    return this.orders().filter(o=>
      [o.name,o.phone,o.orderId,o.paymentId,o.slug,o.refundId,o.receipt].some(v=>v?.toLowerCase().includes(query)) &&
      (filter==='all' || o.status===filter ||
        (filter==='review' && (o.checkFailed || o.refundState==='unknown' || o.refundState==='pending' || o.refundState==='failed'))));
  });
  protected readonly totals=computed(()=>{
    const orders=this.visibleOrders();
    const gross=orders.reduce((n,o)=>n+(o.status==='pending'?0:o.amount),0);
    const refunds=orders.reduce((n,o)=>n+(o.refunded??0),0);
    return {gross,refunds,net:gross-refunds};
  });
  protected money=(value:number)=>(value/100).toLocaleString('en-IN',{style:'currency',currency:'INR'});
  protected exportOrders(){
    const rows=this.visibleOrders().map(o=>[o.createdAt,o.orderId,o.paymentId??'',o.slug,o.status,
      (o.amount/100).toFixed(2),((o.refunded??0)/100).toFixed(2),o.refundState??'',o.receipt??'',o.refundId??'',
      o.checkedAt??'',o.checkFailed?'failed':''].map(csvCell).join(','));
    const file=new Blob(['created,order,payment,programme,status,order_inr,processed_refunds_inr,last_request,receipt,last_refund,checked,check_error\r\n'+rows.join('\r\n')],{type:'text/csv'});
    const href=URL.createObjectURL(file);
    Object.assign(document.createElement('a'),{href,download:'studio-payments.csv'}).click();
    setTimeout(()=>URL.revokeObjectURL(href),1000);
  }
  protected readonly collected = computed(()=>this.orders().reduce((sum,o)=>
    sum+(o.status==='pending'?0:o.amount-(o.refunded??0)),0)/100);
  leads=signal(new Map<number,Lead>());
  dueOnly=signal(false);
  dueCount=computed(()=>Array.from(this.leads().values()).filter(l=>l.pending).length);
  draft=signal<Lead|null>(null);
  openLead(s:SignUp){
    this.draft.set({...(this.leads().get(s.id)??{id:s.id,stage:s.status==='new'?'New':'Contacted',due:null,note:'',revision:0})});
  }
  async saveLead(lead:Lead){
    if(await this.run(async()=>{
      await api('PUT','/api/admin/leads/'+lead.id,{...lead,due:lead.due||null});
      await this.load();
    }))this.draft.set(null);
  }
  protected readonly search = signal('');
  protected readonly shown = computed(() => {
    const q = this.search().trim().toLowerCase();
    return this.signUps().filter((s) => (!this.dueOnly()||this.leads().get(s.id)?.pending) && `${s.name} ${s.phone} ${s.offer} ${s.email??""}`.toLowerCase().includes(q));
  });
  protected readonly fresh = computed(() => this.signUps().filter((s) => s.status === 'new').length);
  /** null = form closed, 0 = adding, otherwise the id being edited. */
  protected readonly editing = signal<number | null>(null);

  role=signal('OWNER'); verify=signal(false);
  protected login = this.fb.group({ code:[''], user: ['admin', Validators.required], password: ['', Validators.required] });
  protected slot = this.fb.group({
    day: [1], time: ['07:00', Validators.required], name: ['', [Validators.required, Validators.maxLength(80)]],
    min: [45, [Validators.required, Validators.min(10), Validators.max(180)]], level: ['All levels', [Validators.required, Validators.maxLength(30)]],
  });

  protected async signIn() {
    if (this.live) {
      if (this.login.invalid) return this.error.set('Enter your user name and password.');
      setLogin(this.login.value.user!, this.login.value.password!);
    }
    if (this.live){
      let result='';
      if(!await this.run(async()=>{result=await authenticate(this.login.controls.code.value||'');})) return;
      this.login.controls.code.reset();
      this.verify.set(result==='VERIFY');
      if(this.verify()) return;
      this.role.set(result);
      this.tab.set(result==='SCHEDULE'?'classes':'signups');
    }
    if (await this.run(() => this.load())) {
      this.signedIn.set(true);
      this.login.controls.password.reset();
    }
  }
  ngOnDestroy(){
    this.session++;
    if(this.live)endSession();
  }
  protected signOut() {
    if(this.savingDraft() && !confirm('Discard unpublished website changes and sign out?'))return;
    this.savingDraft.set(false);
    this.session++;
    this.editing.set(null);this.slot.reset();
    this.classes.set([]);this.seats.set([]);this.error.set('');
    endSession();this.verify.set(false);this.login.controls.code.reset();
    this.signedIn.set(false);
    this.leads.set(new Map());this.draft.set(null);this.dueOnly.set(false);this.search.set('');
    this.signUps.set([]);
    this.orders.set([]);
    this.orderSearch.set(''); this.orderFilter.set('all');
  }
  protected refresh() { return this.run(() => this.load()); }

  private async load() {
    const session=this.session;
    const [signUps, classes, seats, orders] = await Promise.all([
      this.role()==='SCHEDULE'?[]:api<SignUp[]>('GET', '/api/admin/registrations'),
      api<ClassSlot[]>('GET', '/api/classes'),
      this.role()==='SALES'?[]:api<Seats[]>('GET', '/api/admin/batches'),
      this.role()!=='OWNER'?[]:api<Purchase[]>('GET', '/api/admin/orders'),
    ]);
    if(this.live && this.role()!=='SCHEDULE'){
      const leads=await api<Lead[]>('GET','/api/admin/leads');
      if(session!==this.session)return;
      this.leads.set(new Map(leads.map(l=>[l.id,l])));
    }
    if(session!==this.session)return;
    this.signUps.set(signUps);
    this.classes.set(classes);
    this.seats.set(seats);
    this.orders.set(orders);
  }

  private async run(work: () => Promise<unknown>) {
    this.busy.set(true);
    this.error.set('');
    try {
      await work();
      return true;
    } catch (e) {
      const status = e instanceof ApiError ? e.status : 0;
      this.error.set(
        status === 403 ? 'This action is unavailable for your role or studio licence.' : status === 401 ? 'Check your user name, password and verification code.'
          : status === 409 ? 'This record changed. Refresh and reopen it before saving.' : status === 429 ? 'Too many attempts. Please wait a minute.'
          : 'That did not work. Check your connection and try again.',
      );
      return false;
    } finally {
      this.busy.set(false);
    }
  }

  private change(method: string, path: string, body?: unknown) {
    return this.run(async () => {
      await api(method, path, body);
      await this.load();
    });
  }

  protected mark(s: SignUp) {
    return this.change('PUT', `/api/admin/registrations/${s.id}`, { status: s.status === 'new' ? 'contacted' : 'new' });
  }
  protected erase(s: SignUp) {
    if (confirm(`Delete ${s.name}'s details? This cannot be undone.`)) void this.change('DELETE', `/api/admin/registrations/${s.id}`);
  }
  protected whatsapp(phone: string) { return 'https://wa.me/' + phone.replace(/\D/g, ''); }
  protected batchLabel(id: string | null) { return BRAND.challenge.batches.find((b) => b.id === id)?.label ?? ''; }

  protected edit(c?: ClassSlot) {
    this.slot.reset(c ? { day: c.day, time: c.time, name: c.name, min: c.min, level: c.level } : undefined);
    this.editing.set(c?.id ?? 0);
  }
  protected async save() {
    this.slot.markAllAsTouched();
    if (this.slot.invalid) return this.error.set('Fill in every field. Minutes must be between 10 and 180.');
    const id = this.editing();
    const body = { ...this.slot.getRawValue(), day: Number(this.slot.value.day) };
    if (await this.change(id ? 'PUT' : 'POST', '/api/admin/classes' + (id ? '/' + id : ''), body)) this.editing.set(null);
  }
  protected remove(c: ClassSlot) {
    if (confirm(`Remove ${c.name} on ${this.days[c.day - 1]}?`)) void this.change('DELETE', `/api/admin/classes/${c.id}`);
  }

  protected setSeats(b: Seats, value: string) {
    const capacity = Number(value);
    if (!value || !Number.isInteger(capacity) || capacity < 0 || capacity > 1000) return this.error.set('Seats must be between 0 and 1000.');
    return this.change('PUT', `/api/admin/batches/${b.id}`, { capacity });
  }

  protected exportCsv() {
    const rows = this.signUps().map((s) => [s.createdAt, s.offer, s.batch, s.name, s.phone, s.email, s.status].map(csvCell).join(','));
    const url = URL.createObjectURL(new Blob(['\ufeffcreated,offer,batch,name,phone,email,status\r\n' + rows.join('\r\n')], { type: 'text/csv' }));
    const a = Object.assign(document.createElement('a'), { href: url, download: 'sign-ups.csv' });
    a.click();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
  }
}
