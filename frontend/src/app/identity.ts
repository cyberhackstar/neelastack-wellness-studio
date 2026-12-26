import { BRAND, PROGRAMMES, NEEDS, PLANS } from './brand';
import { environment } from '../environments/environment';
export interface Profile {revision:number;fields:Record<string,string>}
export const identity:Profile={revision:0,fields:{}};
export const licence={active:true,modules:new Set(['team','automation','promotions','push'])};
export const preview={active:false};
export async function configure(){
  if(!environment.live) return;
  const draft=(window.frameElement as (Element & {studioDraft?:Profile})|null)?.studioDraft;
  if(draft && new URLSearchParams(location.search).has('studio-preview')){
    preview.active=true;
    Object.assign(identity,draft);
    const prevent=(event:Event)=>{event.preventDefault();event.stopImmediatePropagation();};
    for(const name of ['click','auxclick','submit','dragstart'])document.addEventListener(name,prevent,true);
    document.addEventListener('keydown',event=>{if(['Enter',' '].includes(event.key))prevent(event);},true);
  }else{
  const res=await fetch('/api/profile',{cache:'no-store',signal:AbortSignal.timeout(8000)});
  if(!res.ok) throw Error('Studio unavailable');
  licence.active=res.headers.get('X-Studio-Status')!=='restricted';
  const enabled=res.headers.get('X-Studio-Modules');
  if(enabled!==null)licence.modules=new Set(enabled.split(','));
  Object.assign(identity,await res.json());
  }
  const f=identity.fields;
  for(const k of ['name','fullName','instructor','languages','tagline','headline','emphasis','logo'] as const)
    if(f[k]) BRAND[k]=f[k];
  BRAND.firstName=BRAND.instructor.trim().split(/\s+/)[0];
  BRAND.demo=f['published']!=='yes';
  for(const k of ['forest','terra','ivory','sage','sand','ink']) if(f[k]) document.documentElement.style.setProperty('--'+k,f[k]);
  if(f['terra']) document.documentElement.style.setProperty('--terra-ink',f['terra']);
  for(const k of Object.keys(BRAND.photos) as (keyof typeof BRAND.photos)[])
    if(f[k]) BRAND.photos[k]=f[k];
  if(f['hero'] && !f['heroSmall']) BRAND.photos.heroSmall=f['hero'];
  const c=BRAND.challenge;
  if(f['start']){
    c.start=f['start'];
    c.startLabel=new Date(c.start+'T00:00:00+05:30').toLocaleDateString('en-IN',{weekday:'long',year:'numeric',month:'long',day:'numeric',timeZone:'Asia/Kolkata'});
  }
  if(f['minutes']) c.minutes=Number(f['minutes']);
  for(const b of c.batches) if(f[b.id]){
    [b.hour,b.minute]=f[b.id].split(':').map(Number);
    b.label=f[b.id]+' IST';
  }
  for(const p of PLANS){
    p.monthly=Number(f['monthly_'+p.name]||p.monthly);
    if(f['features_'+p.name])p.items=f['features_'+p.name].split('\n').filter(Boolean);
  }
  for(const p of PROGRAMMES){
    for(const k of ['level','duration','format','language','schedule','unit','equipment','suits'] as const)
      if(f[k+'_'+p.slug])p[k]=f[k+'_'+p.slug];
    for(const k of ['learn','curriculum'] as const)
      if(f[k+'_'+p.slug])p[k]=f[k+'_'+p.slug].split('\n').filter(Boolean);
    p.name=f['title_'+p.slug]||p.name;
    p.short=f['summary_'+p.slug]||p.short;
    p.price=Number(f['price_'+p.slug]||p.price);
    if(f['photo_'+p.slug]){
      for(const n of NEEDS) if(n.photo===p.photo) n.photo=f['photo_'+p.slug];
      p.photo=f['photo_'+p.slug];
    }
  }
  document.querySelector('meta[name=description]')?.setAttribute('content',BRAND.tagline);
  if(preview.active)return;
  try{
    const params=new URLSearchParams(location.search);
    if(!location.pathname.startsWith('/admin') && (!sessionStorage.getItem('campaign') || params.has('utm_source') || params.has('ref'))){
      const attr={source:params.get('utm_source')||(params.has('ref')?'referral':'direct'),campaign:params.get('utm_campaign'),referrer:params.get('ref')};
      const previous=sessionStorage.getItem('campaign');
      sessionStorage.setItem('campaign',JSON.stringify(attr));
      if(previous!==JSON.stringify(attr))void fetch('/api/visit',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({source:attr.source,campaign:attr.campaign})}).catch(()=>{});
    }
  }catch{ /* Attribution is optional */ }
  if('serviceWorker' in navigator) void navigator.serviceWorker.register('/sw.js').catch(()=>{});
}
