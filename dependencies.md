# Inheritance Tax on Pensions Frontend – Dependencies

All outbound calls use the bootstrap `HttpClientV2` (`uk.gov.hmrc.http.client`), with the `HeaderCarrier` built from the incoming request and session (`HeaderCarrierConverter.fromRequestAndSession`). The platform therefore forwards the session's `Authorization` bearer token, the request and session IDs, and the True-Client-IP and port.

Service base URLs come from `microservice.services.<name>.{protocol,host,port}`. They are read either by `config.Service` (a `ConfigLoader` that builds `protocol://host:port`) in `FrontendAppConfig`, or by bootstrap for `auth`. Path templates are hard-coded in `FrontendAppConfig` and the connectors, not held in config. `ifs.timeout` (50s) is the request timeout for the scheme-details and minimal-details calls, which go through to IF/ETMP. Every other call uses the client's default timeout.

⚠️ **Observation:** the `InheritanceTaxOnPensionsConnector` URLs are built as a complete string and passed into `url"${...}"` as a single interpolation. The interpolator therefore doesn't encode any of the embedded values (PSTR, cache id, form bundle number, payment reference, version, search values). See `identifiers.md`.

## Overview

| # | Dependency | Type | Config key | Accessed via |
|---|---|---|---|---|
| 1 | auth | HTTP (platform) | `microservice.services.auth` | `IdentifierActionImpl` (bootstrap `AuthorisedFunctions`) |
| 2 | pension-administrator | HTTP | `microservice.services.pensionAdministrator` | `MinimalDetailsConnector`, `SessionDataCacheConnector` |
| 3 | pensions-scheme | HTTP | `microservice.services.pensionsScheme` | `SchemeDetailsConnectorImpl` |
| 4 | inheritance-tax-on-pensions (back end) | HTTP | `microservice.services.inheritanceTaxOnPensions` | `InheritanceTaxOnPensionsConnector` via `UserAnswersService`, `SubmissionListService`, `ReportRetrievalService`, `ReportSubmissionService` |
| 5 | address-lookup-frontend | HTTP + browser redirect | `microservice.services.addressLookupFrontend` | `AddressLookupFrontendConnector` via `AddressLookupFrontendService` |
| 6 | MongoDB | Datastore | `mongodb.uri` | `SessionSchemeDetailsRepository`, `SessionMinimalDetailsRepository`, `UserAnswersLockRepository` |
| 7 | Browser-facing platform frontends | Links/redirects | `urls.*`, `contact-frontend.*`, `feedback-frontend.*`, `microservice.services.feedback-frontend` | `FrontendAppConfig` |

## 1. auth

- **Base URL:** `microservice.services.auth`, local default `http://localhost:8500`.
- **Predicate:** `Enrolment("HMRC-PODS-ORG") or Enrolment("HMRC-PODSPP-ORG")`.
- **Retrievals:** `internalId`, `externalId`, `affinityGroup`, `allEnrolments`. The `PSAID` and `PSPID` identifiers are read from the enrolments.

| Outcome | Result |
|---|---|
| `NoActiveSession` | Redirect to `urls.login` with `continue=urls.loginContinue` |
| Other `AuthorisationException` | Redirect to MPS "you need to register" |
| Affinity group `Agent` | Redirect to `/unauthorised` |
| Both PSA and PSP enrolments | The role is resolved through `SessionDataCacheConnector` (see 2). If none is cached, redirect to MPS "administrator or practitioner" |
| Neither enrolment identifier present | Redirect to MPS "you need to register" |

## 2. pension-administrator

- **Base URL:** `microservice.services.pensionAdministrator`, local default `http://localhost:8205`.
- **Auth:** the forwarded user bearer token.

| Operation | Method & path | Code | Notes |
|---|---|---|---|
| Minimal details of the logged-in user | `GET /pension-administrator/get-minimal-details-self` | `MinimalDetailsConnector.fetch` | Header `loggedInAsPsa: true\|false`. Timeout `ifs.timeout`. A 404 whose body contains `no match found` becomes `Left(DetailsNotFound)`. A 403 whose body contains `DELIMITED_PSAID` becomes `Left(DelimitedAdmin)`. Any other non-2xx throws. |
| MPS session role | `GET /pension-administrator/journey-cache/session-data-self` | `SessionDataCacheConnector.fetch` | Reads `Option[SessionData]`, so a 404 gives `None`. `administratorOrPractitioner` must be `administrator` or `practitioner`. |

