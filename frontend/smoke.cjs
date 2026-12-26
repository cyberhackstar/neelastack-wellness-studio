const { chromium } = require('playwright-core');
const assert = require('node:assert/strict');
const { mkdirSync } = require('node:fs');

(async () => {
  const browser = await chromium.launch({channel:'chrome', headless:true});
  try {
    const page=await browser.newPage();
    const errors=[];
    page.on('pageerror', err=>errors.push(err.message));
    page.setDefaultTimeout(10000);
    mkdirSync('screenshots',{recursive:true});
    for(const width of [360,390,430,768,1440]) {
      await page.setViewportSize({width,height:850});
      await page.goto('http://127.0.0.1:4201/');
      await page.locator('.hero-media img').evaluate(img=>img.decode());
      await page.evaluate(()=>document.fonts.ready);
      await page.locator('.needs button').first().click();
      await page.locator('.match h3').waitFor();
      await page.evaluate(()=>window.scrollTo({top:0,behavior:'instant'}));
      await page.screenshot({path:'screenshots/home-'+width+'.png'});
      const overflow=await page.evaluate(()=>document.documentElement.scrollWidth-innerWidth);
      assert.ok(overflow<=1,'Homepage horizontal overflow at '+width+': '+overflow);
    }
    await page.setViewportSize({width:390,height:850});
    await page.locator('.burger').click();
    await page.waitForFunction(()=>document.activeElement===document.querySelector('#nav a'));
    await page.keyboard.press('Escape');
    assert.equal(await page.locator('.burger').getAttribute('aria-expanded'),'false');
    assert.ok(await page.locator('.burger').evaluate(el=>document.activeElement===el));
    await page.locator('a[href*="student-login?class="]').first().click();
    await page.getByText('Coming up',{exact:true}).waitFor();
    const button=name=>page.getByRole('button',{name,exact:true}).first();
    await button('Reserve free').click();
    await page.getByText('Your place is reserved.',{exact:true}).waitFor();
    await page.evaluate(()=>window.scrollTo({top:0,behavior:'instant'}));
    await page.screenshot({path:'screenshots/student.png',fullPage:true});
    await button('Reschedule').click();
    assert.ok(await button('Class full').isDisabled());
    await button('Move here').click();
    await button('Reserve free').waitFor();
    await button('Cancel').click();
    await button('Confirm cancellation').click();
    await page.getByText('Reservation cancelled.',{exact:true}).waitFor();
    await button('Join waitlist').click();
    await page.getByText(/You’re on the waitlist/).waitFor();
    assert.ok(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+1),'Student horizontal overflow');
    await page.evaluate(()=>{window.print=()=>{};});
    await button('Print receipt').click();
    await page.emulateMedia({media:'print'});
    await page.getByText('Sample receipt',{exact:true}).waitFor();
    await page.emulateMedia({media:'screen'});
    await page.goto('http://127.0.0.1:4201/admin/');
    await button('Open demo studio').click();
    for(const width of [390,1440]){
      await page.setViewportSize({width,height:900});
      await page.evaluate(()=>document.fonts.ready);
      await page.screenshot({path:'screenshots/dashboard-'+width+'.png'});
    }
    await page.setViewportSize({width:390,height:850});
    await button('Payments').click();
    await page.getByLabel('Search payments').fill('DEMO1');
    await page.getByText(/order_DEMO1/).waitFor();
    const download=page.waitForEvent('download');
    await button('Export payments').click();
    assert.equal((await download).suggestedFilename(),'studio-payments.csv');
    assert.deepEqual(errors,[]);
    console.log('Mobile and desktop demo smoke checks passed');
    if(process.env.GITHUB_ACTIONS==='true'){
      require('node:child_process').execFileSync('bash',[require('node:path').resolve(__dirname,'../platform/check.sh')],{stdio:'inherit'});
    }
  } finally { await browser.close(); }
})().catch(error=>{console.error(error);process.exitCode=1;});
