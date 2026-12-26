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
    el('rows').append(card);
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
