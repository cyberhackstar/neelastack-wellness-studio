"""Private, loopback-only operator console. No Docker access or studio credentials."""
import argparse
import datetime as dt
import hmac
import json
import os
import re
import tempfile
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import urlsplit
from zoneinfo import ZoneInfo

HERE = Path(__file__).resolve().parent
MODULES = ('team', 'promotions', 'automation', 'push')
LOCK = threading.Lock()


def today():
    return dt.datetime.now(ZoneInfo('Asia/Kolkata')).date()


def check(ok, message='Invalid input'):
    if not ok:
        raise ValueError(message)


def field(data, key, limit=80):
    value = data.get(key)
    check(isinstance(value, str) and 0 < len(value.strip()) <= limit and value.isprintable(), 'Check '+key)
    return value.strip()


def number(value, low, high):
    check(type(value) is int and low <= value <= high, 'Number outside allowed range')
    return value


def save(path, data):
    path.parent.mkdir(mode=0o755, parents=True, exist_ok=True)
    if path.name == 'policy.json':
        path.parent.chmod(0o755)
    with tempfile.NamedTemporaryFile(mode='w', dir=path.parent, delete=False) as file:
        json.dump(data, file)
        file.flush()
        os.fsync(file.fileno())
    try:
        # Root is private. Only this studio's policy directory is mounted in its container.
        if path.name == 'policy.json':
            os.chmod(file.name, 0o644)
        os.replace(file.name, path)
    finally:
        Path(file.name).unlink(missing_ok=True)


class Registry:
    def __init__(self, root, stage=None):
        self.root = Path(root).resolve()
        self.root.mkdir(parents=True, exist_ok=True, mode=0o700)
        check(not self.root.stat().st_mode & 0o077, 'Registry must be owner-only')
        marker=self.root/'stage.json'
        if marker.exists():
            self.stage=json.loads(marker.read_text())['stage']
        else:
            self.stage=stage or 'production'
            check(self.stage=='production' or not any(self.root.iterdir()),'Use a new empty UAT registry')
            check(self.stage in ('uat','production'))
            with marker.open('x') as file:json.dump({'stage':self.stage},file)
        check(self.stage in ('uat','production') and stage in (None,self.stage),'Registry stage mismatch')
        self.studios = self.root / 'studios' 
        self.book = self.root / 'receipts.json'

    def records(self):
        return {file.parent.name: json.loads(file.read_text()) for file in self.studios.glob('*/policy.json')}

    def ledger(self):
        return json.loads(self.book.read_text()) if self.book.exists() else []

    def snapshot(self):
        now = today()
        rows = list(self.records().values())
        receipts = self.ledger()
        for row in rows:
            days = (dt.date.fromisoformat(row['until']) - now).days
            row['days'] = days
            row['state'] = ('Suspended' if row['suspended'] else 'Expired' if days < 0 else
                            'Trial' if row['plan'] == 'Trial' else 'Active')
        rows.sort(key=lambda r: (r['until'],r['slug']))
        from operations import operations
        return dict(**operations(self),stage=self.stage,studios=rows, today=str(now), receipts=receipts[-50:][::-1],
                    monthly=sum(r['fee'] for r in rows if r['state']=='Active'),
                    collected=sum(r['amount'] for r in receipts if r['date'][:7]==str(now)[:7]))

    def change(self, action, data):
        check(isinstance(data,dict))
        slug = field(data,'slug')
        check(re.fullmatch('[a-z][a-z0-9-]{1,36}',slug),'Use a lowercase studio ID')
        rows = self.records()
        old = rows.get(slug)
        if action == '/receipts':
            check(old is not None,'Studio not found')
            items = self.ledger()
            reference = field(data,'reference',64)
            check(not reference.lower().startswith('razorpay/'),'Reserved payment reference')
            check(not any(r['reference'].casefold()==reference.casefold() for r in items),'Duplicate reference')
            day = dt.date.fromisoformat(field(data,'date',10))
            check(day <= today(),'Future payment date')
            items.append(dict(slug=slug,date=str(day),amount=number(data.get('amount'),1,10000000),reference=reference))
            save(self.book,items)
            return
        check(action=='/studios')
        revision = number(data.get('revision'),0,1000000000)
        check(revision == (old['revision'] if old else 0),'Studio already exists or changed. Refresh first.')
        domain = field(data,'domain',253).lower()
        check(re.fullmatch(r'(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z]{2,63}',domain),'Enter a DNS name without https:// or a path')
        email = field(data,'email',160).lower()
        check(re.fullmatch(r'[a-z0-9._+-]+@[a-z0-9.-]+\.[a-z]{2,63}',email),'Check owner email')
        port = number(data.get('port'),1024,65535)
        for other in rows.values():
            if other['slug'] != slug:
                check(domain!=other['domain'] and port!=other['port'],'Domain or port already assigned')
        if old:
            check((domain,port,email)==(old['domain'],old['port'],old['email']),'Deployment identity is locked')
        plan = data.get('plan')
        check(plan in ('Trial','Essential','Pro','Custom'),'Choose a plan')
        fee = number(data.get('fee'),0,10000000)
        check(fee==0 if plan=='Trial' else fee>0,'Trials are free. Paid plans need a monthly fee.')
        until = dt.date.fromisoformat(field(data,'until',10))
        flags = data.get('modules')
        check(isinstance(flags,list) and all(m in MODULES for m in flags))
        check(type(data.get('suspended')) is bool)
        color = field(data,'color',7)
        check(re.fullmatch('#[a-fA-F0-9]{6}',color))
        row = dict(stage=self.stage,slug=slug,domain=domain,port=port,email=email,revision=revision+1,
                   name=field(data,'name'),instructor=field(data,'instructor'),color=color,
                   plan=plan,fee=fee,until=str(until),suspended=data['suspended'],modules=sorted(set(flags)))
        save(self.studios / slug / 'policy.json',row)


