const {chromium}=require('playwright-core');
const assert=require('node:assert/strict');
const base='http://127.0.0.1:4099';
(async()=>{
 const browser=await chromium.launch({channel:'chrome'});
 try{
 const page=await browser.newPage({viewport:{width:390,height:844}});
 page.setDefaultTimeout(12000);
 const errors=[];
 page.on('pageerror',e=>errors.push(e.message));
 assert.equal((await page.request.get(base+'/overview')).status(),401);
 await page.goto('http://127.0.0.1:4100/');
 for(const [name,value] of Object.entries({instructor:'Maya',name:'River Yoga',slug:'river',email:'owner@example.com',domain:'river.example.com'}))
   await page.locator('input[name='+name+']').fill(value);
 await page.locator('input[name=consent]').check();
 await page.getByRole('button',{name:'Request a trial'}).click();
 await page.locator('#received').waitFor();
 assert.equal(await page.locator('#host').inputValue(),'_neelastack.river.example.com');
 assert.equal((await page.request.get('http://127.0.0.1:4100/overview')).status(),404);
 await page.goto(base);
 const click=name=>page.getByRole('button',{name,exact:true}).click();
 const field=name=>page.getByLabel(name,{exact:true});
 await field('Operator key').fill(process.env.STUDIO_OPERATOR_KEY);
 await click('Unlock dashboard');
 await page.locator('#applications summary').click();
 await page.getByText('River Yoga · river',{exact:true}).waitFor();
 page.once('dialog',d=>d.accept());
 await click('Decline');
 await page.locator('#requests .request').waitFor({state:'detached'});
 await click('+ Add studio');
 for(const [name,value] of Object.entries({'Studio ID':'lotus','Studio name':'Lotus Yoga','Owner email':'owner@example.com','Instructor':'Maya','Loopback port':'4181','Custom domain':'lotus.example.com'}))await field(name).fill(value);
 await click('Save studio');
 await click('Manage');
 await page.locator('#studio select[name="plan"]').selectOption('Pro');
 await field('Monthly fee in ₹').fill('2500');
 await field('Staff accounts').uncheck();
 await click('Save studio');
 await page.locator('#rows').getByText('Active',{exact:true}).waitFor();
 await click('Record payment');
 await field('Amount received in ₹').fill('2500');
 await field('Unique receipt reference').fill('UT-01');
 await click('Save payment');
 await page.getByText('UT-01').waitFor();
 assert.equal(await page.locator('#metrics b').last().innerText(),'₹2,500');
 await click('Manage');
 await field('Suspend new business and restrict admin changes').check();
 page.once('dialog',d=>d.accept());
 await click('Save studio');
 await page.locator('#rows').getByText('Suspended',{exact:true}).waitFor();
 assert.equal(await page.locator('#metrics b').nth(3).innerText(),'₹0');
 await page.getByText('UT-01').waitFor();
 for(const width of [390,1366]){
   await page.setViewportSize({width,height:850});
   assert.ok(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth));
 }
 await click('Lock');
 await field('Operator key').waitFor();
 assert.deepEqual(errors,[]);
 console.log('Studio onboarding, licence update, receipts, suspension and screen widths passed');
 }finally{await browser.close();}
})().catch(e=>{console.error(e);process.exitCode=1});
