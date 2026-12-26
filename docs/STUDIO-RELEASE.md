# Studio operator guide

The frontend-only demo stays offline for billing, media and messaging. Use the Compose build for these checks. Use test accounts throughout UAT.

## Private bookings and recordings

In Live studio enter the invited student's sign-in email on a class. Capacity is one. A blank invitation email makes the date public. Verify that only the intended student sees and can accept the invitation. Publish a second private slot to offer a different time. No private fee is taken automatically. All dated sessions share one instructor calendar. The separate informational weekly timetable does not block dates.

Mount a dedicated MEDIA_DIRECTORY containing only approved MP4 files. Use a non-public directory outside the repository, readable by container UID 10001. Publish a lesson using a source such as `private:morning-flow.mp4`. Use letters, digits, underscores and hyphens without subdirectories. The server issues a two-hour Secure, HttpOnly playback cookie scoped to the lesson. Serve over HTTPS and bypass all proxy caching for /api/. Range requests check the session and entitlement. Revoking a pass blocks new requests unless another entitlement still applies. Previously downloaded or buffered media cannot be recalled. This is not DRM.

Verify seeking, expiry, sign-out and revocation. Test in the Instagram browser on a real phone before selling a course.

## Monthly billing

Leave PLAN_ESSENTIAL, PLAN_SIGNATURE and PLAN_PRIVATE empty to disable new mandates. To offer a plan, configure its matching Razorpay test-mode plan ID. Use a one-month interval with INR 999, 1999 or 4999 respectively. These are demo prices. Keep provider and application pricing in sync. A new monthly subscription requests up to 12 charges and a checkout link valid for one day. Quarterly and annual selections are enquiries.

In addition to the README payment webhooks, enable subscription.authenticated, subscription.activated, subscription.charged, subscription.pending, subscription.halted, subscription.cancelled, subscription.completed and other available terminal events. Use the same signed webhook endpoint. Confirm that the current account returns a hosted checkout link. Do not publish that URL. The signed charge must match the subscription, plan, expected amount and currency to grant access. A full processed refund ends that charge's entitlement. Manual passes remain independent.

Sign in with a test email. Confirm that no lesson access appears until a verified charge, replay the same event, cancel future charges, and check the paid period still works through its expiry. Verify cancellations in the provider dashboard. Recurring charges are separate from one-time orders. Refund them through the provider dashboard. The one-time order reconciliation job does not poll subscription events. Replay missed webhooks via the provider and reconcile unresolved mandates before authorising a replacement. Do not switch accounts or modes on a database containing existing mandates.

## WhatsApp

Use a Meta test sender, test recipient and approved utility template with one text variable for the date and time in IST. Configure WA_GRAPH_VERSION (including the v prefix), WA_PHONE_ID, WA_TOKEN, WA_TEMPLATE, WA_LANGUAGE and WA_ENABLED=true. Never commit tokens. Set WA_ENABLED=false to stop dispatch. The contact button in Website content is unrelated.

In the student space request reminders for a number with country code. Verify number ownership outside the application before approving in Live studio. Approval covers only the submitted number and request. A student can remove consent at any time. A scheduler attempts one reminder per confirmed reservation in the final 30 minutes. Meeting links are excluded. API acceptance does not establish delivery. Failed or uncertain attempts are counted on the overview and not automatically resent. Check Meta delivery logs. Test opt-out and cancelled reservations. No campaign messages are sent.

## Publishing and reporting

Live studio supports drafts, editing, display order and publishing for announcements, FAQs, approved stories and bio links. Only published content appears to visitors after the page loads. Remove demo stories before a client release. Verify the destination of each HTTPS link. The overview shows current members, recent registrations, recurring payments net of recorded refunds and attendance per completed class over 30 days. Unmarked attendance is not a confirmed absence.

## UAT and production

Use separate working directories, secrets, media directories, web ports and databases. The release script uses the Compose projects wellness-uat and wellness-production. An existing Compose installation with a different project name will have a different database volume. Check and back up the intended database and media before applying a release.

1. Check out the reviewed commit. Install Docker Compose v2 and Python 3. Copy .env.example to an owner-only file outside the repository, set permissions to 600 and supply distinct credentials. Use a test mailbox and payment keys in UAT. Leave PUBLIC_SITE_URL empty in UAT.
2. Create the configured media directory. Run `python3 deploy/release.py uat /path/to/uat.env` to check configuration without starting services.
3. Run the same command with `--apply` only for an authorised release. This builds and starts the project and checks local API responses. Use a separate HTTPS hostname pointing to the selected loopback port. Validate login, booking, payment, webhook and media flows above.
4. For production, set the final HTTPS origin and production credentials in a separate file. Use `python3 deploy/release.py production /path/to/production.env` to validate. Review the backup, migration and UAT evidence before using --apply. The command does not configure DNS, certificates, provider dashboards or backups.
5. On a failed smoke check, keep traffic away from the new instance. Verify the selected project and logs. Restore the previous compatible application version or a tested database backup on an isolated recovery target if migrations are incompatible. Do not delete persistent volumes.
