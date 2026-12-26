"""Prepare two isolated, non-indexable trial studios. Does not start containers."""
import argparse
import datetime as dt
import os
from pathlib import Path
import subprocess
import tempfile
from console import Registry, today, check, MODULES
from prepare import prepare
from operations import locked


def inbox(folder):
    if folder.exists():
        check(all((folder/f).is_file() for f in ('cert/server.key','cert/server.crt','test.p12')), 'Incomplete test inbox')
        return
    folder.parent.mkdir(parents=True,exist_ok=True,mode=0o700)
    with tempfile.TemporaryDirectory(dir=folder.parent) as tmp:
        root=Path(tmp)
        (root/'cert').mkdir()
        (root/'inbox').mkdir()
        subprocess.run(['openssl','req','-x509','-newkey','rsa:2048','-nodes','-days','90','-subj','/CN=mailbox',
                        '-addext','subjectAltName=DNS:mailbox','-keyout','cert/server.key','-out','cert/server.crt'],
                        cwd=root,check=True,capture_output=True)
        subprocess.run(['keytool','-importcert','-noprompt','-alias','mailbox','-file','cert/server.crt',
                        '-keystore','test.p12','-storepass','changeit'],cwd=root,check=True,capture_output=True)
        (root/'test.p12').chmod(0o644)
        root.rename(folder)


def create(home,domains,ports):
    home=home.resolve()
    check(not home.is_relative_to(Path(__file__).resolve().parent.parent),'Keep UAT data outside Git')
    check(len(set(domains))==2 and len(set(ports))==2,'Each studio needs a different domain and port')
    home.mkdir(mode=0o700,parents=True,exist_ok=True)
    check(not home.stat().st_mode & 0o077,'Private UAT directory required')
    reg=Registry(home/'registry','uat')
    folder=home/'env'
    folder.mkdir(mode=0o700,exist_ok=True)
    with locked(reg):
        for i,(slug,name,teacher,color) in enumerate([('lotus','Lotus Yoga','Maya','#184938'),('river','River Studio','Ira','#493960')]):
            domain=domains[i].lower()
            check(domain.endswith('.invalid') or 'uat' in domain.split('.')[0].split('-'),'Use a UAT hostname')
            current=reg.records().get(slug)
            if not current:
                reg.change('/studios',dict(slug=slug,name=name,instructor=teacher,domain=domain,port=ports[i],
                    color=color,plan='Trial',fee=0,until=str(today()+dt.timedelta(days=13)),suspended=False,
                    email='member@example.invalid',modules=list(MODULES) if not i else ['team'],revision=0))
            else:
                check((current['domain'],current['port'])==(domain,ports[i]),'Existing studio binding differs')
            path=folder/(slug+'.env')
            if not path.exists():prepare(reg.root,slug,path,home/'media')
            inbox(home/'mail'/('wellness-'+slug+'-uat'))
    return reg


if __name__=='__main__':
    args=argparse.ArgumentParser(description=__doc__)
    args.add_argument('home',type=Path)
    args.add_argument('--domains',nargs=2,default=['lotus.example.invalid','river.example.invalid'])
    args.add_argument('--ports',nargs=2,type=int,default=[4181,4182])
    options=args.parse_args()
    create(options.home,options.domains,options.ports)
    print('UAT fixtures ready. Existing environment files and policies were preserved.')
