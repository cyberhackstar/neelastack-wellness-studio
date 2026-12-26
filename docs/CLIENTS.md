# Onboard an instructor

For managed production installations start with [the private operator console](PLATFORM.md). Keep using the registered project ID and generated environment file on every release.

Use the same code revision for every studio. Each installation serves one instructor. There is no shared tenant switcher. Never repurpose a populated database by changing the brand.

## 1. Isolate each installation

Choose a permanent lowercase client slug such as lotus. For each stage create a separate owner-only environment file outside Git, media directory, unused loopback port, hostname and set of database, admin, SMTP and provider credentials. Keep backups and environment files outside the image build context. The media folder must end with the Compose project name. For example, use /srv/media/wellness-lotus-uat and /srv/media/wellness-lotus-production. The backend reads media as UID 10001.

Run the checks from the repository root. These commands only validate.

```sh
python3 deploy/release.py --studio lotus uat /etc/wellness/lotus-uat.env
python3 deploy/release.py --studio lotus production /etc/wellness/lotus-production.env
```

Append --apply only for an approved deployment. Use the same slug for every upgrade. Existing unnamed installations must continue to omit --studio until their data is migrated. A different project name creates a different database volume. Check each new installation starts with empty student records. Keep UAT keys in test mode and PUBLIC_SITE_URL empty. Set the HTTPS origin for production. Disable edge caching on /api/* and bypass HTML caching. Confirm tunnel routing, visitor IP handling and sign-in rate limits using multiple networks.

## 2. Configure the dashboard

Open Brand & website. The setup checklist links to identity, photographs, class times and policies. Completion indicates that fields are filled. You still need to verify the content. Select a theme or change individual colours. Check the contrast warning, then use Preview website to inspect the unpublished homepage in phone and desktop layouts. The preview combines the draft with published editorial content. Navigation and enrolment are disabled in the preview.

Changing admin sections keeps website edits in memory for the current session. Refreshing or leaving can discard them. Uploading media stores the file immediately. Publish settings changes the public profile and prices. A separate checkbox removes demo notices after the required photographs and policies are in place. Reopen the public website to verify your changes. See [launch review](LAUNCH-REVIEW.md) before taking payments.


1. Set ADMIN_EMAIL and verify STARTTLS mail delivery. The production validator requires it. A blank owner email permits password-only access in local development. Every staff account needs its own email. A verification code lasts five minutes and a verified session lasts one hour. Sign out to revoke the session.
2. Open /admin → Brand & website. Edit the name, instructor, headings, language, colours, photography, class times, programme details, fees, plan benefits and policies. Use approved direct HTTPS image URLs. Blank optional images use the built-in artwork. Settings publish immediately. Check the result in a fresh tab before sharing it. Saving a stale revision requires a reload.
3. Open Live studio for the introduction, biography, contact links, published stories, FAQs, announcements, link-in-bio items, private invitations and recordings. Check each of the six programme templates and three membership tiers. Changing a title preserves the underlying programme ID and existing entitlements. Use a new deployment or migrate data before changing what a purchased course means.
4. Disable demo notices only after replacing sample content. Check the link preview, mobile header, challenge calendar, student sign-in and installation on a real HTTPS device. The web app uses a standalone manifest and offline message. Private content requires a connection.
5. Assign Sales for lead follow-up or Scheduling for timetable and capacity. Only the owner manages billing, live sessions, settings and staff. Remove and recreate staff accounts to reset credentials.

## 3. Verify purchases

Set only the Razorpay plan IDs you intend to sell. Monthly keys are PLAN_ESSENTIAL, PLAN_SIGNATURE and PLAN_PRIVATE. Append _QUARTERLY or _ANNUAL for longer periods. The quarterly price is three months less 8% and annual is twelve months less 17%, rounded to whole rupees. Verify plan currency, amount and interval after each price change. The backend rejects mismatched plans. Existing mandates keep their terms. Maximum debits are 12 monthly, 4 quarterly or 2 annual. Complete test payments and signed webhook tests before enabling live keys.

One-time coupon codes are reusable through the selected India date. They do not discount subscriptions. A paid private slot needs an invitation and one fully paid coaching order on the same email. Buy the credit and then accept the invitation. Cancellations before the start release the credit. Check booked sessions manually before refunding. Full refunds revoke paid access. New captures generate printable payment invoices. Arrange separate tax invoicing where required.

Referral rewards are off by default. When enabled, the owner sets a target of 1–20 distinct referred buyer emails (default 3). Qualifying referrals with unrefunded one-time orders unlock the introductory course. This counts addresses, not independently verified people. For campaign reporting append ?utm_source=instagram&utm_campaign=morning to the link. Traffic is approximate and tab-scoped. Conversion measures paid orders over created one-time orders. Review your analytics disclosure before enabling marketing.

For Google Meet configure MEET_CLIENT_ID, MEET_CLIENT_SECRET and MEET_REFRESH_TOKEN for the instructor with meetings.space.created scope. Use Generate Google Meet link before publishing. Each request creates a space. Zoom URLs can be pasted. Confirm WhatsApp opt-in and delivery using the [operator guide](STUDIO-RELEASE.md).

## 4. Schedule and verify backups

Install per host and enable one timer per project. Example for the lotus production project on systemd Linux.

```sh
sudo install -Dm750 deploy/backup.sh /usr/local/lib/wellness/backup.sh
sudo install -m644 deploy/wellness-backup@.* /etc/systemd/system/
sudo systemctl daemon-reload
sudo systemctl enable --now wellness-backup@wellness-lotus-production.timer
sudo systemctl start wellness-backup@wellness-lotus-production.service
```

The job creates a database dump, media archive and checksum list under /var/backups/wellness/PROJECT. Do not change media during a snapshot. Check service logs, disk space and backup age. Configure encrypted offsite replication, retention and failure alerts separately. The job never deletes earlier snapshots. Use sha256sum -c SHA256SUMS, restore the dump with pg_restore --exit-on-error into an empty isolated database and extract media into a fresh folder. Keep outbound mail and payments disabled during recovery checks. Verify membership, playback and bookings before routing any traffic.

## 5. Use the media library and themes

Open Brand & website in the live admin. Pick AĀRA, Sandstone, Serenity, Botanical or Midnight. Adjust individual colours under Palette and check contrast on phone and desktop before publishing. Uploaded photos are immediately accessible to anyone with the URL, even before the settings are published. Upload only public material. The picker accepts JPEG, PNG and WebP, reduces the longest side to 2000 pixels and sends a JPEG or PNG. Image uploads are limited to 10 MiB after resizing.

Use Live studio → Private video library for MP4 lessons up to 90 MiB. Use a web-compatible export such as H.264 video with AAC audio. The server checks container structure and does not transcode. For longer classes continue using the read-only media directory. Selecting an uploaded recording fills the lesson field. Choose the programme, give the recording a title and publish. Verify seeking and access with a student account. Students can favourite any accessible lesson. For private recordings the app saves the position about every 15 seconds and on pause or close. Viewing progress is separate from completion.

The uploads volume is scoped to the Compose project. UPLOAD_QUOTA_MB defaults to 5120 MiB across photos and recordings. Leave additional room for temporary uploads, database dumps and backup archives. Library files remain stored after removing a lesson or changing a photo. There is no automatic deletion of originals. Restore uploads.tar.gz alongside the database and media archives into the corresponding empty uploads volume, readable and writable by UID 10001. Verify SHA256SUMS before restoring.

## 6. Manage follow-ups

Owners and sales staff can set a lead stage, follow-up date and internal note under Sign-ups. Follow-ups due uses the India calendar and includes overdue items. Joined and Closed clear the date. No messages are dispatched. Keep notes operational and avoid sensitive student information.

The owner-only Today view shows scheduled classes, account lookup by email, expiring or inactive memberships, revenue by payment month, and the last 50 successful non-GET admin actions excluding session operations. The activity record captures route templates and account names without message bodies or credentials. It is an operational history, not a tamper-proof audit trail. Student lookup includes current entitlements and up to 100 reservations and 100 invoices. Missing attendance marks alone cannot establish inactivity.

## 7. Billing and follow-ups

**Coaching packs.** Students can choose 1, 5, 10 or 20 personal coaching credits. The server multiplies the published session rate by the quantity before applying an optional offer. Discount codes can have a start date and a required expiry, both inclusive on the India calendar. Previously created orders retain their original amounts. A captured order supplies individually numbered credits. Each prepaid invitation uses one. Cancellation before the session releases it. Pending or uncertain refunds hold unused credits. Any processed refund, including a partial one, disables remaining credits for that pack. Cancel outstanding bookings before issuing a refund and review any external dashboard refunds manually.

**Manual passes.** In Live studio, freeze a pass to stop that entitlement while preserving the number of unused days. Resuming adds the frozen calendar days to the original expiry. Changing the tier preserves the expiry and does not bill the student. Resume a frozen pass before editing it.

**Recurring billing.** Configure subscription.paused and subscription.resumed alongside the existing signed payment events. Pause billing and Resume billing check the provider state first. Paid access still runs to the recorded expiry. A student changing tiers or billing cycles confirms cancellation of the old mandate before saving their next choice. Return after paid access ends to confirm the then-current rate and approve a new mandate. No automatic switch, prorated credit or second charge is issued. If a request times out, check the provider and the signed event history before trying again.

**Checkout recovery.** A signed-in buyer can reopen an eligible order from Purchases during the first 48 hours. The API checks ownership and provider payments. Recent failed attempts can use the same order. A captured, authorised, ambiguous or superseded order cannot be retried there. Do not create another order for a customer reporting a debit until payment status is verified.

**Optional reminders.** Brand & website → Automatic email follow-ups starts with both switches off. A configured mail sender and HTTPS public origin are required. Enabling a switch offers a separate unchecked choice on new forms. Checkout reminders become eligible after two hours. Challenge follow-ups become eligible fourteen days after the later of registration or scheduled start. The scheduler checks every five minutes. It excludes opt-outs and converted recipients and makes one send attempt per eligible record. An uncertain attempt is never automatically resent. A mail server acceptance does not prove delivery. Students can stop both optional follow-ups in their account without disabling receipts, sign-in or class notices. Disabling a switch clears outstanding schedules.

Before launch verify one authorised test checkout, delayed capture, partial refund, pack cancellation, pause and resume, and replacement authorisation with test accounts. Confirm the mail provider, public URL and consent wording before enabling reminders.

## Student practice and reminders

The signed-in live student space offers a rolling weekly plan with confirmed sessions taking priority. Students can edit one private journal entry per India date and review attended classes after they finish. Reviews appear in instructor tools. Journal entries do not. Entries are text in Postgres, so restrict database and backup access. Language and theme stay on the device. Hindi covers navigation, homepage and student controls. Custom copy, some messages, checkout and administration retain their original language.

Practice logs, newly recorded lesson completions and attended sessions count once per India date in total. Older completions without timestamps cannot be dated. Yesterday's streak remains current until today ends. Meditation uses on-screen prompts and does not mark attendance.

### Optional browser alerts

Generate one key pair per deployment in a private terminal with Node.js. Store the output only in the server environment file.

```sh
node -e "const {privateKey,publicKey}=require('node:crypto').generateKeyPairSync('ec',{namedCurve:'prime256v1'});console.log('PUSH_PUBLIC_KEY='+publicKey.export({type:'spki',format:'der'}).subarray(-65).toString('base64url')); console.log('PUSH_PRIVATE_KEY='+privateKey.export({type:'pkcs8',format:'der'}).toString('base64'))"
```

Set PUSH_CONTACT to a monitored address such as `mailto:studio@example.org`. Leave all three empty to disable. Recreate the backend after changes. Preserve keys across releases. Never put the private key in frontend settings or Git. Treat subscription endpoints as sensitive.

On HTTPS use a personal device and enable Class reminders after login. On iPhone open the installed Home Screen app. Supported hosts are fcm.googleapis.com, updates.push.services.mozilla.com and web.push.apple.com. Notifications use the browser language and omit names, class titles and meeting URLs. They continue after sign-out until disabled. Turning reminders off removes all of that student's devices from the server.

Before rollout, use a test account to book a class 20 minutes ahead, close the app and verify one reminder in the final 15 minutes. Tap it and confirm the student space opens. Disable alerts, repeat with another session and verify silence. Check a cancellation and a waitlist place too. Delivery is best effort. The server claims each device, booking and start time before sending and does not retry uncertain deliveries.

## Instagram promotions

In owner settings, open Discounts and campaign performance to create an optional coupon. Codes are reusable for any one-time purchase. Publishing a coupon makes the code public. Disabling a code removes its linked campaigns, so unpublish a card instead if you want to keep it for later.

In Instagram campaigns and referral rewards, enter a unique lowercase tag, headline and optional caption. Choose the free challenge or a programme. A programme coupon must be valid throughout the promotion. Choose inclusive India dates, tick Publish and save. Copy the resulting link to the Instagram bio or a Story. The app does not post to Instagram. Edit and clear Publish to pause. The tagged promotion appears first while active. Other active promotions remain visible. The checkout server rechecks the discount before creating an order.

The last 30 days report groups visits, registrations, one-time checkouts, paid orders and revenue after refunds by source and campaign. Registration counts include enquiries. Repeat browsing with the same tags in one tab counts once until the tags change. Results are approximate and tags are supplied by the browser. Coupon paid-use counts span all dates. The reward target changes existing referral access immediately when enabled.

In Automatic email follow-ups, the enquiry option offers a single opt-in message after 24 hours. A new registration, a changed lead stage, membership, paid order or student opt-out suppresses the reminder. Turning off the option clears queued enquiry reminders. Challenge and checkout reminders have separate switches. Review the studio's privacy notice and consent text before launch.
