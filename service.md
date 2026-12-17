# Inheritance Tax on Pensions Frontend – Summary

## Purpose

This service is the web front end that pension scheme administrators (PSAs) and pension scheme practitioners (PSPs) use to report Inheritance Tax (IHT) due on the unused pension funds of a deceased scheme member. It sits within the Manage Pension Schemes (MPS) family of services. Users reach it from a scheme dashboard, sign in with a Government Gateway account that holds a PSA or PSP enrolment, and work on reports for one pension scheme at a time.

The service has a UI: it renders GOV.UK-styled pages and question-by-question journeys. It holds no report data itself. Draft and submitted reports belong to the Inheritance Tax on Pensions back end, which this frontend calls for every save, fetch, delete and submission. Scheme and user details come from the pension scheme and pension administrator services. Address capture is handed off to the shared address lookup service.

## Main Capabilities

### 1. Access control and scheme eligibility
- Only users with a PSA or PSP enrolment can enter. Agents are refused. Users who hold both enrolments must first have chosen which role to act in, a choice made in the MPS session.
- Every scheme page checks that the user is linked to the scheme and that the scheme's status is Open, Wound-up or Deregistered.
- Users flagged as deceased are sent to "contact HMRC". Users flagged as having returned letters (RLS) are sent to update their contact address. Delimited (de-registered) administrators are sent to a "cannot access" page.
- On entry points and before declaration, the scheme and user details are fetched again. On intermediate pages they are served from a short-lived session cache.

### 2. Report overview: in-progress and paid reports
- Lists the scheme's reports from the last two months. In-progress and submitted reports appear on one list. Paid reports, those with status "Allocated", appear on a separate list. Both lists are paginated, 15 per page by default.
- Users can search by IHT reference, IHT payment reference or National Insurance number. The search value must match one of those formats.
- From the list, a user can resume a draft, change a submitted report, or view a submitted or paid report.

### 3. Report drafting journey
A question-by-question journey with "check your answers" and change links:
- **Deceased:** IHT reference, name, whether they had a NINO (the NINO, or the reason there isn't one), and dates of birth and death. The date of birth must fall after 1900 and before the date of death, and the date of death must be on or after a configurable earliest date.
- **Representative of the estate:** who represents the estate, and whether the personal representative (PR) is an individual or an organisation. Then the PR's name, or organisation name and contact name, and the PR's address, captured through address lookup or entered manually on the change page.
- **Payment notice:** whether the PR submitted the IHT payment notice, and the date the scheme received the notice to pay. That date must be after the date of death and in the past.
- **Beneficiaries:** whether beneficiaries are known. If they are, up to 30 beneficiaries can be recorded, each an individual or a trust or organisation, with a name or contact name, an address, a NINO or the reason there isn't one, the IHT payable and the interest payable. If they aren't, a single IHT amount and interest amount are recorded instead. Amounts run from £0 to £999,999,999.99, with at most 2 decimal places.
- Each answer is saved to the back end as soon as it is entered. The user can leave and resume, and can delete a draft after confirming.

### 4. Concurrency control (report locking)
- While a user edits a report, the service holds a lock on that report, keyed by scheme and report, for 15 minutes by default. Each page view and the keep-alive endpoint renew it.
- A second user who opens a report that is locked to someone else sees a "report locked" page.
- The lock is released on submission, on deletion, on sign-out and when the user returns to the overview list.

### 5. Declaration and submission
- PSAs confirm a declaration. PSPs must also enter the ID of the PSA who authorised them, and it must match the authorising PSA ID recorded on the scheme.
- On submission the back end returns a form bundle number and an IHT payment reference. The confirmation page shows the payment reference, a payment due date (35 days after the notice date) and the user's email address.
- ⚠️ **Observation:** the "amount to pay" shown on the confirmation page is currently a hard-coded placeholder (`IhtpBaseController.calculateNeedToPay`, marked TODO IHTP-665), not a total of the entered amounts.
- The back end can report a duplicate submission. The user then sees a dedicated error page.

### 6. Viewing and changing submitted reports
- A submitted or paid report can be fetched by payment reference and version, or by form bundle number. It is shown read-only, or reopened under a lock for amendment.
- In change mode, submission is blocked until the answers differ from the version on record.

### 7. Session management
- A timeout warning appears after 15 minutes of inactivity, with a 2-minute countdown. The keep-alive endpoint renews the session caches and the report lock.
- Sign-out clears the session caches, releases the report lock, and sends the user either to the exit survey or to a signed-out page.

## Cross-cutting Concerns

- **Authentication and authorisation:** Government Gateway sign-in through the auth service. Access requires a PSA or PSP enrolment, a link to the scheme confirmed by the pension scheme service, a valid scheme status, and no blocking flags on the user record.
- **Auditing:** the service sends no explicit audit events. Only the platform's default frontend auditing applies.
- **Validation and transformation:** form-level validation follows the downstream (ETMP-style) formats: name and address character sets, lengths, UK postcode, NINO, IHT reference formats, currency precision and date rules. Input is normalised by trimming, collapsing whitespace and upper-casing references. Addresses returned by address lookup are reshaped into the service's five-line address format.
- **Data protection:** the session caches hold scheme details and the user's minimal details, and expire after 15 minutes. Field-level encryption of personal data can be switched on (`mongodb.encryption.enabled`). Report content is stored only by the back end.
- **Feature toggles:** none, apart from the encryption flag and the test-only routes. The test-only routes are enabled only with the test router and seed address data.

## Dependencies (generic)

| Kind | Role |
|---|---|
| Authentication service | Sign-in session, enrolments (PSA ID / PSP ID), internal and external IDs, affinity group |
| Pension administrator service | User's minimal details (name, email, flags) and the MPS role chosen for dual-enrolled users |
| Pension scheme service | Scheme details for the PSA or PSP: name, PSTR, status, establishers, authorising PSA |
| Inheritance Tax on Pensions back end | Storing, fetching and deleting draft reports, report lists, report retrieval and submission |
| Address lookup service | Postcode or manual address capture journeys |
| Document database (MongoDB) | Short-lived session caches and report locks |
| Platform frontends | Sign-in, sign-out, contact/feedback, exit survey, MPS dashboards |

## In One Sentence

A GOV.UK frontend that lets pension scheme administrators and practitioners draft, lock, submit and review reports of Inheritance Tax due on a deceased member's unused pension funds, storing every answer in the IHTP back end.
