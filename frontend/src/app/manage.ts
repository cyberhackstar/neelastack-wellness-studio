import { Component, signal, afterNextRender } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { api, ApiError } from './api';
import { environment } from '../environments/environment';
import { Roster, Session, when, future, content, defaults, saveCopy, listDates } from './practice';

@Component({
  selector:'app-manage',imports:[FormsModule],templateUrl:'./manage.html'
})
export class Manage {
  live=environment.live;
  state=signal<Roster|null>(null);
  message=signal(''); busy=signal(false);
  when=when; future=future;
  pass={email:'',plan:'Essential',expiry:''};
  revoke=signal('');
  event={title:'',starts:'',minutes:45,capacity:12,meeting:'',invited:''};
  lesson={slug:'yoga-foundations',title:'',url:''};
  copy={...defaults};
  confirm=signal(0);
  constructor(){
    afterNextRender(()=>void this.run(async()=>{this.copy=await content();await this.load();}));
  }
  async load(){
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
  publish(){
    return this.run(async()=>{
      const starts=new Date(this.event.starts+':00+05:30').toISOString();
      await api('POST','/api/admin/practice',{...this.event,starts});
      this.event.starts=''; this.event.meeting=''; this.event.invited='';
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
