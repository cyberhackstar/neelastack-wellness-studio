# AĀRA Wellness

White-label yoga and wellness creator platform by Neelastack. **Demonstration brand and data.**

## Run

Node 22+.

    cd frontend
    npm ci
    npm start        # http://localhost:4200
    npm test
    npm run build    # prerendered output in dist/aara-wellness

## Customise for a client

- Content, prices, schedule, batches, photos: `frontend/src/app/brand.ts`
- Colours and fonts: the tokens at the top of `frontend/src/styles.css`
- Photos: put files in `frontend/public/photos/` and set their paths in `brand.ts`
- Page titles (`app.routes.ts`), `index.html` metadata, the policy text and some
  copy in `home.html` still contain the demo brand. Edit them by hand until the CMS exists.

## Status

| Phase | State |
| --- | --- |
| 1. Design system, homepage, programme pages, mobile | Built. Photography is placeholder illustration (see docs/photo-prompts.md) |
| 2. Campaign pages, registration, booking | Partial: challenge page and link-in-bio; registration is local demo only |
| 3. Student dashboard | Not started |
| 4. Instructor admin | Not started |
| 5. Java 21 / Spring Boot backend, Razorpay, integrations | Not started |
| 6. Testing, performance, security, deployment | Unit tests for core logic only |

Not yet done: OTP, seat limits, email/WhatsApp, payments, sitemap, social preview
images, structured data, Lighthouse and accessibility audits, Docker.

## Phase 1 UAT checklist

- [ ] Header menu opens and each link reaches its section
- [ ] "What do you need today?" recommends a programme
- [ ] Registration shows errors, then confirms and downloads a calendar file
- [ ] All six programme pages open
- [ ] Check on a real phone inside Instagram's in-app browser
