# Studio operations

Use one operator VM with Python 3.10+, time zone data, Docker Compose v2, dig, tar, flock and the utilities used by deploy/backup.sh. Start with a separate disposable registry, test gateway and test mailbox. Run from the reviewed repository root. Keep all runtime files outside Git.

## Registration

The only public origin is the application form on port 4100. Put it behind HTTPS with edge rate limits and request size limits. Never expose port 4099. Run the form as a dedicated service account without Docker, mail, billing or operator credentials. Give it only its private inbox and read access to the application code. For two service accounts, create a dedicated group containing only the intake and operator users. Use a shared inbox owned by the operator with that group and mode 2770. The form writes mode 640 documents into that setgid inbox. With a private mode 700 folder files remain owner-only. Never let the public account write into the registry or a deployment directory.

```sh
python3 platform/signup.py /srv/studio-intake/pending https://join.example.com
```

Set STUDIO_INBOX to the same absolute intake directory in the console environment. Keep it separate from the registry. Run the [private console](PLATFORM.md) on the operator account. An application generates a TXT challenge at _neelastack.DOMAIN with a random value. The applicant must save it before closing the page. The inbox accepts 200 pending files. Decline stale requests and maintain a deletion schedule. Check your privacy notice and contact permissions before sharing the form.

In Instructor requests, verify DNS, independently confirm the instructor and email address, reserve an unused loopback port and approve. Approval repeats TXT verification and starts a 14-day trial. It queues creation of a private environment and dedicated media folder. The public form cannot create Docker projects. Keep the TXT record until first deployment completes.

## Worker

Use a private home, for example /home/ubuntu/.wellness. The console must point at its registry subdirectory. The worker reads policies and writes status and receipts there. A run also processes queued deployment and billing actions, backups and opted-in email reminders. Check the queue and credentials before running.

```sh
python3 platform/worker.py "$HOME/.wellness"
```

For scheduling, adapt the systemd unit templates under platform to your actual service user and checkout path. Store worker-only environment values in a mode 600 worker.env. Install the service and timer in /etc/systemd/system and enable the timer only on an approved host. It runs two minutes after boot and 15 minutes after each job finishes. Run just one worker per registry. Review journal output if checks stop updating.

## First deployment

1. Wait for ready under Operations. Verify the generated env/SLUG.env, its SMTP and provider settings, and the port. The worker never sends credentials. Transfer the owner password through a private channel.
2. Validate with deploy/release.py as described in PLATFORM.md. Pin the worker checkout to the approved release and ensure the slug has no previous deployment or data. Only new approved applications are eligible for the launch button.
3. Set SAAS_FIRST_DEPLOY to the comma-separated list of explicitly approved studio IDs in the worker environment. Select Queue first deployment in the console. The worker requires an active licence, a fresh DNS check, no matching containers or named volumes and a successful preflight before applying. Preflight failures stay queued. Remove the ID after launch. An interrupted apply requires operator review using the existing release procedure. Never discard data to force a retry.
4. Verify the origin health and route its public hostname manually, preserving Host. DNS ownership verification does not create DNS or tunnel routes. Confirm owner sign-in, provider setup, isolation and branding before handing over.

## Monthly SaaS billing

Use a dedicated Razorpay account or credentials for operator billing. Student checkout credentials do not belong here. Set SAAS_ESSENTIAL and/or SAAS_PRO in the **console** environment to the provider plan ID followed by a colon and whole monthly rupees, for example `plan_EXAMPLE:2500`. This enables the respective link buttons on eligible trials and expired licences. On the worker set SAAS_MODE to test or live and supply matching SAAS_KEY_ID and SAAS_KEY_SECRET. Never point both modes at the same registry. The worker checks the provider plan, INR amount and monthly interval.

Create a link from Operations, refresh after the next worker run and share the private link only with the verified owner. The mandate covers up to 12 monthly charges and requires customer authorisation. Test mode never updates real access or receipts. In live mode only a paid invoice and matching captured, unrefunded payment extend access through the provider billing period. Access is date-based in India. Duplicate invoices do not add receipts. An active mandate alone cannot extend a licence. A suspended account stays suspended.

For a creation timeout, inspect the provider account and subscription notes before any manual recovery. A creating state is deliberately held for review to prevent duplicate mandates. Cancellation, plan changes, chargebacks, refund reconciliation and any corrections are operator tasks in the provider dashboard and private ledger. If an already recorded charge is later refunded, review access and adjust records manually. The dashboard shows gross receipts. It is not an accounting system.

## Reminders, monitoring and backups

Enable renewal reminders per verified owner. Set SAAS_SMTP_HOST, SAAS_SMTP_PORT (default 587), SAAS_SMTP_USER, SAAS_SMTP_PASSWORD and SAAS_MAIL_FROM for STARTTLS. Messages are scheduled 7, 3, 1 and 0 days before expiry. The worker claims each date before sending. Review uncertain submissions with the mail provider. Automatic retries are suppressed.

Enable checks and daily backups only after deployment. The worker checks the loopback profile with the registered hostname and counts backend ERROR lines from the last 15 minutes, capped at 1,000 lines. It saves counts and recent status changes, not raw logs. Check the private dashboard for alerts. There is no external paging or continuous log archive.

The first daily check creates a local per-project snapshot under backups using deploy/backup.sh. Queue backup requests another snapshot on the next run. Failures retry on a later run. Do not run the legacy per-studio backup timer alongside this schedule. No snapshots are deleted automatically. Monitor disk space, copy backups offsite with encryption, protect the registry and environment files separately, and perform regular isolated restores. See [launch checks](LAUNCH-REVIEW.md).
