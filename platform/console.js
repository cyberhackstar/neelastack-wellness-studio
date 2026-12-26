'use strict';
const el=id=>document.getElementById(id);
let key='', model, revision=0;
const money=n=>'₹'+n.toLocaleString('en-IN');
function node(tag,text){
  const element=document.createElement(tag);
  element.textContent=text;
  return element;
}
async function request(path,data){
  const current=key;
  const response=await fetch(path,{method:data?'POST':'GET',headers:{Authorization:'Bearer '+key,'Content-Type':'application/json'},body:JSON.stringify(data)});
  const result=await response.json();
  if(!response.ok)throw Error(result);
  if(current!==key)return;
  model=result;
  el('login').hidden=true;
  el('dashboard').hidden=el('logout').hidden=false;
  el('status').textContent='';
  render();
}
function render(){
  document.querySelector('header span').textContent='Studio administration · '+model.stage.toUpperCase();
  el('applications').hidden=model.stage==='uat';
  renderRequests();
  const rows=model.studios;
  const metrics=el('metrics');
  metrics.replaceChildren();
  for(const [name,value] of [['Active licences',rows.filter(r=>r.state==='Active').length],['Trials',rows.filter(r=>r.state==='Trial').length],
    ['Expiring in 7 days',rows.filter(r=>r.days>=0&&r.days<=7&&!r.suspended).length],
    ['Monthly recurring',money(model.monthly)],['Received this month',money(model.collected)]]){
    const box=node('div',name);
    box.append(node('b',value));
    metrics.append(box);
  }
  el('rows').replaceChildren();
  for(const row of rows){
    if(el('filter').selectedIndex && row.state!==el('filter').value)continue;
    if(![row.name,row.slug,row.domain,row.instructor].join(' ').toLowerCase().includes(el('search').value.toLowerCase().trim()))continue;
    const card=node('article',''),info=node('div',''),date=node('div',row.plan+' · '+money(row.fee)+'/mo');
    info.append(node('strong',row.name),node('small',row.instructor+' · '+row.domain));
    date.append(node('small','Through '+row.until));
    const state=node('span',row.state);
    state.className=row.state;
    const edit=node('button','Manage');
    edit.onclick=()=>openStudio(row);
    card.append(info,date,state,edit);
    el('rows').append(card,operationPanel(row));
  }
  if(!el('rows').children.length)el('rows').append(node('p',rows.length?'No matching studios.':'Add a studio to begin onboarding.'));
  el('record').disabled=!rows.length;
  el('receipts').replaceChildren();
  for(const item of model.receipts){
    const line=node('article','');
    line.append(node('strong',item.slug),node('span',item.date),node('span',item.reference),node('b',money(item.amount)));
    el('receipts').append(line);
  }
}
function openStudio(row){
  const form=el('studio');
  form.reset();
  form.querySelector('.error').textContent='';
  revision=row?.revision||0;
  el('title').textContent=row?'Manage studio':'New studio';
  el('identity').textContent=row?'Deployment identity is locked. Local brand settings override defaults.':'Reserve a dedicated deployment. Configure DNS and deploy separately.';
  const trial=new Date(Date.parse(model.today)+13*86400000).toISOString().slice(0,10);
  for(const field of form.elements){
    if(!field.name)continue;
    if(field.type==='checkbox')field.checked=!!row?.suspended;
    else if(row)field.value=row[field.name];
    else if(field.name==='until')field.value=trial;
    field.disabled=!!row&&['slug','port','email','domain'].includes(field.name);
  }
  for(const box of form.querySelectorAll('fieldset input'))box.checked=row?row.modules.includes(box.value):true;
  el('editor').showModal();
}
el('record').onclick=()=>{
  const form=el('receipt');
  form.reset();
  form.querySelector('.error').textContent='';
  form.elements.slug.replaceChildren(...model.studios.map(r=>new Option(r.name+' · '+r.slug,r.slug)));
  form.elements.date.max=form.elements.date.value=model.today;
  el('payment').showModal();
};
for(const button of document.querySelectorAll('.close'))button.onclick=()=>button.closest('dialog').close();
for(const id of ['receipt','studio','login'])el(id).onsubmit=async e=>{
  e.preventDefault();
  const form=e.target,button=e.submitter||form.querySelector('button:last-child');
  const note=form.querySelector('.error')||el('status');
  button.disabled=true;
  try{
    if(id==='login'){
      key=el('key').value.trim();el('key').value='';
      await request('/overview');
    }else{
      const data={};
      for(const field of form.elements)if(field.name)data[field.name]=field.type==='checkbox'?field.checked:field.type==='number'?field.valueAsNumber:field.value;
      if(id==='studio'){
        data.revision=revision;
        data.modules=Array.from(form.querySelectorAll('fieldset input:checked'),b=>b.value);
        if(data.suspended&&!confirm('Restrict this studio now? Current students keep access.'))return;
      }
      await request(id==='studio'?'/studios':'/receipts',data);
      form.closest('dialog').close();
      el('status').textContent=id==='studio'?'Licence saved. Check deployment and domain routing before sharing.':'Payment recorded.';
    }
  }catch(error){note.textContent=error.message;}
  finally{button.disabled=false;}
};
el('search').oninput=el('filter').onchange=render;
el('new').onclick=()=>openStudio();
el('refresh').onclick=()=>request('/overview').catch(error=>el('status').textContent=error.message);
el('logout').onclick=()=>{key='';location.reload();};
let idle;
function arm(){clearTimeout(idle);idle=setTimeout(()=>{if(key)location.reload();},900000);}
for(const event of ['keydown','pointerdown'])document.addEventListener(event,arm);

