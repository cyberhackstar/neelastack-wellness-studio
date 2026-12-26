// Executed only in the disposable Compose stack in GitHub Actions.
const { chromium } = require('playwright-core');
const assert = require('node:assert/strict');
const base='http://127.0.0.1:8088';
async function check(){
  assert.equal(process.env.GITHUB_ACTIONS,'true');
  const browser=await chromium.launch({channel:'chrome',headless:true});
  try{
    const page=await browser.newPage({viewport:{width:390,height:844}});
    const errors=[];
    page.on('pageerror',e=>errors.push(e.message));
    page.on('response',res=>{
      if(res.url().includes('/api/') && res.status()>=400) errors.push(res.status()+' '+res.url());
    });
    page.setDefaultTimeout(12000);
    const button=name=>page.getByRole('button',{name,exact:true});
    await page.goto(base+'/admin/',{waitUntil:'networkidle'});
    await page.getByLabel('User name').fill('admin');
    await page.getByLabel('Password').fill('ci-only');
    await button('Sign in').click();
    await button('Live studio').click();
    await page.getByText('Studio overview',{exact:true}).waitFor();
    await page.getByText('Announcements, FAQs, testimonials and bio links',{exact:true}).click();
    await page.getByLabel('Heading, question or attribution').fill('Morning workshop');
    await page.locator('textarea[name="body"]').fill('Registration opens this Friday.');
    await page.getByLabel('Publish on save').check();
    await button('Save new item').click();
    await page.getByText('Content saved.',{exact:true}).waitFor();
    await page.getByLabel('Class name').fill('Personal flow');
    await page.getByLabel('Date and time in India').fill(new Date(Date.now()+7*86400000).toISOString().slice(0,16));
    await page.getByLabel(/Private invitation email/).fill('member@example.invalid');
    await page.getByLabel('Private Google Meet or Zoom URL').fill('https://meet.google.com/abc-defg-hij');
    await button('Invite one student').click();
    await page.getByText('Class published.',{exact:true}).waitFor();
    await page.locator('summary').filter({hasText:'Personal flow'}).waitFor();
    const publicDates=await page.request.get(base+'/api/practice');
    assert.equal(publicDates.status(),200);
    assert.doesNotMatch(await publicDates.text(),/Personal flow|member@example|abc-defg/);
    await page.goto(base+'/');
    await page.locator('.notice').filter({hasText:'Morning workshop'}).waitFor();
    await page.goto(base+'/student-login/',{waitUntil:'networkidle'});
    await page.getByLabel('Email address',{exact:true}).fill('member@example.invalid');
    await button('Email my code').click();
    const code=page.getByLabel('Six-digit code');
    await code.waitFor();
    await code.fill(require('node:fs').readFileSync(process.env.RUNNER_TEMP+'/inbox/code','utf8'));
    await button('Sign in').click();
    const invitation=page.locator('article').filter({hasText:'Personal flow'});
    await invitation.getByRole('button',{name:'Accept invitation'}).click();
    await invitation.getByText('Confirmed',{exact:true}).waitFor();
    await page.reload({waitUntil:'networkidle'});
    await invitation.getByText('Confirmed',{exact:true}).waitFor();
    assert.equal(await invitation.locator('a[href*="meet.google.com"]').count(),0);
    await button('Sign out').click();
    await button('Email my code').waitFor();
    assert.equal(await page.evaluate(()=>sessionStorage.getItem('studio-session')===null),true);
    console.log('STARTTLS email login, private reservation, reload and sign-out passed');
    assert.deepEqual(errors,[]);
    console.log('Instructor publishing and private scheduling passed');
  }finally{await browser.close();}
}
check().catch(e=>{console.error(e);process.exitCode=1});
