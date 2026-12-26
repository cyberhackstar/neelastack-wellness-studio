import {Library} from './library';
import { PROGRAMMES } from './brand';
import { Component, signal, afterNextRender } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { api, ApiError } from './api';
import { environment } from '../environments/environment';
import { Block, Roster, Session, when, future, content, defaults, saveCopy, listDates } from './practice';

@Component({
  selector:'app-manage',imports:[Library,FormsModule],templateUrl:'./manage.html'
})
export class Manage {
  courses=PROGRAMMES.filter(p=>['move-with-ease','yoga-foundations','mindful-reset'].includes(p.slug));
  live=environment.live;
  state=signal<Roster|null>(null);
  message=signal(''); busy=signal(false);
  when=when; future=future;
  pass={email:'',plan:'Essential',expiry:''};
  revoke=signal('');
  event={title:'',starts:'',minutes:45,capacity:12,meeting:'',invited:'',prepaid:false};
  lesson={slug:'yoga-foundations',title:'',url:''};
  copy={...defaults};
  confirm=signal(0);
  panel=signal<{
    reviews:{title:string;starts:string;stars:number;comments:string}[];
    blocks:Block[];
    contacts:{email:string;phone:string;requested:string;approved?:string}[];
    subscriptions:{email:string;plan:string;state:string;id:string}[];
    sessions:{title:string;sessions:number;reserved:number;attended:number}[];
    stats:{members:number;leads:number;invitations:number;uncertain:number;renewals:number};
  }|null>(null);
  block:Block=this.blank();
  blank():Block{return {id:0,kind:'notice',heading:'',body:'',position:0,published:false};}
  select(b:Block){this.block={...b};}
  saveBlock(){
    return this.run(async()=>{
      await api('POST','/api/admin/editorial/'+this.block.id,this.block);
      this.block=this.blank();
      await this.load();this.message.set('Content saved.');
    });
  }
  removeBlock(b:Block){
    if(confirm('Remove '+b.heading+'?')) void this.edit('editorial/'+b.id,undefined,'DELETE');
  }
  constructor(){
    afterNextRender(()=>void this.run(async()=>{this.copy=await content();await this.load();}));
  }
  async load(){
    if(this.live) this.panel.set(await api<NonNullable<ReturnType<typeof this.panel>>>('GET','/api/admin/tools'));
    this.state.set(this.live ? await api<Roster>('GET','/api/admin/practice') :
      {passes:[],dates:await listDates(),lessons:[],roster:[],failed:0});
  }
  async run(work:()=>Promise<void>){
    if(this.busy()) return;
    this.busy.set(true); this.message.set('');
    try{await work();}catch(e){
      this.message.set(e instanceof ApiError && e.status===409?'Time already used or class status changed.':
        'Unable to save or load. Check the form, date, meeting provider and login.');
    }finally{this.busy.set(false);}
  }
  createMeeting(){
    return this.run(async()=>{
      const result=await api<{link:string}>('POST','/api/admin/meeting',{});
      this.event.meeting=result.link;
      this.message.set('Google Meet link created. Publish the class to use it.');
    });
  }
  publish(){
    return this.run(async()=>{
      const starts=new Date(this.event.starts+':00+05:30').toISOString();
      await api('POST','/api/admin/practice',{...this.event,starts,prepaid:!!this.event.invited && this.event.prepaid});
      this.event.starts=''; this.event.meeting=''; this.event.invited=''; this.event.prepaid=false;
      await this.load(); this.message.set('Class published.');
    });
  }
  edit(path:string,body?:unknown,method='POST'){
    return this.run(async()=>{
      await api(method,'/api/admin/'+path,body);
      this.confirm.set(0); await this.load(); this.message.set('Saved.');
    });
  }
  reload(){return this.run(()=>this.load());}
  save(){return this.run(async()=>{await saveCopy(this.copy);this.message.set('Saved. Reopen the homepage to see changes.');});}
  names(s:Session){return this.state()?.roster.filter(r=>r.event===s.id)??[];}
}