function action(title,path,body,message){
  const button=node('button',title);
  button.type='button';
  button.onclick=async()=>{
    if(message&&!confirm(message))return;
    button.disabled=true;
    try{
      await request(path,typeof body==='function'?body():body);
      el('status').textContent=path==='/verify'?'DNS record confirmed.':'Updated. Refresh to check worker results.';
      el('status').scrollIntoView({block:'nearest'});
    }catch(error){el('status').textContent=error.message;el('status').scrollIntoView({block:'nearest'});}
    finally{button.disabled=false;}
  };
  return button;
}
function renderRequests(){
  el('count').textContent='· '+model.applications.length;
  el('requests').replaceChildren();
  for(const r of model.applications){
    const box=node('div','');
    box.className='request';
    const port=node('input','');
    port.type='number';port.placeholder='Free port';port.min='1024';port.max='65535';
    port.setAttribute('aria-label','Loopback port for '+r.slug);
    const controls=node('div','');controls.className='line';
    controls.append(port,action('Verify DNS','/verify',{token:r.token}),
      action('Approve trial','/approve',()=>({token:r.token,port:port.valueAsNumber,confirmed:true}),
        'Have you confirmed the owner and email, and reserved the port? This starts a 14-day trial and queues setup.'),
      action('Decline','/decline',{token:r.token},'Delete this request?'));
    box.append(node('strong',r.name+' · '+r.slug),node('p',r.instructor+' · '+r.email),
      node('p',r.domain+' · Verify through '+r.until),controls);
    el('requests').append(box);
  }
  el('events').replaceChildren();
  for(const e of model.events)el('events').append(node('p',e.time+' · '+e.studio+' · '+e.detail));
}
function operationPanel(row){
  const slug=row.slug,s=model.services[slug]||{};
  const panel=node('details',''),buttons=node('div','');
  buttons.className='line';
  const problems=s.issues||[];
  const stale=s.checked&&Date.now()-Date.parse(s.checked)>3600000;
  const label=node('summary','Operations · '+slug+' · '+(s.provision||'Existing installation')+
    (stale?' · Checks overdue':'')+(problems.length?' · '+problems.length+' alerts':''));
  if(stale||problems.length)label.className='error';
  panel.append(label,node('p','Last check · '+(s.checked||'Pending')+' · Last backup · '+(s.lastBackup||'None recorded')));
  for(const issue of problems)panel.append(node('p',issue));
  if(!s.provision)buttons.append(action('Prepare new installation','/prepare',{slug},'Only for a new studio. Existing environment files will be preserved.'));
  if(s.verifiedToken&&s.provision==='ready'&&!row.suspended){
    buttons.append(action('Queue first deployment','/launch',{slug,confirmed:true},
      'Launch a new production installation on the next worker run? Confirm credentials, release revision, domain and port are approved.'));
  }
  if(s.errors!==undefined)panel.append(node('p','Backend errors in recent logs · '+s.errors));
  buttons.append(action(s.monitor?'Pause checks and backups':'Enable checks and daily backups','/monitor',{slug,enabled:!s.monitor},
    s.monitor?'Stop scheduled monitoring and backups?':'Confirm this studio is deployed and its backup location has sufficient space.'));
  if(s.monitor&&!s.backupRequested)buttons.append(action('Queue backup','/backup',{slug}));
  if(model.stage==='production')buttons.append(action(s.notify?'Stop renewal reminders':'Enable renewal reminders','/reminders',{slug,enabled:!s.notify},
    s.notify?'Stop renewal emails?':'Enable emails to the verified owner at 7, 3, 1 and 0 days before expiry?'));
  panel.append(buttons);
  const bill=s.billing;
  if(bill){
    panel.append(node('p',bill.plan+' · '+money(bill.fee)+'/month · '+bill.state+' · '+(bill.mode||'awaiting worker')));
    if(bill.url){
      const input=node('input','');input.value=bill.url;input.readOnly=true;
      input.setAttribute('aria-label','Private payment link for '+slug);
      input.onclick=()=>input.select();
      panel.append(node('p','Share only with the verified owner. Authorisation is required.'),input);
    }
  }
  if(!row.suspended&&(row.plan==='Trial'||row.until<model.today)&&(!bill||['completed','cancelled','expired'].includes(bill.state))){
    for(const [plan,fee] of Object.entries(model.plans)){
      panel.append(action('Create '+plan+' link · '+money(fee)+'/mo','/subscribe',{slug,plan},
        'Request a Razorpay authorisation link for 12 monthly payments of '+money(fee)+'? This does not charge the instructor.'));
    }
  }
  return panel;
}
