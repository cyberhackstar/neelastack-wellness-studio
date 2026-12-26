"""Run periodically as the release operator. Uses a different process from the signup site."""
import argparse
import datetime as dt
import fcntl
import http.client
import json
import os
from pathlib import Path
import smtplib
import ssl
import subprocess
from email.message import EmailMessage
from billing import Provider, reconcile
from console import Registry, check, save, today
from operations import locked, read, event, verify
from prepare import prepare

ROOT=Path(__file__).resolve().parent.parent


def update(registry,slug,**changes):
    with locked(registry):
        file=registry.root/'services.json'
        rows=read(file)
        rows[slug].update(changes)
        save(file,rows)


def mail(row,days):
    message=EmailMessage()
    message['From']=os.environ['SAAS_MAIL_FROM']
    message['To']=row['email']
    message['Subject']='Studio licence renewal · '+row['name']
    message.set_content('Your '+row['plan']+' licence for '+row['domain']+' is valid through '+row['until']+
                        ' (India time). Check your renewal status with your studio operator. Do not pay twice if you already have an active mandate.')
    with smtplib.SMTP(os.environ['SAAS_SMTP_HOST'],int(os.environ.get('SAAS_SMTP_PORT','587')),timeout=10) as smtp:
        smtp.starttls(context=ssl.create_default_context())
        smtp.login(os.environ['SAAS_SMTP_USER'],os.environ['SAAS_SMTP_PASSWORD'])
        smtp.send_message(message)


def notify(registry,slug,send=mail):
    with locked(registry):
        row=registry.records()[slug]
        days=(dt.date.fromisoformat(row['until'])-today()).days
        if days not in (7,3,1,0) or row['suspended']:return
        file=registry.root/'services.json'
        services=read(file)
        service=services[slug]
        claim=row['until']+'/'+str(days)
        if not service.get('notify') or claim in service.get('attempts',{}):return
        if send is mail:
            check(all(os.environ.get(k) for k in ('SAAS_MAIL_FROM','SAAS_SMTP_HOST','SAAS_SMTP_USER','SAAS_SMTP_PASSWORD')))
        service.setdefault('attempts',{})[claim]='uncertain'
        save(file,services)
    send(row,days)
    with locked(registry):
        services=read(file)
        services[slug]['attempts'][claim]='sent'
        save(file,services)
        event(registry,slug,'Renewal reminder submitted to mail server')


def health(row):
    connection=http.client.HTTPConnection('127.0.0.1',row['port'],timeout=5)
    try:
        connection.request('GET','/api/profile',headers={'Host':row['domain']})
        response=connection.getresponse()
        check(response.status==200 and response.getheader('X-Studio-Status') in ('active','restricted'))
        check('revision' in json.loads(response.read(524288)))
    finally:
        connection.close()


