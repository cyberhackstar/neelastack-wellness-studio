import {Library} from './library';
import {Component,signal,output,HostListener} from '@angular/core';
import {FormsModule} from '@angular/forms';
import {identity,Profile,licence} from './identity';
import {BRAND,PROGRAMMES,PLANS} from './brand';
import {api,ApiError} from './api';

interface Promotion {
  tag:string;headline:string;caption:string;destination:string;coupon:string|null;
  starts:string;ends:string;published:boolean;live?:boolean;
}
@Component({selector:'studio-settings',imports:[Library,FormsModule],templateUrl:'./settings.html'})
export class Settings {
  identity=identity;
  enabled=licence.modules;
  pending=output<boolean>();
  dirty=signal(false);
  changed(){this.dirty.set(true);this.pending.emit(true);this.note.set('');}
  @HostListener('window:beforeunload',['$event'])
  protect(event:BeforeUnloadEvent){if(this.dirty())event.preventDefault();}
  ready(keys:string[]){return keys.every(key=>String(this.fields[key]??'').trim());}
  checklist=[
    {title:'Studio identity',section:0,keys:['name','fullName','instructor','headline']},
    {title:'Photography',section:2,keys:['hero','portrait']},
    {title:'Class schedule',section:3,keys:['am','pm','minutes','start']},
    {title:'Policies',section:-1,keys:['privacy','terms','refunds','wellness']}
  ];
  completed(){return this.checklist.filter(item=>this.ready(item.keys)).length;}
  jump(i:number){
    const section=document.getElementById('profile-'+(i<0?this.sections.length-1:i)) as HTMLDetailsElement;
    section.open=true;
    section.querySelector('summary')?.focus();
    section.scrollIntoView({block:'start'});
  }
  desktop=signal(false);
  showPreview(dialog:HTMLDialogElement,frame:HTMLIFrameElement){
    const draft=this.snapshot();
    for(const key of Object.keys(draft.fields)){
      if(/^(hero|heroSmall|portrait|challenge|finale|logo|photo_.+)$/.test(key) &&
          !/^(https:\/\/[a-zA-Z0-9.-]+\/|\/api\/photos\/studio_)/.test(draft.fields[key])){
        delete draft.fields[key];
      }
    }
    if(!/^\d{4}-\d{2}-\d{2}$/.test(draft.fields['start']??''))delete draft.fields['start'];
    Object.assign(frame,{studioDraft:draft});
    dialog.showModal();
    frame.src='/?studio-preview=1';
  }
  clearPreview(frame:HTMLIFrameElement){
    Object.assign(frame,{studioDraft:undefined});
    frame.src='about:blank';
  }
  snapshot():Profile{
    const fields=Object.fromEntries(Object.entries(this.fields).map(([k,v])=>[k,String(v??'').trim()]).filter(([,v])=>v));
    if(this.rewards)fields['rewards']='yes';else delete fields['rewards'];
    if(this.published)fields['published']='yes';else delete fields['published'];
    return {revision:identity.revision,fields};
  }
  contrast(a:string,b:string){
    function luminance(color:string){
      return [1,3,5].reduce((total,i,index)=>{
        const v=parseInt(color.slice(i,i+2),16)/255;
        return total+[.2126,.7152,.0722][index]*(v<=.04045?v/12.92:((v+.055)/1.055)**2.4);
      },0);
    }
    const x=luminance(a),y=luminance(b);
    return (Math.max(x,y)+.05)/(Math.min(x,y)+.05);
  }
  lowContrast(){return ['ink','forest','terra'].filter(k=>this.contrast(this.fields[k],this.fields['ivory'])<4.5);}
  delivery=signal<{ready:boolean;options:{challenge:boolean;recovery:boolean;interest:boolean};stats:{due:number;sent:number;uncertain:number}}|null>(null);
  deliveryNote=signal('');
  async deliverySettings(save=false){
    try{
      if(save)await api('PUT','/api/admin/followups',this.delivery()?.options);
      this.delivery.set(await api('GET','/api/admin/followups'));
      this.deliveryNote.set(save?'Preferences saved.':'');
    }catch{this.deliveryNote.set('Could not load or save preferences. Check email and site configuration.');}
  }
  offer={code:'',percent:10,starts:'',ends:''};
  programmes=PROGRAMMES;
  fresh():Promotion{return {tag:'',headline:'',caption:'',destination:'challenge',coupon:null,starts:'',ends:'',published:false};}
  promo=this.fresh();
  editing=false;
  marketing=signal('');
  saving=signal(false);
  editPromo(p?:Promotion){
    this.editing=!!p;this.promo=p?{...p}:this.fresh();this.marketing.set('');
  }
  link(tag:string){return location.origin+'/link-in-bio/?utm_source=instagram&utm_campaign='+encodeURIComponent(tag);}
  async copyLink(tag:string){
    try{await navigator.clipboard.writeText(this.link(tag));this.marketing.set('Campaign link copied.');}
    catch{this.marketing.set('Select the link and copy it manually.');}
  }
  async updateMarketing(promo?:Promotion){
    if(this.saving())return;
    if(promo && !this.editing && this.stats()?.promotions.some(p=>p.tag===promo.tag)){
      this.marketing.set('That campaign already exists. Choose Edit to update it.');return;
    }
    this.saving.set(true);
    try{
      if(promo){
        const {live,...body}=promo;
        await api('PUT','/api/admin/promotions',body);
        this.editPromo();
      }else await api('PUT','/api/admin/reward-target/'+this.stats()?.target);
      this.stats.set(await api('GET','/api/admin/growth'));
      this.marketing.set(promo?'Campaign saved.':'Reward target saved.');
    }catch{this.marketing.set('Could not save. Check the target, dates and coupon validity for the entire campaign.');}
    finally{this.saving.set(false);}
  }
  stats=signal<{promotions:Promotion[];target:number;earned:number;offers:{code:string;uses:number;percent:number;starts:string|null;ends:string}[];campaigns:{source:string;campaign:string;hits:number;registrations:number;orders:number;paid:number;net:number}[]}|null>(null);
  async growth(method='GET',code=''){
    if(method==='DELETE' && !confirm('Disable the coupon and remove all campaigns using it?'))return;
    try{
      if(method!=='GET') await api(method,'/api/admin/offer'+code,method==='POST'?{...this.offer,starts:this.offer.starts||null}:undefined);
      this.stats.set(await api('GET','/api/admin/growth'));
    }catch{this.note.set('Check the discount code, percentage and date.');}
  }
  staff=signal<{username:string;email:string;role:string}[]>([]);
  user={username:'',email:'',role:'SALES',password:''};
  async team(method='GET',name=''){
    try{
      if(method!=='GET') await api(method,'/api/admin/staff'+name,method==='POST'?this.user:undefined);
      this.staff.set(await api('GET','/api/admin/staff'));
      this.user.password='';
    }catch{this.note.set('Could not update staff. Check username, password and email.');}
  }
  fields:Record<string,string>={
    name:BRAND.name,fullName:BRAND.fullName,instructor:BRAND.instructor,tagline:BRAND.tagline,
    languages:BRAND.languages,headline:BRAND.headline,emphasis:BRAND.emphasis,
    sage:'#cedacb',sand:'#ede3d5',ink:'#292d29',forest:'#263f35',terra:'#8f5238',ivory:'#faf8f3',start:BRAND.challenge.start,minutes:String(BRAND.challenge.minutes),
    am:'07:00',pm:'18:30',...identity.fields
  };
  target=signal('');
  selectPhoto(path:string){this.changed();this.fields[this.target()]=path;this.target.set('');}
  themes=[
    ['AĀRA','#263f35','#8f5238','#faf8f3','#cedacb','#ede3d5','#292d29'],
    ['Sandstone','#55392b','#924527','#fff9ef','#f3dfc7','#f4eada','#3c3028'],
    ['Serenity','#493960','#734783','#faf8ff','#e7e0f5','#f1eaf7','#32293e'],
    ['Botanical','#164734','#426330','#f6faef','#d6e8c9','#e9efd8','#20372c'],
    ['Indigo','#253b62','#865429','#f7f9fd','#dde6f4','#e3e9f2','#1f2b43'],
    ['Rosewood','#682e43','#894138','#fff8f5','#f2dade','#f0e5de','#402f35'],
    ['Monsoon','#125450','#7a4d26','#f7fbfa','#cfe6df','#deeae7','#183532'],
    ['Midnight','#f2d39a','#efb780','#171a20','#27333a','#242730','#f7f1e6']
  ];
  palette=['forest','terra','ivory','sage','sand','ink'];
  apply(t:string[]){this.changed();this.palette.forEach((k,i)=>this.fields[k]=t[i+1]);}
  active(t:string[]){return this.palette.every((k,i)=>this.fields[k]===t[i+1]);}
  rewards=this.fields['rewards']==='yes';
  published=this.fields['published']==='yes';
  sections=[
    {name:'Studio identity',inputs:[['name','Wordmark'],['fullName','Studio name'],['instructor','Instructor name'],['tagline','Tagline'],['languages','Teaching languages'],['headline','Headline'],['emphasis','Italic line']]},
    {name:'Palette',inputs:[['forest','Primary','color'],['terra','Accent','color'],['ivory','Background','color'],['sage','Highlight','color'],['sand','Secondary','color'],['ink','Body text','color']]},
    {name:'Photography and logo',inputs:['logo','hero','heroSmall','portrait','challenge','finale'].map((k,i)=>[k,['Logo','Hero','Mobile hero','Instructor portrait','Challenge','Closing portrait'][i]+' image','url'])},
    {name:'Challenge schedule · IST',inputs:[['start','Start date','date'],['minutes','Duration in minutes','number'],['am','First batch','time'],['pm','Second batch','time']]},
    ...PLANS.map(p=>({name:p.name+' membership',inputs:[['monthly_'+p.name,'Monthly price in rupees','number'],['features_'+p.name,'Benefits · one per line','textarea']]})),
    ...PROGRAMMES.map(p=>({name:p.name,inputs:[['title_'+p.slug,'Programme title'],['price_'+p.slug,'Price in rupees','number'],['summary_'+p.slug,'Summary','textarea'],['photo_'+p.slug,'Programme image','url'],...['level','duration','format','language','schedule','unit','equipment','suits','learn','curriculum'].map(k=>[k+'_'+p.slug,k+(['learn','curriculum'].includes(k)?' · one per line':''),'textarea'])]})),
    {name:'Policies',inputs:['privacy','terms','refunds','wellness'].map(k=>[k,k+' policy','textarea'])}
  ];
  constructor(){
    if(this.enabled.has('automation'))void this.deliverySettings();
    if(this.enabled.has('team'))void this.team();
    void this.growth();
    for(const p of PLANS){
      this.fields['monthly_'+p.name]??=String(p.monthly);
      this.fields['features_'+p.name]??=p.items.join('\n');
    }
    for(const p of PROGRAMMES){
      for(const k of ['level','duration','format','language','schedule','unit','equipment','suits','learn','curriculum'] as const){
        const v=p[k];
        this.fields[k+'_'+p.slug]??=Array.isArray(v)?v.join('\n'):v;
      }
      this.fields['price_'+p.slug]??=String(p.price);
      this.fields['title_'+p.slug]??=p.name;
      this.fields['summary_'+p.slug]??=p.short;
    }
  }
  busy=signal(false); note=signal('');
  async save(){
    if(this.busy()) return;
    this.busy.set(true);
    try{
      const draft=this.snapshot();
      if(this.published && this.completed()!==this.checklist.length){
        this.note.set('Complete the setup checklist before removing demo notices.');
        return;
      }
      const result=await api<Profile>('PUT','/api/admin/profile',draft);
      Object.assign(identity,result);
      if(JSON.stringify(this.snapshot().fields)!==JSON.stringify(draft.fields)){
        this.note.set('Earlier edits published. Your latest changes are still unsaved.');return;
      }
      this.dirty.set(false);this.pending.emit(false);
      this.note.set('Published. Open the website in a new tab to review.');
    }catch(e){
      this.note.set(e instanceof ApiError && e.status===409?'Settings changed elsewhere. Reload before editing.':'Check the fields, image URLs and required launch information.');
    }finally{this.busy.set(false);}
  }
}