class Console(BaseHTTPRequestHandler):
    timeout = 10

    def reply(self, code, obj, mime='application/json'):
        body = obj if isinstance(obj,bytes) else json.dumps(obj).encode()
        self.send_response(code)
        for k,v in {'Content-Type':mime,'Content-Length':str(len(body)),'Cache-Control':'no-store',
                    'X-Content-Type-Options':'nosniff','Referrer-Policy':'no-referrer',
                    'Content-Security-Policy':"default-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'"}.items():
            self.send_header(k,v)
        self.end_headers()
        self.wfile.write(body)

    def handle_api(self, write):
        host = self.headers.get('Host','')
        origin = self.headers.get('Origin')
        if not re.fullmatch(r'(localhost|127\.0\.0\.1):[0-9]+',host) or (origin and origin!='http://'+host):
            return self.reply(403, 'Use the local SSH tunnel')
        path = urlsplit(self.path).path
        static = {'/':('index.html','text/html; charset=utf-8'),'/console.js':('console.js','text/javascript'),'/console.css':('console.css','text/css')}
        if not write and path in static:
            file,mime = static[path]
            return self.reply(200,(HERE/file).read_bytes(),mime)
        if not hmac.compare_digest(self.headers.get('Authorization','').encode(),self.server.auth):
            return self.reply(401,'Enter the operator key')
        try:
            if write:
                check(self.headers.get_content_type()=='application/json')
                length = number(int(self.headers.get('Content-Length','0')),1,4096)
                data = json.loads(self.rfile.read(length))
            else:
                check(path=='/overview')
            from operations import locked, perform
            with LOCK, locked(self.server.registry):
                if write:
                    if path in ('/studios','/receipts'):
                        self.server.registry.change(path,data)
                    else:
                        perform(self.server.registry,path,data)
                result = self.server.registry.snapshot()
            self.reply(200,result)
        except (ValueError,TypeError,RecursionError) as e:
            self.reply(400,str(e))
        except OSError:
            self.reply(500,'Registry unavailable')

    def do_GET(self):
        self.handle_api(False)

    def do_POST(self):
        self.handle_api(True)

    def log_message(self,*args):
        pass


if __name__=='__main__':
    parser=argparse.ArgumentParser()
    parser.add_argument('registry')
    parser.add_argument('--stage',choices=['uat','production'],default='production')
    parser.add_argument('--port',type=int,default=4099)
    args=parser.parse_args()
    key=os.environ.pop('STUDIO_OPERATOR_KEY','')
    check(re.fullmatch('[A-Za-z0-9_-]{43,128}',key),'Supply a high-entropy STUDIO_OPERATOR_KEY')
    server=ThreadingHTTPServer(('127.0.0.1',args.port),Console)
    server.auth=('Bearer '+key).encode()
    server.registry=Registry(args.registry,args.stage)
    server.serve_forever()
