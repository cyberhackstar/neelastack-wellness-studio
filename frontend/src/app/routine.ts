import {Component,DestroyRef,inject,input,signal,OnChanges,SimpleChanges} from '@angular/core';
import {FormsModule} from '@angular/forms';
import {Session} from './practice';
import {Reminders} from './reminders';
import {tr} from './preferences';

interface Plan {goal:string;level:string;minutes:number;weekdays:string}
interface RoutineData {
  today:string; days:string[]; total:number; streak:number; best:number; plan:Plan[];
  notes:{day:string;entry:string}[]; reviews:{id:number;stars:number;comments:string}[];
}
@Component({selector:'app-routine',imports:[FormsModule,Reminders],templateUrl:'./routine.html'})
export class Routine implements OnChanges {
  token=input.required<string>();
  sessions=input.required<Session[]>();
  completed=input.required<number>();
  data=signal<RoutineData|null>(null);
  busy=signal(false); status=signal(''); tr=tr;
  draft:Plan={goal:'habit',level:'new',minutes:10,weekdays:'135'};
  day=''; entry=''; rating=0; stars=5; comment='';
  private destroy=inject(DestroyRef);
  constructor(){
    this.destroy.onDestroy(()=>this.pause());
  }
  ngOnChanges(changes:SimpleChanges){
    if(changes['completed']||changes['token']||changes['sessions'] && this.data() && !this.busy() &&
       (this.date(new Date())!==this.data()?.today || this.attendance(changes['sessions'].previousValue)!==this.attendance(this.sessions())))
       void this.load();
  }
  attendance(s:Session[]=[]){return s.filter(b=>b.state==='attended'&&!b.cancelled).map(b=>b.id).join(',');}
  date(d:Date){return new Intl.DateTimeFormat('sv-SE',{timeZone:'Asia/Kolkata'}).format(d);}
  async load(path='',body?:unknown,remove=false){
    if(this.busy())return;
    this.busy.set(true);this.status.set('');
    const headers={'X-Student':this.token(),'Content-Type':'application/json'};
    try{
      if(path){
        const res=await fetch('/api/student/'+path,{headers,method:remove?'DELETE':'PUT',body:JSON.stringify(body)});
        if(!res.ok)throw Error();
      }
      const res=await fetch('/api/student/routine',{headers,cache:'no-store'});
      if(!res.ok)throw Error();
      const data:RoutineData=await res.json();
      const initial=!this.data();
      if(initial){
        if(data.plan.length)this.draft={...data.plan[0]};
        this.day=data.today;
      }
      this.data.set(data);
      if(initial || path.startsWith('journal'))this.read();
      if(path)this.status.set(remove?tr('Entry deleted','प्रविष्टि हटाई गई'):tr('Saved','सहेजा गया'));
    }catch{this.status.set(tr('Could not sync your practice. Please retry.','अभ्यास अपडेट नहीं हुआ। फिर कोशिश करें।'));}
    finally{this.busy.set(false);}
  }
  changeDay(next:string){
    if(this.entry!==(this.data()?.notes.find(n=>n.day===this.day)?.entry??'') &&
       !confirm(tr('Discard the unsaved entry?','बिना सहेजे प्रविष्टि हटाएँ?')))return;
    this.day=next;this.read();
  }
  read(){this.entry=this.data()?.notes.find(n=>n.day===this.day)?.entry??'';}
  erase(){if(confirm(tr('Delete this entry?','यह प्रविष्टि हटाएँ?')))void this.load('journal/'+this.day,undefined,true);}
  eligible(){return this.sessions().filter(s=>s.state==='attended'&&!s.cancelled&&Date.parse(s.starts)+s.minutes*60000<=Date.now());}
  select(id:number){
    this.rating=id;
    const r=this.data()?.reviews.find(r=>r.id===id);
    this.stars=r?.stars??5;this.comment=r?.comments??'';
  }
  days=['1','2','3','4','5','6','7'];
  weekday(d:string){return tr('Mon Tue Wed Thu Fri Sat Sun','सोम मंगल बुध गुरु शुक्र शनि रवि').split(' ')[Number(d)-1];}
  toggle(d:string){
    const w=this.draft.weekdays;
    this.draft.weekdays=w.includes(d)?w.replace(d,''):w+d;
  }
  week(today:string,p:Plan){
    const suggestions:Record<string,string[]>={
      calm:[tr('Quiet breathing','शांत श्वास'),tr('Seated meditation','बैठकर ध्यान'),tr('Body awareness','शरीर पर ध्यान')],
      mobility:[tr('Shoulder circles','कंधे घुमाएँ'),tr('Gentle side bends','हल्के पार्श्व झुकाव'),tr('Ankle circles','टखने घुमाएँ')],
      strength:[tr('Mountain pose','ताड़ासन'),tr('Wall push-ups','दीवार पर पुश-अप'),tr('Chair pose','उत्कटासन')],
      habit:[tr('Morning stretch','सुबह का खिंचाव'),tr('Mindful walk','सजग चाल'),tr('Evening meditation','शाम का ध्यान')]
    };
    let index=0;
    return this.days.map((_,i)=>{
      const date=new Date(Date.parse(today+'T00:00:00Z')+i*86400000),iso=date.toISOString().slice(0,10);
      const d=String(date.getUTCDay()||7);
      const booked=this.sessions().filter(s=>!s.cancelled && ['booked','attended'].includes(s.state??'') && this.date(new Date(s.starts))===iso);
      const label=booked.length?booked.map(b=>b.title).join(' · '):p.weekdays.includes(d)?
        suggestions[p.goal][index++%3]+' · '+p.minutes+tr(' min',' मिनट'):tr('Rest','विश्राम');
      return {iso,name:this.weekday(d)+' '+date.getUTCDate(),label};
    });
  }
  duration=3; left=signal(180); running=signal(false);
  private interval?:ReturnType<typeof setInterval>;
  start(){
    if(this.running())return;
    const end=Date.now()+(this.left()||this.duration*60)*1000;
    this.running.set(true);
    const tick=()=>{
      this.left.set(Math.max(0,Math.ceil((end-Date.now())/1000)));
      if(!this.left())this.pause();
    };
    tick(); this.interval=setInterval(tick,250);
  }
  pause(){clearInterval(this.interval);this.running.set(false);}
  reset(n:number){this.pause();this.duration=n;this.left.set(n*60);}
  clock(){return Math.floor(this.left()/60)+':'+String(this.left()%60).padStart(2,'0');}
  guide(){
    const fraction=this.left()/(60*this.duration);
    if(!fraction)return tr('Finished. Take a moment to notice how you feel.','ध्यान पूरा हुआ। एक पल रुककर महसूस करें।');
    if(fraction>.8)return tr('Sit comfortably. Soften your gaze and relax your shoulders.','आराम से बैठें। नज़र और कंधों को सहज रखें।');
    if(fraction>.2)return tr('Notice your natural breath. When thoughts wander, gently return.','सहज साँस पर ध्यान दें। मन भटके तो धीरे से लौटें।');
    return tr('Listen to the sounds around you. Return at your own pace.','आसपास की आवाज़ें सुनें। धीरे से वापस आएँ।');
  }
}
