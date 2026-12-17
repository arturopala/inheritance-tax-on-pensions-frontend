# Inheritance Tax on Pensions Frontend – Data Validation

Validation happens almost entirely in **Play form mappings**. They check both shape and format against the downstream (ETMP-style) rules: character sets, lengths, NINO, IHT reference patterns, UK postcode, currency precision and date ordering. A failure re-renders the page with **HTTP 400** and GOV.UK error summaries. Path parameters are checked by binders and route regexes. Everything outside the forms is checked only structurally: Play JSON readers for upstream responses, and session or query values such as the report `uuid` and form bundle numbers, which are trusted as they are. Cross-page consistency, such as the payment notice date being after the date of death, is enforced only where one page reads another page's answer.

## Validation layers at a glance

| # | Layer | Mechanism | Where | On failure |
|---|---|---|---|---|
| 1 | Path binding | `PathBindable[Srn]` (`^S[0-9]{10}$`), route regex `$index<[1-2]?[0-9]>`, `Int` binder | `config.Binders`, `conf/app.routes` | 400 (bootstrap client-error page) for a bad SRN. 404 for an index that doesn't match the regex. |
| 2 | Identity and access | Auth predicate, enrolments, scheme status, flags | `IdentifierActionImpl`, `AllowAccessAction*` | Redirects (login, register, unauthorised, contact HMRC, and so on) |
| 3 | Journey state | Draft required, prerequisite answers present, `isAllowed` checks | `DataRequiredActionImpl`, `BeneficiaryAccessAction`, controllers, `CurrencyEntry.isAllowed` | Redirect to `/there-is-a-problem` or check your answers |
| 4 | Form fields | Play `Form` mappings with `regexp`, `maxLength`, `nonBlank`, `Nino.isValid`, date and currency formatters | `app/forms/**` | 400 and re-rendered view |
| 5 | Cross-field / cross-page | `BirthDeathDatesFormProvider.validate`, `PaymentNoticeDateFormProvider.validate`, `PspDeclarationFormProvider.isEqual` | forms | 400 |
| 6 | Upstream responses | Play JSON `Reads` (`execute[T]`, `validate`, `.as`) | models, connectors | Mostly a redirect to `/there-is-a-problem`. Some paths give 500 (see the error mapping). |
| 7 | Concurrency | Mongo lock `{srn}-{uuid}` | `LockService` | Redirect to `/report-locked` |

## Route and path parameters

| Parameter | Rule | Code |
|---|---|---|
| `srn` | `^S[0-9]{10}$`. Otherwise binding fails with "Invalid scheme reference number" (400). | `Binders.srnBinder`, `SchemeId.Srn.apply` |
| `index` (beneficiary) | Route regex `[1-2]?[0-9]` (0–29), bound as `Int`. `CurrencyEntry.isAllowed` also checks `0 <= index < 30` and that the earlier answers for that index exist. | `app.routes`, `BeneficiaryIhtPayableEntry`, `BeneficiaryInterestPayableEntry` |
| `uuid` (`/report-inheritance-tax-on-pension/:uuid`) | None. Any string is accepted and used in the lock id and cache id. | `SubmissionListController.onAmend` |
| `ihtPaymentReference`, `ihtVersion` (`/change/:ref/:version`) | None | `SubmissionListController.onChange` |
| `fbNumber` | None | `ConfirmationController`, `ViewPaidSubmissionReportController` |
| `id` query (address lookup continue) | `?= ""`. Blank redirects to journey recovery, any other value is passed to address lookup. | `AddressLookupContinueController`, `BeneficiaryAddressController.continue` |
| `page` query (lists) | `toIntOption`, clamped to `[1, totalPages]` | `SubmissionListUtil.prepare` |
| `uuid` query or session | None. Read with `getQueryString("uuid").orElse(session("uuid"))`. | `DataRetrievalActionImpl`, `DataCreationActionImpl` |
| `mode`, `journeyRole` | Fixed in the routes file. `journeyRoleBinder` maps unknown names to `Unknown`. | `Binders` |

## Request headers

