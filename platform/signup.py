"""Public application form. Only the application inbox is needed by this process."""
import argparse
import datetime as dt
import json
import re
import secrets
import threading
from pathlib import Path
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from console import field, check, save, today

LOCK=threading.Lock()
HERE=Path(__file__).parent


def validate(data):
    check(isinstance(data,dict) and data.get("consent") is True,"Please confirm your request")
    slug=field(data,"slug",37)
    domain=field(data,"domain",230).lower()
    email=field(data,"email",160).lower()
    check(re.fullmatch("[a-z][a-z0-9-]{1,36}",slug),"Use a lowercase studio ID")
    check(re.fullmatch(r"(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z]{2,63}",domain),"Enter a domain without https:// or a path")
    check(re.fullmatch(r"[a-z0-9._+-]+@[a-z0-9.-]+\.[a-z]{2,63}",email),"Check your email")
    return dict(slug=slug,name=field(data,"name"),instructor=field(data,"instructor"),email=email,domain=domain,consent=True)


def apply(folder,data):
    row=validate(data)
    with LOCK:
        check(sum(1 for _ in folder.glob("*.json"))<200,"Applications temporarily paused")
        token=secrets.token_hex(24)
        until=str(today()+dt.timedelta(days=13))
        target=folder/(token+".json")
        save(target,dict(row,until=until))
        if folder.stat().st_mode & 0o2000:
            target.chmod(0o640)
    return dict(host="_neelastack."+row['domain'],value="neelastack="+token,until=until)


class Signup(BaseHTTPRequestHandler):
    timeout=10
    def send(self,status,body,mime="application/json"):
        raw=body if isinstance(body,bytes) else json.dumps(body).encode()
        self.send_response(status)
        self.send_header("Content-Type",mime)
        self.send_header("Content-Length",str(len(raw)))
        self.send_header("Cache-Control","no-store")
        self.send_header("X-Content-Type-Options","nosniff")
        self.send_header("Content-Security-Policy","default-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'")
        self.end_headers()
        self.wfile.write(raw)

    def do_GET(self):
        files={"/":("signup.html","text/html; charset=utf-8"),"/signup.js":("signup.js","text/javascript"),"/console.css":("console.css","text/css")}
        if self.path not in files:return self.send(404,"Unknown page")
        name,mime=files[self.path]
        self.send(200,(HERE/name).read_bytes(),mime)

    def do_POST(self):
        try:
            check(self.path=="/apply" and self.headers.get('Origin')==self.server.origin,"Wrong origin")
            length=int(self.headers.get('Content-Length','0'))
            check(self.headers.get_content_type()=="application/json" and 0<length<=4096)
            self.send(201,apply(self.server.folder,json.loads(self.rfile.read(length))))
        except (ValueError,TypeError,RecursionError) as e:
            self.send(400,str(e))
        except OSError:
            self.send(503,"Applications temporarily unavailable")

    def log_message(self,*args):
        pass


if __name__=="__main__":
    parser=argparse.ArgumentParser()
    parser.add_argument("inbox",type=Path)
    parser.add_argument("origin")
    args=parser.parse_args()
    check(re.fullmatch(r"https://[a-z0-9.-]+|http://127\.0\.0\.1:4100",args.origin))
    args.inbox.mkdir(mode=0o700,parents=True,exist_ok=True)
    mode=args.inbox.stat().st_mode
    check(not mode & 0o077 or mode & 0o7777==0o2770,"Private inbox or dedicated setgid intake folder required")
    server=ThreadingHTTPServer(("127.0.0.1",4100),Signup)
    server.folder=args.inbox
    server.origin=args.origin
    server.serve_forever()