**Usage:** `AllowAccessAction` and `AllowAccessActionWithSessionCache` decide where to send the user from `MinimalDetails`. With `rlsFlag` and `deceasedFlag` both false, access is allowed. `deceasedFlag` redirects to MPS "contact HMRC". `rlsFlag` redirects to the PSA or PSP "update contact address" page. `DelimitedAdmin` redirects to MPS "cannot access de-registered". `DetailsNotFound` redirects to `/unauthorised`. A 403 `UpstreamErrorResponse` is also recovered to `/unauthorised`. Other errors reach the error handler, which returns 500.

⚠️ **Observation:** `FrontendAppConfig.urls.pensionPractitioner.updateContactDetails` is built from `urls.pension-administrator.updateContactDetails`, not `urls.pension-practitioner.updateContactDetails`. PSPs with the RLS flag are sent to the practitioner base URL joined to the *administrator* path (`/update-contact-address`, not `/update-contact-address-psp`).

## 3. pensions-scheme

- **Base URL:** `microservice.services.pensionsScheme`, local default `http://localhost:8203`.
- **Auth:** the forwarded bearer token. Timeout `ifs.timeout`.

| Operation | Method & path | Code | Notes |
|---|---|---|---|
| Scheme details (PSA) | `GET /pensions-scheme/scheme/{srn}` | `SchemeDetailsConnectorImpl.details(psaId, schemeId)` | Headers `idNumber`=SRN, `schemeIdType`=`srn`, `psaId`. Reads `Option[SchemeDetails]`, so a 404 gives `None` and the user is redirected to `/unauthorised`. |
| Scheme details (PSP) | `GET /pensions-scheme/psp-scheme/{srn}` | `SchemeDetailsConnectorImpl.details(pspId, srn)` | Headers `pspId`, `srn` |

**Fields used:** `schemeName`, `pstr`, `schemeStatus` (must be Open, Wound-up or Deregistered), `schemeType.name`, `pspDetails.authorisingPSAID` (checked in the PSP declaration), and `establishers[]` (company name, partnership name, or individual first/middle/last name).

**Caching:** both calls are cached per user in Mongo (see Datastore). Entry points and declarations use `AllowAccessAction`, which clears the cache and calls again. Intermediate pages use `AllowAccessActionWithSessionCache`, which reads the cache first.

## 4. inheritance-tax-on-pensions (back end)

- **Base URL:** `microservice.services.inheritanceTaxOnPensions`, local default `http://localhost:10710`.
- **Headers on every call** (`Constants`): `srn` (the SRN), `userName`, `schemeName`, and `requestRole` (`PSA`/`PSP`). `setUserAnswers` also sends `Csrf-Token: nocheck`. The bearer token is forwarded.

| Operation | Method & path | Code | Notes |
|---|---|---|---|
| Fetch draft | `GET /inheritance-tax-on-pensions/user-answers/{id}` | `fetchUserAnswers` | `id` = `{srn}-{uuid}`. 404 means no data. |
| Save draft | `PUT /inheritance-tax-on-pensions/user-answers` | `setUserAnswers` | Body is `UserAnswers` (`_id`, `srn`, `uuid`, `data`, `lastUpdated`). The response's `UserAnswers.uuid` is the new report's UUID when the draft was created with an empty `uuid`. |
| Delete draft | `DELETE /inheritance-tax-on-pensions/user-answers/{id}` | `deleteUserAnswers` | |
| Submit report | `POST /inheritance-tax-on-pensions/{pstr}/submit-report/{userAnswersId}` | `submitReport` | No body. The response is `success.ihtResponse.{formBundleNo, ihtPaymentReference, processingDate}`. An error message containing `duplicate submission` redirects to `/:srn/submission-error`. |
| List reports | `GET /inheritance-tax-on-pensions/{pstr}/submission-list?dateFrom&dateTo[&ihtPaymentReference\|&ihtReference\|&nino]` | `getSubmissionList` | The dates cover today minus 2 months to today (ISO). At most one search parameter is sent. The response is `ihtNoticeOverviewResponse.ihtNoticeDetails[]`. |
| Get report by version | `GET /inheritance-tax-on-pensions/ihtp/?pstr&ihtPaymentReference&versionNumber` | `getReport` | Returns a raw `HttpResponse`. The `uuid` response header and the `data` JSON are used. |
| Get report by form bundle | `GET /inheritance-tax-on-pensions/ihtp/?pstr&fbNumber` | `getReportByFbNumber` | Returns a raw `HttpResponse`. The `uuid` header and a `UserAnswers` body are used. |

