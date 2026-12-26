const form=document.querySelector('form');
form.onsubmit=async event=>{
  event.preventDefault();
  const button=form.querySelector('button');
  button.disabled=true;
  try{
    const data=Object.fromEntries(new FormData(form));
    data.consent=form.elements.consent.checked;
    const response=await fetch('/apply',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(data)});
    const result=await response.json();
    if(!response.ok)throw Error(result);
    form.reset();form.hidden=true;
    for(const key of ['host','value'])document.getElementById(key).value=result[key];
    document.getElementById('until').textContent=result.until;
    const section=document.getElementById('received');
    section.hidden=false;section.focus();
  }catch(error){form.querySelector('.error').textContent=error.message;}
  finally{button.disabled=false;}
};
