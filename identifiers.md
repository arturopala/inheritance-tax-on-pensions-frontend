# Inheritance Tax on Pensions Frontend – Business Identifiers

This document lists every business and technical identifier the frontend handles: where it comes from, where it goes and how it is validated. Validation rules come from three sources:

- **Local:** binders, route regexes and form regexes in this repo (`config.Binders`, `forms.mappings.Regex`).
- **Library:** domain wrapper types from HMRC libraries, here `uk.gov.hmrc.domain.Nino` (`domain-play-30` 13.0.0), whose `isValid` applies the HMRC NINO pattern and prefix exclusions. The service's own `PsaId`/`PspId` (`models.PensionSchemeId`) are plain wrappers with no checks.
- **Contract:** schema patterns in bundled JSON or OpenAPI schemas. **None are bundled in this repo.** The local form regexes are described in code as the ETMP formats (`ukPostcodeEtmpsRegularExpr`), but no schema exists to compare them with.

Terminology: *SRN* = scheme reference number. *PSTR* = pension scheme tax reference. *uuid* = the back-end report identifier. *fbNumber* = ETMP form bundle number. *IHT reference* = HMRC IHT case reference. *IHT payment reference* = IHT reference + 6 digits, issued on submission.

## Summary

| Identifier | Identifies | Format (local) | Local validation | Enters via | Main uses |
|---|---|---|---|---|---|
| SRN | Pension scheme | `S` + 10 digits | ✅ binder | Path `:srn` (untrusted), checked against the user by pensions-scheme | Upstream URL and headers (`srn`, `idNumber`), lock and cache keys, session cache `srn` |
| PSTR | Scheme for tax | – | ❌ (from upstream) | `SchemeDetails.pstr` (trusted) | Back-end URL path and query |
| PSA ID | Administrator | `A` + 7 digits (declaration form) | ⚠️ only in the PSP declaration | Auth enrolment `HMRC-PODS-ORG/PSAID` (trusted). PSP declaration form (untrusted, matched to the scheme's `authorisingPSAID`). | `psaId` header, role, saved answer `PspDeclarationPsaIdPage` |
| PSP ID | Practitioner | – | ❌ | Auth enrolment `HMRC-PODSPP-ORG/PSPID` (trusted) | `pspId` header |
| internalId | Auth user | opaque | – | Auth (trusted) | Session cache `_id`, lock owner |
| externalId | Auth user | opaque | – | Auth (trusted) | Carried in the request, not otherwise used |
| uuid | Report (draft/version) | opaque (back-end issued) | ❌ | Back-end response body or `uuid` header (trusted). Path `:uuid`, query `uuid`, session `uuid` (untrusted). | Cache id `{srn}-{uuid}`, lock id, `UserAnswers.uuid` |
| User-answers id | Draft record | `{srn}-{uuid}` | derived | Derived | Back-end URL path `/user-answers/{id}`, `/submit-report/{id}` |
| IHT reference | IHT case | `^[AF]\d{6}/\d{2}[A-Z]$` | ✅ form | Form (untrusted) | Saved answer, search query `ihtReference` |
| IHT payment reference | Payment | `^[AF]\d{6}/\d{2}[A-Z]\d{6}$` | ✅ search only | Submit response (trusted). Path `:ihtPaymentReference` (untrusted). Search form. | Session `PAYMENT_REFERENCE`, back-end query, confirmation page |
| IHT version | Report version | – | ❌ | Path `:ihtVersion`. `userAnswers.data.ihtVersion`. | Back-end query `versionNumber` |
| Form bundle number | ETMP submission | – | ❌ | Submit response (trusted). Path `:fbNumber` (untrusted). | Session `FORM_BUNDLE_NO`, back-end query `fbNumber` |
| NINO (deceased, beneficiary) | Individual | HMRC NINO | ✅ library | Form (untrusted). Search form. | Saved answers, search query `nino` |
| Address lookup id | Confirmed address | opaque | blank check only | Callback query `id` (untrusted) | `GET /api/confirmed?id=` |
| Beneficiary index | Position in list | 0–29 | ✅ route regex | Path `:index` | JSON path in user answers |

## Scheme identifiers (SRN, PSTR)

- **Lifecycle:** the SRN is issued at scheme registration and arrives in every scheme URL from the MPS dashboard. The PSTR is never taken from the user: it is read from the pensions-scheme response for the authorised SRN.
- **Trust:** the SRN in the path is untrusted until `AllowAccessAction*` gets scheme details for the user's PSA or PSP ID. It counts as authorised when pensions-scheme returns the details (a 404 or 403 is treated as unauthorised). The back-end calls then send the **path** SRN in the `srn` header and the **upstream** PSTR in the URL. Both come from the same authorised request, so they agree.
- **Validation:** local `^S[0-9]{10}$` (`SchemeId.Srn`). A mismatch fails binding (400). `Pstr` has no checks.
- **Mismatch risk:** the session caches are keyed by `internalId` only, and record `srn` as a field. A cached SRN that differs from the path SRN throws (500) instead of refetching.

## User and enrolment identifiers

- **PSA ID / PSP ID:** these come only from auth enrolments (trusted). Users with both enrolments get their role from the pension-administrator session cache. The IDs are not format-checked locally. `PsaId`/`PspId` are unchecked case classes.
- **PSP declaration:** the PSP types the authorising PSA ID. It is normalised (whitespace removed, upper-cased), must match `^A[0-9]{7}$`, and must equal `SchemeDetails.authorisingPSAID`. It is then stored in the draft and submitted. This is an untrusted value, but it is checked against trusted data.
- **internalId:** the session-cache `_id` and the lock owner, so locks are per user. **externalId** is retrieved but never used.
- **`userName` header:** this is not an identifier, but note that it carries the first establisher's name, not the user's.

## Report identifiers (uuid, user-answers id, payment reference, version, form bundle number)

- **uuid:** the back end issues it when a draft with an empty `uuid` is first saved (`InheritanceTaxReferenceController.onSubmit` reads `returnedUserAnswers.uuid`), or returns it in the `uuid` header of report retrievals. It is then stored in the Play session and copied from the session or the `uuid` query parameter on every request.
- **Untrusted entry:** `GET /:srn/report-inheritance-tax-on-pension/:uuid` takes any `uuid` from the path, takes a lock on `{srn}-{uuid}` and stores the value in the session. `DataRetrievalAction` also accepts `?uuid=` on **any** page. The frontend never checks that the uuid belongs to the SRN. That is left to the back end, which receives the `srn` header alongside the `{srn}-{uuid}` id.
- **User-answers id:** `{srn}-{uuid}`, built in `DataRetrievalActionImpl` and `DataCreationActionImpl`. A new draft starts as `{srn}-` (empty uuid) until the back end assigns one.
- **IHT payment reference and form bundle number:** issued by the submit response and kept in the session for the confirmation page. They also arrive from list links as path segments, with no local format check, and are interpolated into the back-end query string.
- **IHT version:** a path segment on change links, or `data.ihtVersion` in the draft. Not validated.

⚠️ **Observation:** `uuid`, `fbNumber`, `ihtPaymentReference` and `ihtVersion` from the path, and the derived user-answers id, are interpolated **unencoded** into back-end URLs (`FrontendAppConfig.get*Url`, passed whole into `url"$..."`). A value containing `/`, `?`, `&` or `#` could change the path or add query parameters on the back-end call, for example `fbNumber` = `x&pstr=...`. Play path segments are URL-decoded before they reach the controller. How much this matters depends on the back end's own checks.

## Party identifiers

| Identifier | Frontend key(s) | Upstream key (per flow) | Local rule | Contract rule |
|---|---|---|---|---|
| Deceased NINO | form `value`, page `NinoPage` | stored in `data` (JSON path from the page). Search: query `nino`. | `Nino.isValid` after removing whitespace and upper-casing | none bundled |
| Beneficiary NINO | form `value`, page `BeneficiaryNinoPage(index)` | stored in `data` | Same | none bundled |
| IHT reference | form `value`, `InheritanceTaxReferencePage` | `data`. Search: `ihtReference`. | `^[AF]\d{6}/\d{2}[A-Z]$` | none bundled |
| IHT payment reference | search `value` | `ihtPaymentReference` | `^[AF]\d{6}/\d{2}[A-Z]\d{6}$` | none bundled |
| Authorising PSA ID | form `value`, `PspDeclarationPsaIdPage` | `data` | `^A[0-9]{7}$` and equal to the scheme's value | none bundled |

**Normalisation:** NINO and search values have whitespace removed and are upper-cased. The IHT reference and the PSA ID are upper-cased and have whitespace removed only if they don't already match the regex. A search value is routed to one query parameter according to the first pattern it matches. A value that matches none is rejected by the form first.

⚠️ **Observation:** the IHT reference contains `/`, and it goes unencoded into the `submission-list` query string. A `/` is legal in a query, so this is harmless here, but it is worth encoding consistently.

## Technical identifiers

- **Lock id:** `{srn}-{uuid}`, owner = `internalId`, TTL `mongodb.lockTtl`.
- **Session keys:** `uuid`, `PAYMENT_REFERENCE`, `FORM_BUNDLE_NO`, `DUE_DATE`, `NEED_TO_PAY`. They are cleared on list pages and when changing or amending a report.
- **Address lookup id:** taken from the callback query and passed to address lookup as an encoded query parameter (it is interpolated in a query position, which the `url""` interpolator encodes). Its ownership is not checked locally. A user could replay another journey's id, but address lookup ids are not tied to a scheme anyway.

## Validation coverage matrix

| Identifier | Format checked locally? | Checked against the authenticated user? | Encoded when put in a URL? |
|---|---|---|---|
| SRN | ✅ | ✅ (via pensions-scheme) | ⚠️ path built inside `url"${...}"` from a validated value, so safe in practice |
| PSTR | ❌ | ✅ (from authorised scheme details) | ❌ unencoded |
| PSA ID / PSP ID (enrolment) | ❌ | ✅ (auth) | n/a (headers) |
| Authorising PSA ID (PSP form) | ✅ | ✅ (equals the scheme's value) | n/a |
| uuid | ❌ | ⚠️ back end only, via the `srn` header | ❌ unencoded |
| User-answers id | ❌ (derived) | ⚠️ back end only | ❌ unencoded |
| fbNumber | ❌ | ⚠️ back end only (scoped by PSTR) | ❌ unencoded |
| IHT payment reference (path) | ❌ | ⚠️ back end only | ❌ unencoded |
| IHT version | ❌ | ⚠️ back end only | ❌ unencoded |
| IHT reference / NINO (search) | ✅ | n/a | ❌ unencoded (values contain only safe characters, apart from `/`) |
| Address lookup id | ⚠️ non-blank | ❌ | ✅ |
| Beneficiary index | ✅ | n/a | n/a |

## Recommendations

1. Build the back-end URLs with `url"$base/inheritance-tax-on-pensions/user-answers/$id"` style interpolation, or with explicit `URLEncoder` calls, so that every value is encoded, not passed in as one pre-built string.
2. Validate `uuid` as a UUID, and `fbNumber` and `ihtVersion` as numbers, at the route or binder level. Reject `?uuid=` on pages that shouldn't switch reports.
3. Key the session caches by `internalId` and SRN, or treat an SRN mismatch as a cache miss, so that switching schemes doesn't cause a 500.
4. Add format checks for PSA IDs (`^A[0-9]{7}$`, as the declaration form already uses) and PSP IDs from enrolments, or at least log anomalies.
5. If the back end publishes a schema for user answers or submission, bundle it and compare its patterns with the local regexes.