This is a browser frontend: requests are form `POST`s and `GET`s. No custom inbound headers are read. Platform filters apply CSRF (Play's `CSRFFilter`, through the bootstrap frontend filters), CSP (`play.filters.csp.CSPFilter`) and session cookies.

## Request bodies (forms)

Every form re-renders with **400** and message-key errors.

| Form | Field(s) | Normalisation | Rules |
|---|---|---|---|
| `InheritanceTaxReferenceFormProvider` | `value` | If it doesn't already match, whitespace is removed and the value upper-cased | Required, `^[AF]\d{6}/\d{2}[A-Z]$` |
| `IndividualNameFormProvider`, `BeneficiaryNameFormProvider` (deceased, PR individual, PR organisation contact, beneficiary individual, trust contact) | `title?`, `firstForename`, `secondForename?`, `surname` | Trim, collapse repeated spaces | `nameRegex` (European letters, single `' -` separators). Title ≤ 4, others ≤ 35. |
| `OrganisationNameFormProvider`, `BeneficiaryTrustNameFormProvider` | `value` | Trim, collapse spaces | Non-blank, `orgAndTrustNameRegex`, ≤ 160 |
| `NinoFormProvider`, `BeneficiaryNinoFormProvider` | `value` | Remove whitespace, upper-case | `uk.gov.hmrc.domain.Nino.isValid` |
| `NoNinoReasonFormProvider`, `BeneficiaryNoNinoReasonFormProvider` | `noNinoReason` / `beneficiaryNoNinoReason` | Trim, collapse spaces | ≤ 160, `^[a-zA-Z0-9\- \t,.'/()]+$` |
| `BirthDeathDatesFormProvider` | `dateOfBirth.{day,month,year}`, `dateOfDeath.*` | Whitespace removed. Month accepts a number, a full name or a 3-letter abbreviation. | Day 1–31, month 1–12, real date. Birth after 1900-01-01 and in the past. Death in the past and on or after `birth-death-dates.earliest-date-of-death` (1900-02-01). Birth before death. |
| `PaymentNoticeDateFormProvider` | `dateThePensionSchemeReceivedNoticeToPay.*` | Whitespace removed | Valid date, strictly after the date of death (read from `BirthDeathDatesPage`), before today |
| `CurrencyEntryFormProvider` (IHT payable, interest payable, per-beneficiary) | `value` | Remove `,` and spaces. A leading `£` is allowed. | Numeric, ≤ 2 decimal places, `0 ≤ x ≤ 999,999,999.99` |
| `PrAddressFormProvider`, `BeneficiaryAddressFormProvider` (manual change pages) | `addressLine1`, `2?`, `3?`, `addressLine4` (town), `postCode?`, `addressLine5?` | Trim, collapse spaces. Postcode upper-cased. | Lines 1 and 4 required. All lines match `addressLineRegex` and are ≤ 35. Postcode matches `ukPostcodeEtmpsRegularExpr` and is ≤ 8. The country comes from the stored address, not the form. |
| `SearchFormProvider` | `value` | Trim, remove spaces, upper-case | Must match the IHT reference **or** the IHT payment reference (`^[AF]\d{6}/\d{2}[A-Z]\d{6}$`) **or** a valid NINO |
| `PspDeclarationFormProvider` | `value` | If it doesn't already match, whitespace is removed and the value upper-cased | `^A[0-9]{7}$`, and equal to the scheme's `authorisingPSAID` (`isEqual`; if the scheme has none, nothing can match) |
| Yes/no and enum forms (`HasNino`, `DidPrSubmit`, `AreBeneficiariesKnown`, `DeleteDraftReport`, `RemoveBeneficiary`, `BeneficiaryList`, `PrType`, `WhoRepresentsEstate`, `BeneficiaryType`) | `value` | – | Required, and a valid boolean or enum value |

**What is not checked:**
- The total number of beneficiaries is limited only by the route regex (30). The list page doesn't block "add another" at 30. The next index would fail the route regex (404).
- No form compares a beneficiary NINO with the deceased's NINO, or checks NINOs for duplicates across beneficiaries.
- No check that the IHT amounts add up, or that interest relates to tax.
- **Addresses returned by address lookup are not re-validated** against `addressLineRegex`, the 35-character limit or the postcode regex. `PrAddress.fromAlfAddressData` only requires a non-blank first line. Only the manual change pages apply the ETMP rules.

**Normalisation and derivation**

| Rule | Where |
|---|---|
| Address-lookup town becomes `addressLine4`. Without a town, the last line is used. | `PrAddress.fromAlfAddressData` |
| A PO box is prefixed with "PO Box" and put first, unless it duplicates an existing line | `PrAddress.addressLines` |
| GB: the postcode goes in `postCode`. Non-GB: the postcode goes in `addressLine5`. | `PrAddress.fromAlfAddressData` |
| A search value is routed to `ihtPaymentReference`, `ihtReference` or `nino` according to the regex it matches | `SubmissionListService` |
| Payment due date = notice date (or today) + 35 days | `IhtpBaseController.calculateDueDateDefaultToNow` |

## External validation services

- **Address lookup frontend:** the user picks or enters an address there. Allowed countries are limited to `conf/countries.json`. This service accepts the confirmed address if its first line is non-blank. A failed `GET /api/confirmed` throws inside the `Future`, so the user gets 500 from the error handler (fail closed).
- **pensions-scheme / pension-administrator:** they authorise the user against the SRN (see `dependencies.md`). 404 is treated as unauthorised, 403 is recovered to unauthorised, and any other error gives 500 (fail closed).

## Outbound payload validation

No JSON schemas are bundled or used. `UserAnswers` is sent as free-form `data` JSON, and the back end is expected to validate it before submission. The submit call sends no body: the back end submits its stored copy.

## Upstream response validation

| Response | Validation | Failure result |
|---|---|---|
| `SchemeDetails` | `Reads` requires `schemeName`, `pstr`, a known `schemeStatus` and `schemeType.name`. Establishers are discriminated by `establisherKind`. | `JsValidationException` inside the `Future`: 500 |
| `MinimalDetails` | `Json.reads` (all fields required except names) | 500 |
| `SessionData` | `administrator` or `practitioner` | 500 |
| `UserAnswers` (fetch/save) | `_id`, `srn`, `uuid`, `data`, `lastUpdated` | Parse failure surfaces as `Left` or an exception. A fetch `Left` is treated as no data. |
| `IhtpOverviewResponse` | `ihtVersion`, `inheritanceTaxReference` and `ihtStatus` required, the rest optional | `Left` or exception, then journey recovery or 500 |
| `IhtpReportSubmissionResponse` | `success.ihtResponse.{formBundleNo, ihtPaymentReference, processingDate}` | 500 |
| `getReport` (change) | `response.header("uuid").get` | ⚠️ `NoSuchElementException`: **500** if the header is missing (`SubmissionListController.onChange`, `ConfirmationController.onChange`) |
| `getReport` (change mode CYA) | `(response.json \ "data").as[JsObject]` | ⚠️ **500** if `data` is missing |
| `getReportByFbNumber` (view) | `validate[UserAnswers].asOpt`, plus the required pages | Journey recovery |
| `AlfAddressData` | `Json.format` (country code and name required) | 500 |

## Inbound callbacks

Address lookup continue: `id` must be non-blank (otherwise journey recovery), and the auth chain applies. No other webhooks.

## Cache / opaque stores

- **Session caches** (`scheme-details`, `minimal-details`): stored and read back with the same formats. If the cached `srn` differs from the path SRN, `SessionService` throws `IllegalArgumentException` inside the `Future` and the user gets **500**. This happens to users who switch schemes in another tab and then land on a page that uses the cache. Entry pages avoid it by clearing the cache first.
- **Back-end user answers:** `data` is free-form JSON. The frontend reads pages with `Reads.optionNoError`, so malformed values read as "not answered".

## Error mapping summary

| Source | Exception/value | HTTP to caller |
|---|---|---|
| Path SRN binder | `Left("Invalid scheme reference number")` | 400 |
| Index regex mismatch | no route | 404 |
| Form errors | `formWithErrors` | 400 |
| Search POST with no `value` field | `formWithErrors.data("value")` raises `NoSuchElementException` | 500 (`SubmissionListController`, `PaidReportsController`) |
| Auth | `NoActiveSession` / `AuthorisationException` | 303 to login / register |
| Scheme / minimal details | 404 / 403 / flags | 303 to unauthorised or an MPS page |
| Scheme / minimal details | other 4xx/5xx, JSON errors | 500 |
| Session cache SRN mismatch | `IllegalArgumentException` | 500 |
| Draft missing | `DataRequiredAction` | 303 to `/there-is-a-problem` |
| Lock held by another user | `acquireOrRenew` false | 303 to `/report-locked` |
| Draft save `Left` (most pages) | ignored | 303 to the next page (data not saved) |
| Submit `Left` with "duplicate submission" | – | 303 to `/:srn/submission-error` |
| Submit / list / retrieve `Left` | – | 303 to `/there-is-a-problem` |
| Missing `uuid` header, missing `data` | `.get` / `.as` | 500 |

## Recommendations

1. Re-validate addresses from address lookup against the same rules as the manual address forms (line regex, 35 characters, postcode), or configure address lookup with matching limits, so that a submission cannot fail upstream.
2. Handle `Left` from `userAnswersService.set` everywhere, as `InheritanceTaxReferenceController` does, so that a save failure doesn't silently lose answers.
3. Replace `response.header("uuid").get`, `.as[JsObject]` and `formWithErrors.data("value")` with safe lookups that redirect to journey recovery.
4. Validate the `uuid`, `fbNumber`, `ihtPaymentReference` and `ihtVersion` path segments (UUID, numeric and reference formats) before using them in lock ids and upstream URLs.
5. In `SessionService`, treat an SRN mismatch in the cache as a cache miss (clear and refetch) instead of throwing.
6. Block "add another beneficiary" when 30 is reached, rather than letting the next link 404.
