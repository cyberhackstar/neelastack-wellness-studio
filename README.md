# AĀRA Wellness

White-label yoga and wellness creator platform by Neelastack. **Demonstration brand and data.**

## Run

Node 22+.

    cd frontend
    npm ci
    npm start        # http://localhost:4200
    npm test
    npm run build    # prerendered output in dist/aara-wellness

## Run the full stack

    cp .env.example .env    # set both passwords
    docker compose up -d --build

Open http://localhost:8088. Put HTTPS in front (for example your existing reverse
proxy) before collecting real details: the admin login uses HTTP Basic.

- Instructor studio: `/admin` (user `admin`, your `ADMIN_PASSWORD`)
- The demo build opens `/admin` with sample data and no password
- Seats left: `GET /api/challenge/batches`
- Batch capacity (demo value 30): the Seats tab in the studio
- Weekly timetable enquiries are separate from dated reservations. Use Live studio to publish a date.

## Payments (Razorpay)

1. Put **test** keys and a random webhook secret (32+ characters) in `.env`, then `docker compose up -d --build`.
2. In the Razorpay dashboard add a webhook to `https://your-domain/api/payments/webhook`
   with the same secret and the events `payment.captured`, `order.paid`, `refund.created`, `refund.failed` and `refund.processed`.
3. Make one test purchase and confirm it shows as `paid` in the studio. Exercise partial and full refunds, order retries, and delayed webhooks in test mode before considering live transactions.

Sold online: Move With Ease, The Mindful Reset, Yoga Foundations. Server prices are in the
`product` table (paise). Keep them equal to the prices in `brand.ts`. Monthly and private
sessions remain enquiries. Start refunds in Razorpay or enable the studio controls below. Signed processed events update the order summary. Full refunds revoke access from that purchase. Partial refunds retain it. Other valid access such as a member pass still applies.

### Payment reports

Students can print a payment acknowledgement from Purchases after capture. It shows processed refunds and the net paid amount. The Payments tab in the studio supports search, a Needs review filter and a filtered CSV export. Each row represents an order with its latest studio refund request and total settled refunds. The summary excludes pending sales. It does not account for processing fees or taxes.

### Checking payments and issuing refunds

- Both switches default to false. Use test keys and a test database first. Recreate the backend after changing environment variables.
- In Admin → Payments choose **Check Razorpay** to fetch payments and refund history. Set RECONCILE_ENABLED=true for batches of up to 12 orders every five minutes. This includes pending orders from the last seven days, purchases paid in the last 90 days and outstanding studio refund requests. Older orders can be checked manually.
- Set REFUNDS_ENABLED=true to allow an authenticated instructor to request a normal refund. Choose a payment, enter at least ₹1 within the remaining balance and record an internal reason. Check the recipient and amount before confirming. Live keys move real money. The reason stays in the database.
- A pending or unknown request blocks further submissions. Check the order again to sync its status by receipt. An unknown response may mean the provider accepted the refund. Never issue another refund to clear the hold. If no matching refund appears, verify the receipt and payment directly with Razorpay and escalate for manual review. No automatic refund POST retries are made.
- A failed request can be replaced after verifying provider status. Reconcile any dashboard-initiated refunds before submitting another. Check learner access after both partial and full refunds. Confirm that replaying a webhook does not change the balance twice.

## Customise for a client

- Content, prices, schedule, batches, photos: `frontend/src/app/brand.ts`
- Colours and fonts: the tokens at the top of `frontend/src/styles.css`
- Photos: put files in `frontend/public/photos/` and set their paths in `brand.ts`
- Page titles (`app.routes.ts`), `index.html` metadata, the policy text and some
  copy in `home.html` still contain the demo brand. Edit these in source. Live studio edits the homepage introduction, biography and social links after hydration.

## Student and instructor walkthrough

1. Run the frontend alone to see sample bookings at `/student-login`. Demo changes stay in memory. Run Compose to exercise persistent registrations, payments and scheduling.
2. Copy `.env.example` to `.env`. Set unique database and admin passwords and configure SMTP_HOST, SMTP_PORT, SMTP_USER, SMTP_PASSWORD and MAIL_FROM with a STARTTLS mailbox. Keep secrets off GitHub. Recreate the backend after changing settings. Without SMTP, student sign-in is unavailable. No bypass code is provided.
3. In `/admin` open Live studio. Publish a free class with an India date and time, duration, capacity and a Google Meet or Zoom link. The instructor creates the meeting separately. Use distinct meeting links for each class. The weekly schedule and challenge are separate.
4. Use a test inbox to sign in at `/student-login`. Codes last ten minutes with five attempts and a one-minute resend delay. Session tokens are tab-scoped for eight hours. Sign out to revoke the token. Restarting the single backend invalidates pending codes.
5. Book with two test accounts on a one-seat class. Check confirmation, waitlist, cancellation, promotion and rescheduling. Verify the downloaded calendar entry. Refresh to see the join button from 15 minutes before start through the scheduled end. Check attendance from the roster after start.
6. Publish a lesson in Live studio. Use the same email as a paid test order or grant a manual pass. Essential covers Yoga Foundations. Signature and Private include all lessons. The expiry is inclusive in India. Check renewal reminders, revocation and lesson progress. Completion certificates are self-reported and printable from the browser.
7. Check queued confirmations, reminders and cancellations. Mail delivery runs once per minute on one backend and retries failed deliveries up to five times. Inspect the failed count in Live studio. Do not enable SMTP on a database with old test messages unless the recipients are approved.
8. Leave PUBLIC_SITE_URL empty in previews. Set it to the final HTTPS origin and rebuild the web image to generate sitemap.xml, robots.txt, social image URLs, canonical tags and structured data. Inspect the output before indexing.

## Studio operations and release

See [the operator guide](docs/STUDIO-RELEASE.md) for private appointments, hosted MP4 files, monthly billing, WhatsApp, content controls and isolated deployments.

## Boundaries before client launch

- Use a test deployment and test keys. Validate real email delivery, payment capture and refunds, mobile layouts, accessibility, performance, backups, data deletion and client policy text before accepting customers.
- One-time checkout and monthly mandates are separate. Private invitations do not charge a fee. There are no tax invoices, automatic meeting creation or video transcoding. External links are shareable.
- Email is the account identifier. Check the checkout address carefully. Old purchases without an address need manual reconciliation. Keep automated reminders disabled until recipient consent and message templates have been verified.
- The instructor has a single Basic-auth account. Add staff roles, stronger admin authentication and an operational retention policy before wider use. Replace demo credentials, stories, pricing, images and copy with approved material.
