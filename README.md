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
- Class "Reserve" buttons record interest only; they do not book a dated seat

## Payments (Razorpay)

1. Put **test** keys and a random webhook secret (32+ characters) in `.env`, then `docker compose up -d --build`.
2. In the Razorpay dashboard add a webhook to `https://your-domain/api/payments/webhook`
   with the same secret and the events `payment.captured` and `order.paid`.
3. Make one test purchase and confirm it shows as `paid` in the studio. Only then use live keys.

Sold online: Move With Ease, The Mindful Reset, Yoga Foundations. Server prices are in the
`product` table (paise). Keep them equal to the prices in `brand.ts`. Monthly and private
sessions remain enquiries. Refunds are made in the Razorpay dashboard and are not reflected here.

## Customise for a client

- Content, prices, schedule, batches, photos: `frontend/src/app/brand.ts`
- Colours and fonts: the tokens at the top of `frontend/src/styles.css`
- Photos: put files in `frontend/public/photos/` and set their paths in `brand.ts`
- Page titles (`app.routes.ts`), `index.html` metadata, the policy text and some
  copy in `home.html` still contain the demo brand. Edit them by hand until the CMS exists.

## Status

| Phase | State |
| --- | --- |
| 1. Design system, homepage, programme pages, mobile | Built. AI-generated demo photography is included (see docs/photo-prompts.md) |
| 2. Campaign pages, registration, booking | Partial: challenge page and link-in-bio; registration is local demo only |
| 3. Student dashboard | Not started |
| 4. Instructor admin | Partial: `/admin` for sign-ups, weekly classes and challenge seats. No content editing |
| 5. Java 21 / Spring Boot backend, Razorpay, integrations | Partial: registration API, batch capacity, CSV export. Razorpay one-time purchases (untested with real Razorpay). No subscriptions, refunds or messaging |
| 6. Testing, performance, security, deployment | Unit tests for core logic only |

Not yet done: OTP, dated class booking, email/WhatsApp, payments, sitemap, social preview
images, structured data, Lighthouse and accessibility audits.

## Phase 1 UAT checklist

- [ ] Header menu opens and each link reaches its section
- [ ] "What do you need today?" recommends a programme
- [ ] Registration shows errors, then confirms and downloads a calendar file
- [ ] All six programme pages open
- [ ] Check on a real phone inside Instagram's in-app browser