**Error mapping:** all calls return `Either[UpstreamErrorResponse, _]`. Fetching a draft with any `Left` is treated as "no data" (logged). The most common save path, the `_ <- userAnswersService.set(...)` pattern in about 19 controllers, ignores a `Left`, and the journey continues. `InheritanceTaxReferenceController` returns 400 and shows the form again, and `PspDeclarationController` aborts the submission. A `Left` from submit, list or retrieve redirects to `/there-is-a-problem`.

⚠️ **Observation:** the `userName` header carries the name of the scheme's **first establisher**, falling back to the logged-in user's name only when the scheme has no establishers (`BaseService.schemeAdministratorOrPractitionerName`), even though the code names it the administrator's or practitioner's name.

⚠️ **Observation:** the frontend never checks the PSTR sent upstream against the request. It comes from the scheme-details response for the authorised SRN, which makes it trusted.

## 5. address-lookup-frontend

- **Base URL:** `microservice.services.addressLookupFrontend`, local default `http://localhost:9028`.

| Operation | Method & path | Code | Notes |
|---|---|---|---|
| Start journey | `POST /api/init` | `AddressLookupFrontendConnector.initJourney` | The body is an `AlfJourneyConfig`: labels from messages, `allowedCountryCodes` from `conf/countries.json`, `continueUrl` = `{host}/inheritance-tax-on-pensions/:srn/...address-lookup-continue...`, sign-out and feedback links. The browser is redirected to the `Location` response header, or to `continueUrl` if that header is missing. |
| Get confirmed address | `GET /api/confirmed?id={id}` | `getAddress` | `id` comes from the continue callback's query string. The response is an `AlfAddressData`, mapped to the five-line `PrAddress` by `PrAddress.fromAlfAddressData`. |

**Callbacks into this service:** `/:srn/address-lookup-continue[/-org]/{normalmode|checkmode}?id=` for PRs and `/:srn/beneficiary-address-lookup-continue/{mode}/:index?id=` for beneficiaries. Both are protected by the full auth chain.

## 6. Datastore (MongoDB)

`mongodb.uri` defaults to `mongodb://localhost:27017/inheritance-tax-on-pensions-frontend`.

| Collection | Repository | Key | Expiry | Purpose |
|---|---|---|---|---|
| `scheme-details` | `SessionSchemeDetailsRepository` | `_id` = auth `internalId` (+ `srn` field) | TTL index on `lastUpdated`, `mongodb.sessionTtl` (900s). `get` and `keepAlive` refresh it. | Cached `SchemeDetails` for the current scheme |
| `minimal-details` | `SessionMinimalDetailsRepository` | `_id` = auth `internalId` (+ `srn` field) | Same | Cached `MinimalDetails` |
| `locks` (default for `MongoLockRepository`) | `UserAnswersLockRepository` via `LockService` | lock id `{srn}-{uuid}`, owner = `internalId` | `mongodb.lockTtl` (900s), plus a TTL index on `expiryTime` | Exclusive editing lock per report |

**Encryption:** `EncryptedFormats` uses `SymmetricCryptoFactory.aesGcmCryptoFromConfig("mongodb.encryption")` when `mongodb.encryption.enabled=true`, and `NoOpCrypto` otherwise. The local default is `false`. The key is `mongodb.encryption.key`. Establisher names in `scheme-details` are written through `SensitiveDetails.sensitiveStringFormat` (crypto-aware).

⚠️ **Observation:** `MinimalDetails.encryptedFormat` takes the crypto implicit but builds its format from plain `Json.reads`/`Json.writes` and never brings the crypto-aware `SensitiveDetails.sensitiveStringFormat` into scope. The repository tests only check round-trips, so nothing shows that the email address and individual name are encrypted at rest in `minimal-details`.

