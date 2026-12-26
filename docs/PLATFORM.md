# Neelastack studio administration

This is a single-host operator console for separately deployed studios. Each studio still has its own Compose network, Postgres volume, upload volume, media directory, owner sign-in and provider keys. A studio receives only its own read-only policy directory. The console has no Docker access, no student database access and no public route. Operators control licences. Instructors use the existing /admin dashboard.

For self-service requests, DNS verification, first deployment, subscription billing, renewal emails and scheduled backups, follow [Studio operations](OPERATIONS.md). The original manual setup remains available.

## Start privately

Use Python 3.10+ with system time zone data. Run one console process on the deployment host as the operator who manages releases. Keep the registry on a persistent local filesystem outside Git. Use an owner-only service environment file for a long-lived key. To try it interactively, generate a key once with `python3 -c 'import secrets; print(secrets.token_urlsafe(32))'`, store it securely, then run the following in Bash.

```sh
read -rs -p 'Operator key ' STUDIO_OPERATOR_KEY
export STUDIO_OPERATOR_KEY
python3 platform/console.py "$HOME/.wellness/registry"
```

On your laptop use `ssh -N -L 4099:127.0.0.1:4099 ubuntu@YOUR_VM` and open http://127.0.0.1:4099. Enter the key. Never publish this port through the Cloudflare tunnel. Access uses a shared operator key in memory. Lock the dashboard when done. Idle sessions reload after 15 minutes. Restart with a new key to rotate it. Existing licences continue to work if the console is offline.

## Add an instructor

1. Verify domain ownership and reserve a free loopback port. In Add studio choose a unique permanent ID, domain, port and instructor email. These four fields lock after creation. Existing databases must never be reassigned. The name, instructor and colour are defaults until overridden by the instructor. Review the palette and actual brand photography before publishing.
2. Set a plan, monthly INR rate and inclusive end date in India. The initial trial is 14 calendar days. Plan labels are descriptive. Select staff access, bio promotions, optional email automation and browser reminders individually. Provider credentials and student consent are still needed.
3. For a new client named lotus, run the following from the repository root on the same VM. The preparer refuses an existing media folder or environment file. It creates separate random database and owner passwords. Keep the file private and deliver the owner password securely.

```sh
install -d -m 700 "$HOME/.wellness/env"
python3 platform/prepare.py "$HOME/.wellness/registry" lotus "$HOME/.wellness/env/lotus.env" "$HOME/.wellness/media"
```

4. Set SMTP and any provider credentials in the generated file. Ensure UID 10001 can read the media folder in the container. Validate with `python3 deploy/release.py --studio lotus production "$HOME/.wellness/env/lotus.env"`. After approval append `--apply` to that command. Reuse it on upgrades. Managed releases use deploy/managed.yml. A missing or mismatched policy blocks the managed API. Never remove MANAGED_STUDIO to bypass an error.
5. Map the verified DNS name to the corresponding loopback web port, preserving the public Host header. No DNS changes are automated. Disable edge caching for API and HTML. Verify profile, owner email challenge and empty student records. Send a different Host to the same port and expect HTTP 421 on /api/profile. Check another studio is unaffected by a plan change. Retain the backup procedures in CLIENTS.md and additionally back up the registry and private configuration outside the repository. Restore directory ownership and permissions before starting services.

## Renewals and controls

Changes apply on the next backend request. Reload the site to refresh controls. A suspended or expired studio cannot accept new registrations, bookings, orders, subscription starts, checkout recovery or most admin changes. Students can sign in, access their existing purchases and cancel. Owners can still process refunds and handle existing classes. Webhooks and payment reconciliation continue. Existing Razorpay mandates are not cancelled automatically. Review ongoing charges with the instructor before suspension. Pending opt-in follow-ups may resume if re-enabled before their delivery window closes.

Record payments only after verification against your billing system. The dashboard counts monthly fees of active paid licences as projected recurring revenue. Cash received sums confirmed subscription receipts and manual INR entries dated this month in India. The last 50 entries are displayed. Manual entries do not extend access. An optional worker reconciles provider payments. Never also enter those payments manually. This ledger does not issue tax invoices or automatically reverse refunds. Keep a separate change record and restrict access to the operator.