def backup(registry,slug,folder):
    folder=folder.resolve()
    check(not folder.is_relative_to(ROOT) and not folder.is_relative_to(registry.root))
    folder.mkdir(mode=0o700,parents=True,exist_ok=True)
    check(not folder.stat().st_mode & 0o077)
    subprocess.run(['bash',str(ROOT/'deploy/backup.sh'),'wellness-'+slug+'-'+registry.stage,str(folder)],
                   timeout=3600,check=True,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
    update(registry,slug,backupRequested=False,lastBackup=str(today()))
    with locked(registry):event(registry,slug,'Backup completed and archive contents checked')


def launch(registry,home,row,service):
    slug=row['slug']
    check(registry.stage=='production')
    check(slug in os.environ.get('SAAS_FIRST_DEPLOY','').split(','))
    check(not row['suspended'] and row['until']>=str(today()))
    check(verify(row['domain'],service['verifiedToken']))
    project='wellness-'+slug+'-'+registry.stage
    for args in (['ps','-aq'],['volume','ls','-q']):
        existing=subprocess.check_output(['docker',*args,'--filter','label=com.docker.compose.project='+project],timeout=15)
        check(not existing.strip(),'Existing project requires manual release')
    command=['python3',str(ROOT/'deploy/release.py'),'--studio',slug,'production',str(home/'env'/(slug+'.env'))]
    subprocess.run(command,check=True,capture_output=True,timeout=60)
    # Claim before Docker changes. Never retry an ambiguous deployment.
    update(registry,slug,provision='deployment requires review')
    subprocess.run(command+['--apply'],check=True,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL,timeout=2400)
    health(row)
    update(registry,slug,provision='deployed')
    with locked(registry):event(registry,slug,'First deployment healthy. Check routing before sharing.')


def backend_errors(registry,slug):
    project='wellness-'+slug+'-'+registry.stage
    ids=subprocess.check_output(['docker','ps','-q','--filter','label=com.docker.compose.project='+project,
                                 '--filter','label=com.docker.compose.service=backend'],timeout=10).split()
    check(len(ids)==1)
    lines=subprocess.check_output(['docker','logs','--since','15m','--tail','1000',ids[0].decode()],
                                  stderr=subprocess.STDOUT,timeout=15)
    # Retain only the count, never log contents or student data.
    return sum(b' ERROR ' in line for line in lines.splitlines())


def run(registry,home):
    file=registry.root/'services.json'
    for slug,service in read(file).items():
        row=registry.records().get(slug)
        if not row:continue
        issues=[]
        def attempt(label,task):
            try:
                task()
            except Exception as exc:
                issues.append(label+' ('+type(exc).__name__+')')
        def provision():
            dest=home/'env'
            dest.mkdir(mode=0o700,parents=True,exist_ok=True)
            check(not dest.stat().st_mode & 0o077)
            prepare(registry.root,slug,dest/(slug+'.env'),home/'media')
            update(registry,slug,provision='ready')
            with locked(registry):event(registry,slug,'Environment and media prepared. Configure providers and deploy.')
        if service.get('provision')=='queued':attempt('Setup needs review',provision)
        if service.get('provision')=='launch queued':
            attempt('Launch preflight or deployment failed',lambda:launch(registry,home,row,service))
        if service.get('provision')=='deployment requires review':
            issues.append('Check deployment manually before retrying')
        if service.get('billing'):
            attempt('Billing needs review',lambda:reconcile(registry,slug,Provider()))
        if registry.stage=='production' and service.get('notify'):
            attempt('Reminder needs review',lambda:notify(registry,slug))
        if service.get('monitor'):
            attempt('Studio unavailable',lambda:health(row))
            def logs():
                count=backend_errors(registry,slug)
                update(registry,slug,errors=count)
                if count:issues.append('Backend reported errors')
            attempt('Log check failed',logs)
            if service.get('backupRequested') or service.get('lastBackup')!=str(today()):
                attempt('Backup failed',lambda:backup(registry,slug,home/'backups'))
        if any(v=='uncertain' for v in read(file)[slug].get('attempts',{}).values()):
            issues.append('Confirm reminder delivery with mail provider')
        if issues!=service.get('issues',[]):
            with locked(registry):event(registry,slug,', '.join(issues) or 'Checks recovered')
        update(registry,slug,issues=issues,checked=dt.datetime.now(dt.timezone.utc).isoformat(timespec='minutes'))
        if issues:print(slug,', '.join(issues))


if __name__=='__main__':
    parser=argparse.ArgumentParser()
    parser.add_argument('home',type=Path)
    parser.add_argument('--stage',choices=['uat','production'],default='production')
    args=parser.parse_args()
    home=args.home.resolve()
    check(not home.is_relative_to(ROOT),'Store operations data outside Git')
    registry=Registry(home/'registry',args.stage)
    with (registry.root/'.worker').open('a') as lock:
        fcntl.flock(lock,fcntl.LOCK_EX|fcntl.LOCK_NB)
        run(registry,home)
