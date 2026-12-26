# Managed studio releases on Ubuntu ARM64

Merging alone leaves deployment disabled. The CI workflow uses a single VM account and shared private release history. UAT and production use separate Compose projects, policies, databases, mail settings and media. Anyone with Docker access on this VM is a trusted operator. Use separate hosts if you need host-level isolation.

## 1. Prepare the VM

Run as the SSH deployment user, for example ubuntu. Check capacity alongside existing apps before enabling either environment.

```bash
uname -m
docker info --format '{{.Architecture}}'
docker compose version
python3 --version
command -v openssl keytool flock
df -h "$HOME" /var/lib/docker
free -h
ss -ltn | grep -E ':(4181|4182|4099) ' || true
docker compose ls
```

Expect aarch64, Python 3.10+, modern Docker Compose v2 supporting up --wait, OpenSSL and keytool (Ubuntu package openjdk-17-jre-headless). On first deployment both ports 4181 and 4182 must be free. Check for previously created wellness projects. Do not adopt an existing instance without a verified backup and matching environment. Keep all state outside the checkout.

Authenticate Docker once as the same VM user for private GHCR packages. Use a read-only package token with access to the three wellness packages. Store it in the VM credential store and never in the repository.

```bash
read -rsp 'GHCR read token ' token
printf '%s' "$token" | docker login ghcr.io -u cyberhackstar --password-stdin
unset token
```

## 2. Enable UAT only

In GitHub Settings → Environments create **wellness-uat** and **wellness-production**. Restrict both to main. Configure required reviewers for production and prevent self-review where supported. Leave production disabled until approval controls are in place. Protect main and workflow edits.

Use environment secrets for each environment. Set VM_HOST to the reachable hostname or IP for SSH on port 22, VM_USER to the account above, VM_KEY to a dedicated multiline SSH private key whose public key is authorized there, and VM_KNOWN_HOSTS to the corresponding verified host entry. For example obtain the Ed25519 public key via the trusted VM console with `cat /etc/ssh/ssh_host_ed25519_key.pub` and prefix its key type and value with the exact VM_HOST and a space.

Allow Actions to publish packages. Set repository variable **WELLNESS_UAT_ENABLED** to **true**. In Actions → CI → Run workflow select main and **uat**. Leave other fields empty and confirmation off. Subsequent main pushes run this automatically. The default **check** operation runs tests only.

After frontend, backend and stack pass, Buildx publishes wellness-backend, wellness-web and wellness-mailbox to ghcr.io/cyberhackstar with the full SHA. The backend uses the verified JAR. Each release copies a tracked runtime bundle under ~/apps/wellness/releases. The VM pulls by digest and checks architecture and revision. Both sites must pass API and indexing checks to write ~/.wellness-releases/uat.json. A partial failure may leave one studio updated. Fix the cause and rerun UAT before promotion.

## 3. Verify the previews

```bash
curl -fsS -H 'Host: lotus-uat.neelastack.com' http://127.0.0.1:4181/api/profile
curl -fsS -H 'Host: river-uat.neelastack.com' http://127.0.0.1:4182/api/profile
cat ~/.wellness-releases/uat.json
```

Protect the previews with Cloudflare Access before adding tunnel routes. Keep the original Host header. Route lotus-uat.neelastack.com to http://127.0.0.1:4181 and river-uat.neelastack.com to http://127.0.0.1:4182. Never expose 4099, the mailbox or database. No tunnel changes happen in CI.

Test both owner and student logins, independent branding and registrations on mobile. Use member@example.invalid and retrieve test codes privately in ~/.wellness-uat/mail/wellness-LOTUS-uat/inbox/ (replace LOTUS with lowercase lotus or river, files staff and code). Each owner password is in ~/.wellness-uat/env/SLUG.env. These are 14-day trial policies. Renew them through the private UAT console as needed. Test mail certificates expire after 90 days. Regenerate the affected disposable mail folder during maintenance and redeploy UAT. Use synthetic data only.

## 4. Promote one production studio

Use a checkout of the tested main revision on the VM. Register the actual studio via the loopback operator console using a unique domain, free port and active policy. Access it through SSH forwarding only. Supply STUDIO_OPERATOR_KEY privately from a secret store.

```bash
install -d -m 700 ~/.wellness-production ~/.wellness-production/env
python3 platform/console.py ~/.wellness-production/registry --stage production --port 4099
```

In another SSH session, replace myyoga with the registered slug. Run prepare once. Configure SMTP and any live integrations in the generated private file.

```bash
slug=myyoga
home="$HOME/.wellness-production"
python3 platform/prepare.py "$home/registry" "$slug" "$home/env/$slug.env" "$home/media"
nano "$home/env/$slug.env"
python3 deploy/release.py --studio "$slug" production "$home/env/$slug.env"
```

Verify off-host backups, restore procedures, real provider settings and schema compatibility first. Set repository variable **WELLNESS_PRODUCTION_ENABLED** to **true**. Select **production** on main, enter the slug and full tested main SHA from uat.json, tick confirmation and obtain environment approval. Review the manifest again if UAT was rerun for the same SHA. A skipped rollout means nothing deployed. Verify the rollout log and domain before routing customers. Check SMTP, bookings and payments separately.

## 5. Recover an application release

Existing production projects get a local backup under ~/.wellness-releases/backups before replacement. Schedule off-host copies and monitor disk usage for backups, bundles and images. Retain old registry digests. Expect a brief interruption while containers restart.

Read ~/.wellness-releases/production-SLUG.json. For a completed upgrade use previous.revision. After a failed replacement with pending present use current.revision to recover the last verified images. Select **rollback** on main with that full SHA and slug, confirm compatibility and obtain approval. Recovery of a pending change reuses the pre-upgrade backup. First installs have no rollback target.

Rollback changes web and backend images only. It uses current Compose settings and leaves database, media and policies intact. For incompatible migrations stop writes and follow a separately tested data restore procedure. No automatic downgrade, database deletion, global prune or changes to unrelated stacks are performed.
