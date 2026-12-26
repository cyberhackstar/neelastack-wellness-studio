import {Component,signal} from '@angular/core';
import {FormsModule} from '@angular/forms';
import {api} from './api';
import {when} from './practice';

interface DeskData {
 today:{title:string;starts:string;capacity:number;booked:number}[];
 income:{month:string;net:number}[];
 members:{email:string;attended:string|null;expiry:string;expiring:boolean}[];
 activity:{actor:string;operation:string;resource:string;created:string}[];
}
interface Summary {
 passes:{plan:string;expiry:string}[];
 classes:{title:string;starts:string;state:string}[];
 purchases:{item:string;issued:string;net:number}[];
}

@Component({selector:'studio-desk',imports:[FormsModule],template:`
<section class="practice">
  <p role="status">{{note()}}</p>
  @if(desk();as d){
    <h2>Today <em>in the studio</em></h2>
    <button class="link" [disabled]="busy()" (click)="load()">Refresh</button>
    @for(c of d.today;track c.starts){
      <article><div><strong>{{c.title}}</strong><p>{{when(c.starts)}}</p></div><span>{{c.booked}} / {{c.capacity}} booked</span></article>
    }@empty{<p>No dated sessions today.</p>}
    <details open><summary>Find a student</summary>
      <form ngNativeValidate (ngSubmit)="lookup(email)">
        <label>Student account email<input type="email" name="lookup" required [(ngModel)]="email" (ngModelChange)="profile.set(null)"></label>
        <button class="btn" [disabled]="busy()">View student</button>
      </form>
      @if(profile();as p){
        <h3>{{selected()}}</h3>
        @for(m of p.passes;track $index){<p>{{m.plan}} through {{m.expiry}}</p>}@empty{<p>No current membership.</p>}
        @for(c of p.classes;track $index){<article>{{c.title}} · {{when(c.starts)}} · {{c.state}}</article>}@empty{<p>No reservations.</p>}
        @for(i of p.purchases;track $index){<article>{{i.item}} · {{when(i.issued)}} · {{money(i.net)}}</article>}@empty{<p>No invoices.</p>}
      }
    </details>
    <details><summary>Member check-ins · {{d.members.length}}</summary>
      <p>Access ends within seven days or no attendance recorded in 30 days. Showing up to 100 members.</p>
      @for(m of d.members;track m.email){
        <article><div>{{m.email}} · {{m.expiring?'Ends soon':'Active'}} through {{m.expiry}}
          <p>{{m.attended?'Last marked present '+when(m.attended):'No recorded attendance'}}</p></div>
        </article>
      }@empty{<p>No check-ins due.</p>}
    </details>
    <details><summary>Revenue · last 12 months</summary>
      <p>One-time and recurring payments after recorded refunds, grouped by payment month in India. Excludes fees and tax calculations.</p>
      @for(row of d.income;track row.month){<article>{{row.month}}<strong>{{money(row.net)}}</strong></article>}@empty{<p>No payments recorded.</p>}
    </details>
    <details><summary>Recent admin activity</summary>
      @for(row of d.activity;track $index){<article><div>{{row.actor}} · {{row.operation}} {{row.resource.replace('/api/admin/','')}}<p>{{when(row.created)}}</p></div></article>}
    </details>
  }
</section>`})
export class Desk {
  desk=signal<DeskData|null>(null);
  profile=signal<Summary|null>(null);
  selected=signal('');note=signal('');busy=signal(false);
  when=when;email='';
  money=(n:number)=>(n/100).toLocaleString('en-IN',{style:'currency',currency:'INR'});
  ngOnInit(){void this.load();}
  async load(){
    this.busy.set(true);this.note.set('');
    try{this.desk.set(await api('GET','/api/admin/desk'));}
    catch{this.note.set('Could not load the studio. Refresh or sign in again.');}
    finally{this.busy.set(false);}
  }
  async lookup(email:string){
    this.busy.set(true);this.profile.set(null);this.note.set('');
    try{
      const result=await api<Summary>('POST','/api/admin/student-summary',{email});
      if(this.email===email){this.selected.set(email);this.profile.set(result);}
    }catch{this.note.set('Student lookup failed. Try again.');}
    finally{this.busy.set(false);}
  }
}