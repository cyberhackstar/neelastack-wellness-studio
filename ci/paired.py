"""Disposable two-studio UAT run on a hosted CI runner."""
from argparse import Namespace
import base64
from contextlib import ExitStack
from http.client import HTTPConnection
import json
import os
from pathlib import Path
import subprocess as sp
import sys
import tempfile
import time

ROOT=Path(__file__).resolve().parent.parent
sys.path[:0]=[str(ROOT/'platform'),str(ROOT/'deploy')]
from release import plan
from promote import verify_site, make_target, SERVICES
from unittest.mock import patch
from uat import create


def call(row,path,body=None,headers=None,status=None,method=None):
    c=HTTPConnection('127.0.0.1',row['port'],timeout=15)
    try:
        c.request(method or ('GET' if body is None else 'POST'),'/api/'+path,
                  None if body is None else json.dumps(body),
                  {'Host':row['domain'],'Content-Type':'application/json',**(headers or {})})
        res=c.getresponse()
        raw=res.read()
        if status:
            assert res.status==status,(path,res.status)
            return
        assert res.status in (200,201,204),(row['slug'],path,res.status)
        assert res.getheader('X-Studio-Stage')=='uat'
        if raw:return json.loads(raw)
    finally:c.close()


def start(home,row,stack):
    slug=row['slug']
    project='wellness-'+slug+'-uat'
    file=home/'env'/(slug+'.env')
    original=file.read_text()
    args=Namespace(studio=slug,stage='uat',env_file=file)
    for stage,extra in [('production',''),('uat','RAZORPAY_KEY_ID=rzp_live_fixture'),
                        ('uat','PUSH_PUBLIC_KEY=disabled'),('uat','MANAGED_DOMAIN=wrong.invalid')]:
        file.write_text(original+'\n'+extra+'\n')
        try:plan(Namespace(studio=slug,stage=stage,env_file=file))
        except SystemExit:continue
        raise AssertionError('Accepted incorrect release configuration')
    file.write_text(original+'\nRAZORPAY_KEY_ID=rzp_test_fixture\nRAZORPAY_KEY_SECRET=dummy\nRAZORPAY_WEBHOOK_SECRET='+'x'*40+'\n')
    plan(args)
    file.write_text(original)
    cmd,env,domain,port=plan(args)
    assert domain==row['domain'] and port==row['port']
    for service in ('web','backend','mailbox'):
        container=sp.check_output(['docker','compose','ps','-q',service],text=True).strip()
        image=sp.check_output(['docker','inspect','-f','{{.Image}}',container],text=True).strip()
        sp.run(['docker','tag',image,project+'-'+service+':latest'],check=True)
    stack.callback(sp.run,cmd+['down','-v'],env=env,check=True)
    sp.run(cmd+['up','-d','--no-build'],env=env,check=True)
    return dict(line.split('=',1) for line in original.splitlines() if '=' in line and not line.startswith('#'))


def login(home,row,settings):
    inbox=home/'mail'/('wellness-'+row['slug']+'-uat')/'inbox'
    for _ in range(60):
        try:
            profile=call(row,'profile')
            break
        except (AssertionError,OSError):time.sleep(2)
    else:raise AssertionError(row['slug']+' startup timed out')
    assert profile['fields']['name']==row['name']
    owner={'Authorization':'Basic '+base64.b64encode(('admin:'+settings['ADMIN_PASSWORD']).encode()).decode()}
    assert call(row,'admin/session',{},owner)['role']=='VERIFY'
    admin=call(row,'admin/session',{'code':(inbox/'staff').read_text()},owner)
    assert admin['role']=='OWNER'
    owner['X-Studio']=admin['token']
    call(row,'student/code',{'email':row['email']})
    key=call(row,'student/verify',{'email':row['email'],'code':(inbox/'code').read_text()})['key']
    return owner,{'X-Student':key}


def run():
    assert os.environ.get('GITHUB_ACTIONS')=='true' and os.environ.get('RUNNER_TEMP')
    os.chdir(ROOT)
    with tempfile.TemporaryDirectory(dir=os.environ['RUNNER_TEMP']) as tmp, ExitStack() as stack:
        home=Path(tmp)/".wellness-uat"
        registry=create(home,['lotus.example.invalid','river.example.invalid'],[14181,14182])
        with patch.dict(os.environ, HOME=tmp):
            for slug in ('lotus','river'):
                manifest={'images': {s:'sha256:'+'a'*64 for s in SERVICES}}
                target=make_target('uat',slug,manifest)
                assert set(target.images)==set(SERVICES)
                (ROOT/(target.project+'.json')).unlink()
        rows=registry.records()
        a,b=rows['lotus'],rows['river']
        aa=start(home,a,stack)
        bb=start(home,b,stack)
        for name in ['DB_PASSWORD','ADMIN_PASSWORD','MEDIA_DIRECTORY','POLICY_DIRECTORY']:
            assert aa[name]!=bb[name]
        owner,student=login(home,a,aa)
        other,second=login(home,b,bb)
        for row in (a,b):
            verify_site(Namespace(stage="uat", domain=row["domain"], port=row["port"]))
        print('Paired UAT · two independent owner and student email logins passed',flush=True)
        call(a,'profile',headers={'Host':b['domain']},status=421)
        call(b,'student/dashboard',headers=student,status=401)
        booking={'kind':'challenge','offer':'challenge','batch':'am','name':'Lotus only','phone':'+919876543210','consent':True}
        call(a,'registrations',booking)
        assert len(call(a,'admin/registrations',headers=owner))==1
        assert call(b,'admin/registrations',headers=other)==[]
        call(a,'student/journal',{'day':'2025-01-01','entry':'Lotus only'},student,method='PUT')
        assert len(call(a,'student/routine',headers=student)['notes'])==1
        assert not call(b,'student/routine',headers=second)['notes']
        registry.change('/studios',dict(a,suspended=True))
        booking.update(name='River only',phone='+919876543211')
        call(a,'registrations',booking,status=403)
        call(b,'registrations',booking)
        assert len(call(b,'admin/registrations',headers=other))==1
        assert call(a,'student/dashboard',headers=student)['email']==a['email']
        registry.change('/studios',dict(registry.records()['lotus'],suspended=False))
        call(a,'registrations',booking)
        assert len(call(a,'admin/registrations',headers=owner))==2
        print('Paired UAT · host binding, isolated records, journals, suspension and reactivation passed')


if __name__=='__main__':run()
