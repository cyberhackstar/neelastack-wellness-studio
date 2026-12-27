"""Validate a Compose release without echoing secrets. Apply only with an explicit flag."""
import argparse
import json
import os
import re
import subprocess
import time
import urllib.request
from pathlib import Path


def require(ok, message):
    if not ok:
        raise SystemExit(message)


def validate(config, stage):
    services = config["services"]
    web = services["web"]
    api = services["backend"]
    env = api["environment"]
    prod = stage == "production"
    if prod:
        require(re.fullmatch(r"[^@\s]+@[^@\s]+\.[^@\s]+",env.get("ADMIN_EMAIL","") or ""),"Configure ADMIN_EMAIL for two-step login")
    require(len(env["ADMIN_PASSWORD"].encode())<=72,"Admin password exceeds 72 bytes")
    for name in ("ADMIN_PASSWORD", "DB_PASSWORD"):
        require(len(env[name]) >= 20, name + " needs at least 20 characters")
    require(env["ADMIN_PASSWORD"] != env["DB_PASSWORD"], "Set different database and admin passwords")
    require(all(env.get(k) for k in ("SMTP_HOST","SMTP_USER","SMTP_PASSWORD","MAIL_FROM")),
            "Configure SMTP for student login")
    for key in ("REFUNDS_ENABLED","RECONCILE_ENABLED","WA_ENABLED"):
        require(env.get(key) in ("true","false",None,""), "Invalid switch " + key)
    plans = [env[key] for key in env if key.startswith("PLAN_") and env.get(key)]
    require(all(re.fullmatch(r"plan_[A-Za-z0-9]+", p) for p in plans) and len(set(plans)) == len(plans),
            "Use unique Razorpay plan IDs")
    if plans or any(env.get(k) for k in ("RAZORPAY_KEY_ID","RAZORPAY_KEY_SECRET","RAZORPAY_WEBHOOK_SECRET")) or any(
            env.get(k)=="true" for k in ("REFUNDS_ENABLED","RECONCILE_ENABLED")):
        require(env.get("RAZORPAY_KEY_ID","").startswith("rzp_live_" if prod else "rzp_test_"),
                "Razorpay mode does not match release stage")
        require(env.get("RAZORPAY_KEY_SECRET") and len(env.get("RAZORPAY_WEBHOOK_SECRET",""))>=32,
                "Missing payment key secret or short webhook secret")
    if env.get("WA_ENABLED")=="true":
        require(all(env.get(k) for k in ("WA_TOKEN","WA_PHONE_ID","WA_TEMPLATE","WA_LANGUAGE","WA_GRAPH_VERSION")),
                "WhatsApp configuration incomplete")
        require(re.fullmatch(r"v[0-9]+[.][0-9]+",env["WA_GRAPH_VERSION"]) and env["WA_PHONE_ID"].isdigit()
                and re.fullmatch("[a-z0-9_]+",env["WA_TEMPLATE"]) and re.fullmatch("[a-z]{2}(_[A-Z]{2})?",env["WA_LANGUAGE"]),
                "Invalid WhatsApp version, number ID, template or language")
    origin=web["build"]["args"].get("PUBLIC_SITE_URL","")
    require(re.fullmatch("https://[a-zA-Z0-9.-]+",origin) if prod else not origin,
            "Set HTTPS PUBLIC_SITE_URL only for production")
    media=next(v for v in api["volumes"] if v["target"]=="/media")
    require(media.get("read_only") and Path(media["source"]).is_dir(),"Create MEDIA_DIRECTORY before deployment")
    port=web["ports"][0]
    require(port["host_ip"]=="127.0.0.1","Expected loopback-only web listener")
    return int(port["published"])