⚠️ **Observation:** `SessionService.clearSession` and `cacheAllowAccessDetails` start two Mongo writes but wait only for the second one. The scheme-details write is fire-and-forget.

## 7. Auth guards

| Guard | Requires | Retrieves / produces |
|---|---|---|
| `IdentifierActionImpl` | Active session, a PSA or PSP enrolment, a non-Agent affinity group | `AdministratorRequest(internalId, externalId, psaId)` or `PractitionerRequest(..., pspId)` |
| `AllowAccessAction(srn)` | A valid SRN path, scheme details found, an allowed status, flags clear. Clears the session cache first. | `AllowedAccessRequest(schemeDetails, minimalDetails, srn)`. Caches both. |
| `AllowAccessActionWithSessionCache(srn)` | Same, but reads the cache first. Throws `IllegalArgumentException` (500) if the cached SRN differs from the path SRN. | Same |
| `DataRetrievalActionImpl` | – | Loads the draft `{srn}-{uuid}`, with `uuid` taken from the `uuid` query parameter or the session. Renews the lock. |
| `DataRequiredActionImpl` | Draft present | Otherwise redirects to `/there-is-a-problem` |
| `DataCreationActionImpl` | – | Creates an empty `UserAnswers({srn}-{uuid}, srn, uuid)` when none exists |
| `BeneficiaryAccessAction` | `areBeneficiariesKnown` ≠ false | Otherwise redirects to check your answers |

Usage: `SubmissionListController`, `CheckYourAnswersController`, `DeleteDraftReportController` and both declaration controllers use `AllowAccessAction`, which re-authorises. Most other journey pages use the cached variant. `KeepAliveController` and `AuthController` use only `IdentifierAction`.

## Inbound callers and callbacks

- Browsers, via MPS scheme dashboards linking to `/inheritance-tax-on-pensions/:srn/report-inheritance-tax-on-pension`.
- The address lookup frontend redirects the browser back to the continue URLs above.
- `GET /refresh-session` is called by the timeout dialog.
- Test-only routes (`testOnlyDoNotUseInAppConf.routes`): `GET /inheritance-tax-on-pensions/test-only/:srn/seed-pr-address` and `/test-only/:srn/:index/seed-beneficiary-address` seed fixed addresses into a draft.
- `health.Routes` (`/ping/ping`) and `hmrcfrontend.Routes`, `/assets/*`.

## Browser-facing URLs (config only)

`urls.login`, `urls.loginContinue`, `urls.signOut`, `urls.pensionSchemeEnquiry`, `urls.manage-pension-schemes.*` (overview, register, admin-or-practitioner, contact HMRC, cannot-access-deregistered, PSA and PSP scheme dashboards), `urls.pension-administrator.*`, `urls.pension-practitioner.*`, `contact-frontend.host` (beta feedback and report-a-problem), `feedback-frontend.host` (exit survey), `timeout-dialog.*`, and `tracking-consent-frontend.gtm.container`.

## Libraries

| Library | Version | Used for |
|---|---|---|
| `bootstrap-frontend-play-30` | 10.10.0 | HTTP client, auth, frontend filters, error handler base |
| `play-frontend-hmrc-play-30` | 13.19.0 | GOV.UK/HMRC components, timeout dialog |
| `hmrc-mongo-play-30` | 2.14.0 | `PlayMongoRepository`, `MongoLockRepository` |
| `crypto-json-play-30` | 8.4.0 | AES-GCM field encryption (`Sensitive`, `JsonEncryption`) |
| `domain-play-30` | 13.0.0 | `uk.gov.hmrc.domain.Nino` validation |

Scala 3.7.1, Play 3.0.

## Local development

- `sm2 --start IHTP_ALL` starts the dependencies. Run locally with `sbt run -Dplay.http.router=testOnlyDoNotUseInAppConf.Routes`, which enables the seed routes, on port 10711.
- Local defaults: auth 8500, pension-administrator 8205, pensions-scheme 8203, IHTP back end 10710, address-lookup-frontend 9028, auth-login-stub 9949, bas-gateway 9553, contact-frontend 9250, feedback-frontend 9514, and MPS frontends 8204/8201/8208.
