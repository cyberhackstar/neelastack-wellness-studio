import { environment } from '../environments/environment';
import { ApiError, api } from './api';
import { CLASSES } from './brand';

export interface Session {
  prepaid?:boolean; personal?:boolean; invited?:string;
  id:number; title:string; starts:string; minutes:number; capacity:number; available:number;
  waiting:number; cancelled:boolean; meeting?:string; state?:string;
}
export interface Lesson { favourite?:boolean; seconds?:number; id:number; title:string; slug:string; url:string; name:string; done:boolean }
export interface Copy { intro:string; bio:string; instagram:string; youtube:string; whatsapp:string }
export interface Pass { frozen?:string; email:string; plan:string; expiry:string }
export interface Roster {
  passes:Pass[];
  dates:Session[]; roster:{id:number;event:number;email:string;state:string}[];
  lessons:Lesson[]; failed:number;
}
export interface Dashboard {
  invoices?:{id:number;issuer:string;item:string;payment_id:string;amount:number;refunded:number;issued:string}[];
  referral?:{code:string;conversions:number;target:number};
  reminders?:{enabled:boolean;choice:{phone?:string;confirmed?:boolean}};
  billing?:{
    stopped?:boolean;credits?:number; frozen?:{plan:string;since:string}[];
    next?:{plan:string;months:number;amount:number}[];
    options:{plan:string;amount:number;months:number}[];
    contracts:{id:string;plan:string;months:number;amount:number;state:string;checkout?:string}[];
    charges:{payment_id:string;plan:string;amount:number;refunded:number;paid_until:string;recorded:string}[];
  };
  pass?:Partial<Pass>;
  email:string; dates:Session[]; bookings:Session[]; lessons:Lesson[];
  orders:{order_id:string;paid_at?:string;payment_id?:string;reviewing?:number;name:string;amount:number;refunded?:number;status:string;created_at:string}[];
}
export const when = (s:string) => new Date(s).toLocaleString('en-IN',{
  timeZone:'Asia/Kolkata',weekday:'short',day:'numeric',month:'short',year:'numeric',hour:'numeric',minute:'2-digit'
})+' IST';
export const future = (s:Session) => Date.parse(s.starts)>Date.now();
export const localTime = (s:string) => new Date(s).toLocaleString(undefined,{dateStyle:'medium', timeStyle:'short'});
export const introDefault = 'Join me for gentle, guided yoga practices designed to bring more movement, stillness and intention into your everyday life.';
export const bioDefault = 'I began practising to find a quieter part of my day. My classes are slow, clear and kind. You move as far as feels right, and rest whenever you like.';
export const defaults:Copy = {intro:introDefault,bio:bioDefault,instagram:'',youtube:'',whatsapp:''};

let sample:Dashboard | undefined;
let copy={...defaults};
export async function content():Promise<Copy> {
  return environment.live ? {...defaults,...await api<Partial<Copy>>('GET','/api/copy')} : {...copy};
}
export async function saveCopy(data:Copy) {
  if(environment.live) await api('PUT','/api/admin/copy',data);
  else copy={...data};
}
function demo() {
  if(!sample) {
    const now=Date.now();
    const ist=new Date(now+330*60000);
    const dates=CLASSES.map((c,i)=>{
      const [hours,minutes]=c.time.split(':').map(Number);
      const offset=(c.day-(ist.getUTCDay()||7)+7)%7;
      let start=Date.UTC(ist.getUTCFullYear(),ist.getUTCMonth(),ist.getUTCDate()+offset,hours,minutes)-330*60000;
      if(start<=now+60000) start+=7*86400000;
      return {
      id:i+1,title:c.name,starts:new Date(start).toISOString(),
      minutes:c.min,capacity:12,available:8,waiting:0,cancelled:false
      };
    }).sort((a,b)=>a.starts.localeCompare(b.starts)).slice(0,6);
    dates[2].available=0;
    sample={email:'priya@example.com',dates,bookings:[{...dates[0],state:'booked'}],lessons:[],
      orders:[{order_id:'Demo 001',name:'Yoga Foundations',amount:129900,status:'paid',created_at:new Date().toISOString()}]};
  }
  return sample;
}
export async function listDates() {
  return environment.live ? api<Session[]>('GET','/api/practice') : demo().dates;
}
export async function dashboard(key:string):Promise<Dashboard> {
  return environment.live ? student('dashboard',key) : structuredClone(demo());
}
export async function student<T=void>(path:string,key:string,body?:unknown):Promise<T> {
  const res=await fetch('/api/student/'+path,{method:body?'POST':'GET',cache:'no-store',
    headers:{'Content-Type':'application/json','X-Student':key},body:body?JSON.stringify(body):undefined});
  if(!res.ok) throw new ApiError(res.status);
  return res.status===204?undefined as T:await res.json();
}
export async function reserve(key:string,id:number,replace?:number) {
  if(environment.live) return student<{state:string}>('book',key,{id,replace});
  const db=demo(), item=db.dates.find(s=>s.id===id);
  if(!item || db.bookings.some(s=>s.id===id) || (replace && !item.available)) throw new ApiError(409);
  if(replace) await withdraw(key,replace);
  const state=item.available?'booked':'waiting';
  if(item.available) item.available--; else item.waiting++;
  db.bookings.push({...item,state});
  db.bookings.sort((a,b)=>a.starts.localeCompare(b.starts));
  return {state};
}
export async function withdraw(key:string,id:number) {
  if(environment.live) return student('cancel/'+id,key,{});
  const db=demo(), item=db.dates.find(s=>s.id===id);
  if(item && db.bookings.some(s=>s.id===id)) {
    if(db.bookings.find(s=>s.id===id)?.state==='waiting') item.waiting--; else item.available++;
    db.bookings=db.bookings.filter(s=>s.id!==id);
  }
}
export function calendar(s:Session) {
  const stamp=(ms:number)=>new Date(ms).toISOString().replace(/[-:]/g,'').split('.')[0]+'Z';
  const start=Date.parse(s.starts);
  const title=s.title.replace(/[\\,;]/g,c=>'\\'+c).replace(/[\r\n]/g,' ');
  const body=['BEGIN:VCALENDAR','VERSION:2.0','PRODID:-//Neelastack//Studio//EN','BEGIN:VEVENT',
    'UID:practice-'+s.id+'@'+location.hostname,'DTSTAMP:'+stamp(Date.now()),'DTSTART:'+stamp(start),
    'DTEND:'+stamp(start+s.minutes*60000),'SUMMARY:'+title,'END:VEVENT','END:VCALENDAR',''].join('\r\n');
  const href=URL.createObjectURL(new Blob([body],{type:'text/calendar'}));
  Object.assign(document.createElement('a'),{href,download:'practice.ics'}).click();
  setTimeout(()=>URL.revokeObjectURL(href),1000);
}

export interface Block {id:number; kind:string; heading:string; body:string; position:number; published:boolean}
export function blocks():Promise<Block[]>{
  return environment.live?api<Block[]>('GET','/api/editorial'):Promise.resolve([]);
}
