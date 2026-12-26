"""Owner-only operations. Public applications never specify a command, file path or port."""
from contextlib import contextmanager
import datetime as dt
import fcntl
import json
import os
from pathlib import Path
import re
import subprocess
from console import MODULES, check, field, number, save, today
from signup import validate


@contextmanager
def locked(registry):
    with (registry.root/'.lock').open('a') as lock:
        fcntl.flock(lock,fcntl.LOCK_EX)
        yield


def read(path, fallback=None):
    if not path.exists():return {} if fallback is None else fallback
    return json.loads(path.read_text())


def inbox(registry):
    return Path(os.environ.get('STUDIO_INBOX') or registry.root/'inbox')


def application(path):
    check(not path.is_symlink() and path.is_file() and path.stat().st_size<=4096)
    raw=read(path)
    return dict(validate(raw),until=str(dt.date.fromisoformat(raw['until'])),token=path.stem)


def verify(domain,token):
    result=subprocess.run(['dig','+short','+time=3','+tries=1','TXT','_neelastack.'+domain+'.'],
                          capture_output=True,text=True,timeout=6,check=True)
    return '"neelastack='+token+'"' in result.stdout.splitlines()


def operations(registry):
    applications=[]
    for item in sorted(inbox(registry).glob('*.json')):
        if not re.fullmatch('[0-9a-f]{48}',item.stem):continue
        try:
            applications.append(application(item))
        except (ValueError,KeyError,OSError,TypeError):
            continue
    return dict(applications=applications,services=read(registry.root/'services.json'),
                plans=plans(),events=read(registry.root/'events.json',[])[-30:][::-1])


def plans():
    available={}
    for plan in ('Essential','Pro'):
        value=os.environ.get('SAAS_'+plan.upper(),'')
        if re.fullmatch(r'plan_[a-zA-Z0-9]+:[1-9][0-9]{0,6}',value):
            available[plan]=int(value.split(':')[1])
    return available


def event(registry,slug,detail):
    file=registry.root/'events.json'
    items=read(file,[])
    items.append(dict(studio=slug,detail=detail,time=dt.datetime.now(dt.timezone.utc).isoformat(timespec='minutes')))
    save(file,items[-500:])


def perform(registry,action,data):
    check(isinstance(data,dict))
    if registry.stage=='uat':
        check(action not in ('/launch','/reminders','/approve'),'Use isolated UAT setup and local mail only')
    if action in ('/approve','/decline','/verify'):
        token=field(data,'token',48)
        check(re.fullmatch('[0-9a-f]{48}',token))
        path=inbox(registry)/(token+'.json')
        row=application(path)
        if action=='/decline':
            path.unlink()
            return
        check(row['until']>=str(today()),'Request expired. Ask the instructor to reapply.')
        try:
            check(verify(row['domain'],token),'TXT record not visible yet. Check the domain and retry.')
        except (OSError,subprocess.SubprocessError):
            raise ValueError('DNS check unavailable. Check dig and the resolver.') from None
        if action=='/verify':
            event(registry,row['slug'],'DNS verified for '+row['domain'])
            return
        check(data.get('confirmed') is True,'Confirm the instructor identity first')
        port=number(data.get('port'),1024,65535)
        check(port not in (4099,4100),'Reserved port')
        registry.change('/studios',dict(row,revision=0,plan='Trial',fee=0,port=port,modules=list(MODULES),
                                       suspended=False,color='#284539',until=str(today()+dt.timedelta(days=13))))
        path.unlink()
        slug=row['slug']
        action='/prepare'
        verified=True
    else:
        verified=False
        slug=field(data,'slug',37)
    row=registry.records().get(slug)
    check(row is not None,'Unknown studio')
    file=registry.root/'services.json'
    services=read(file)
    service=services.setdefault(slug,{})
    if action=='/prepare':
        check(not service.get('provision'),'Already prepared or queued')
        service['provision']='queued'
        if verified:service['verifiedToken']=token
    elif action=='/launch':
        check(service.get('verifiedToken') and service.get('provision')=='ready','Prepare and verify this studio first')
        check(not row['suspended'] and row['until']>=str(today()),'Inactive licence')
        check(data.get('confirmed') is True,'Confirm first deployment')
        service['provision']='launch queued'
    elif action=='/monitor':
        service['monitor']=data.get('enabled') is True
    elif action=='/backup':
        check(service.get('monitor'),'Enable monitoring after deployment')
        service['backupRequested']=True
    elif action=='/reminders':
        service['notify']=data.get('enabled') is True
    elif action=='/subscribe':
        plan=data.get('plan')
        check(plan in plans() and not row['suspended'],'Configure the requested plan')
        check(not service.get('billing') or service['billing'].get('state') in ('expired','cancelled','completed'),
              'A mandate already exists or requires review')
        check(row['plan']=='Trial' or row['until']<str(today()),'Existing paid access is still valid')
        service['billing']=dict(plan=plan,fee=plans()[plan],state='queued',
                                planId=os.environ['SAAS_'+plan.upper()].split(':')[0])
    else:
        raise ValueError('Unknown operation')
    save(file,services)
    event(registry,slug,action[1:]+' requested')
