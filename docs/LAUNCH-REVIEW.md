# Studio launch review

## Scope

Review the release candidate in the same configuration intended for the instructor. The repository checks cover disposable data, the demo site, managed configuration validation and simulated providers. They cannot establish production readiness for a particular domain, account or VM. This is a defensive engineering review of application controls and release procedures. No production system was tested.

| Area | Controls and regression coverage | Verify for the client |
| --- | --- | --- |
| Instructor access | Role-based API access, owner email challenge, session expiry, clearing client state on exit, no-store admin responses and frame restrictions | Verify owner inbox delivery, staff permissions, revocation and sign-out across devices. Require individual accounts. |
| Studio separation | Dedicated Compose projects, isolated credentials and media, policy identity and port checks, host matching, trial expiry | Use two staging installations with different records. Confirm the correct domain, Host header, backup target and policy directory for each. |
| Draft publishing | Browser-only homepage preview, revision checks and required launch fields | Review uploaded image rights, testimonials, schedules, policies, translations and mobile layout. Media uploads persist independently. Check published prices against provider plan amounts. |
| Browser and API | API responses use private no-store. Admin pages deny framing. Public pages allow same-origin previews. Browser policies restrict object embeds and base URLs. Only fingerprinted bundles use immutable caching. | Confirm HTTPS, cache bypass for HTML and API, service worker update, origin restrictions and visitor IP handling through the tunnel. Rate limits are per application instance. Do not trust arbitrary forwarded IP headers. |
| Payments | Server quotes, webhook and refund tests, expiry and membership coverage | Use a provider test account for successful and abandoned payments, delayed confirmation, cancellation, dispute handling, refunds and invoice checks. Confirm reconciliation and alert ownership before live credentials. |
| Data protection | Journal separation, signed-in access checks, opt-in reminders, private media and backup restoration fixtures | Set retention and deletion procedures. Verify operator access, encrypted offsite backups, key recovery and an isolated restore with the client's chosen recovery targets. |
| Operations | Release preflight, test stack, upload quotas, health checks | Review current dependency and base image advisories in the deployment environment. Test representative traffic, disk and memory limits, mail failures, alerting and rollback. Keep the private console off public routes. |

## Approval record

Record the commit, studio ID, stage, domain, verification date, approver and links to test evidence in the private release log. Omit passwords, personal records, tokens and payment details. Hold launch for unresolved access, isolation, billing or restore failures. Re-run checks after any material configuration change.