def plan(args):
    path=args.env_file.resolve()
    require(path.is_file() and not path.stat().st_mode & 0o077,"Use an owner-only environment file")
    os.chdir(Path(__file__).resolve().parent.parent)
    require(not args.studio or re.fullmatch("[a-z][a-z0-9-]{1,36}",args.studio),"Invalid studio slug")
    project="wellness-"+(args.studio+"-" if args.studio else "")+args.stage
    cmd=["docker","compose","-f","docker-compose.yml","-p",project,"--env-file",str(path)]
    env={k:v for k,v in os.environ.items() if k in ("PATH","HOME","DOCKER_CONFIG","XDG_RUNTIME_DIR")}
    config=json.loads(subprocess.check_output(cmd+["config","--format","json"],env=env))
    port=validate(config,args.stage)
    settings=config["services"]["backend"]["environment"]
    domain=None
    if settings.get("MANAGED_STAGE")=="uat" or settings.get("MANAGED_DOMAIN"):
        require(settings.get("MANAGED_STUDIO"),"Managed studio ID required")
    if settings.get("MANAGED_STUDIO"):
        require(args.studio==settings["MANAGED_STUDIO"] and args.stage==settings["MANAGED_STAGE"],"Managed identity or stage mismatch")
        if args.stage=="uat":
            require(settings.get("ADMIN_EMAIL")=="member@example.invalid","Use the isolated test mailbox")
            require(not any(settings.get(k) for k in ("WA_TOKEN","WA_PHONE_ID","MEET_REFRESH_TOKEN",
                    "MEET_CLIENT_SECRET","PUSH_PRIVATE_KEY","PUSH_PUBLIC_KEY","PUSH_CONTACT")) and
                    settings.get("WA_ENABLED")!="true","External messaging and meetings disabled in UAT")
            require(settings["SMTP_HOST"]=="mailbox" and settings["SMTP_USER"]=="ci" and
                    settings["SMTP_PASSWORD"]=="ci-only","Use only disposable SMTP settings in UAT")
            mail=path.parent.parent/"mail"/project
            require(all((mail/f).is_file() for f in ("cert/server.crt","cert/server.key","test.p12"))
                    and (mail/"inbox").is_dir(),"Prepare the UAT inbox with platform/uat.py")
            env["RUNNER_TEMP"]=str(mail)
            cmd[4:4]=["-f","ci/mail.yml"]
        cmd[4:4]=["-f","deploy/managed.yml"]
        config=json.loads(subprocess.check_output(cmd+["config","--format","json"],env=env))
        binding=next(m for m in config["services"]["backend"]["volumes"] if m["target"]=="/licence")
        directory=Path(binding["source"]).resolve()
        require(binding.get("read_only") and directory.name==args.studio and directory.parent.name=="studios",
                "Use the studio's private policy directory")
        policy=json.loads((directory/"policy.json").read_text())
        domain=policy["domain"]
        require(policy.get("stage","production")==args.stage,"Policy stage mismatch")
        require(policy["slug"]==args.studio and policy["port"]==port and
                policy["email"]==settings["ADMIN_EMAIL"].lower() and
                (settings["PUBLIC_SITE_URL"]=="https://"+domain if args.stage=="production"
                 else settings["MANAGED_DOMAIN"]==domain and not settings["PUBLIC_SITE_URL"]),
                "Deployment does not match registered studio")
    media=Path(next(m["source"] for m in config["services"]["backend"]["volumes"] if m["target"]=="/media")).resolve()
    if args.studio:
        require(media!=Path("/") and media!=(Path.cwd()/"private-media").resolve(), "Use a dedicated media folder for this client")
        require(media.name==project,"Name the media folder "+project+" to keep client and stage separate")
    return cmd,env,domain,port


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--studio",default="",help="Unique client slug for a separate Compose project")
    parser.add_argument("stage",choices=["uat","production"])
    parser.add_argument("env_file",type=Path)
    parser.add_argument("--apply",action="store_true")
    args=parser.parse_args()
    cmd,env,domain,port=plan(args)
    print("Validated",args.stage,"on loopback port",port)
    if not args.apply:
        return
    subprocess.run(cmd+["up","-d","--build"],env=env,check=True)
    smoke(domain,port,args.stage)


def smoke(domain,port,stage):
    base="http://127.0.0.1:"+str(port)
    for _ in range(40):
        try:
            for endpoint in ("/api/practice","/api/editorial","/api/products"):
                request=urllib.request.Request(base+endpoint,headers={"Host":domain} if domain else {})
                with urllib.request.urlopen(request,timeout=4) as response:
                    if domain and response.headers.get("X-Studio-Stage")!=stage:
                        raise ValueError("Unexpected stage")
                    if not isinstance(json.load(response),list):
                        raise ValueError("Invalid response")
            print("API smoke checks passed")
            return
        except (OSError,ValueError):
            time.sleep(3)
    raise SystemExit("Smoke checks failed. Inspect the running project before routing traffic.")


if __name__=="__main__":
    main()
