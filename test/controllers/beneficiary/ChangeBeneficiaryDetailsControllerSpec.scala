/*
 * Copyright 2026 HM Revenue & Customs
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package controllers.beneficiary

import base.SpecBase
import pages.{AreBeneficiariesKnownPage, IhtPayablePage, InterestPayablePage}
import pages.beneficiary.*
import models.beneficiary.BeneficiaryType
import models.{JourneyRole, NormalMode}
import play.api.test.FakeRequest
import play.api.test.Helpers.*
import viewmodels.CheckAnswers.beneficiary.*
import viewmodels.govuk.summarylist.SummaryListViewModel
import views.html.beneficiary.ChangeBeneficiaryDetailsView

class ChangeBeneficiaryDetailsControllerSpec extends SpecBase {
  private val answersWithBeneficiary = emptyUserAnswers
    .set(AreBeneficiariesKnownPage, true)
    .success
    .value
    .set(BeneficiaryTypePage(testIndex), BeneficiaryType.Individual)
    .success
    .value
    .set(BeneficiaryNamePage(testIndex, JourneyRole.BeneficiaryIndividual), individualName)
    .success
    .value

  private def onPageLoadFakeRequest =
    FakeRequest(GET, controllers.beneficiary.routes.ChangeBeneficiaryDetailsController.onPageLoad(srn, testIndex).url)

  private def onPageLoadContinueFakeRequest =
    FakeRequest(
      GET,
      controllers.beneficiary.routes.ChangeBeneficiaryDetailsController.onPageLoadContinue(srn, testIndex).url
    )

  "ChangeBeneficiaryDetails Controller" - {
    "onPageLoad redirects to onPageLoadContinue when data is incomplete" in {
      val application = applicationBuilder(userAnswers = Some(answersWithBeneficiary)).build()

      running(application) {
        val request =
          onPageLoadFakeRequest

        val result = route(application, request).value

        status(result) mustEqual SEE_OTHER
        redirectLocation(result).value mustEqual controllers.beneficiary.routes.ChangeBeneficiaryDetailsController
          .onPageLoadContinue(srn, testIndex)
          .url
      }
    }

    "onPageLoad must return OK when data is complete" in {
      val userAnswers = answersWithBeneficiary
        .set(pages.beneficiary.BeneficiaryHasNinoPage(0), true)
        .get
        .set(pages.beneficiary.BeneficiaryNinoPage(0), testNino)
        .get
        .set(pages.beneficiary.BeneficiaryIhtPayablePage(0), BigDecimal("12.34"))
        .get
        .set(pages.beneficiary.BeneficiaryInterestPayablePage(0), BigDecimal("1.23"))
        .get
        .set(pages.beneficiary.BeneficiaryAddressPage(0), testPrAddress)
        .get

      val application = applicationBuilder(userAnswers = Some(userAnswers)).build()

      running(application) {
        val request =
          onPageLoadFakeRequest

        val result = route(application, request).value

        status(result) mustEqual OK
      }
    }

    "must return OK and the correct view for a GET on continue mode" in {
      val application = applicationBuilder(userAnswers = Some(answersWithBeneficiary)).build()

      running(application) {
        val request = onPageLoadContinueFakeRequest

        val result = route(application, request).value

        val view = application.injector.instanceOf[ChangeBeneficiaryDetailsView]

        val beneficiaryDetailsSummaryList = SummaryListViewModel(
          rows = Seq(
            BeneficiaryTypeSummary.row(srn, 0, answersWithBeneficiary)(using messages(application)).get,
            BeneficiaryIndividualNameSummary.row(srn, 0, answersWithBeneficiary)(using messages(application)).get
          )
        )

        status(result) mustEqual OK
        contentAsString(result) mustEqual view(
          srn,
          beneficiaryDetailsSummaryList,
          Some(controllers.beneficiary.routes.BeneficiaryHasNinoController.onPageLoad(srn, testIndex, NormalMode)),
          "Firstname Lastname"
        )(using
          request,
          messages(application)
        ).toString
      }
    }

    "must return OK and the correct view for a GET on continue mode no changes" in {
      val countryService: String => String = _ => "United Kingdom"

      val userAnswers = answersWithBeneficiary
        .set(pages.beneficiary.BeneficiaryHasNinoPage(0), true)
        .get
        .set(pages.beneficiary.BeneficiaryNinoPage(0), testNino)
        .get
        .set(pages.beneficiary.BeneficiaryIhtPayablePage(0), BigDecimal("12.34"))
        .get
        .set(pages.beneficiary.BeneficiaryInterestPayablePage(0), BigDecimal("1.23"))
        .get
        .set(pages.beneficiary.BeneficiaryAddressPage(0), testPrAddress)
        .get

      val application = applicationBuilder(userAnswers = Some(userAnswers)).build()

      running(application) {
        val request = onPageLoadContinueFakeRequest

        val result = route(application, request).value

        val view = application.injector.instanceOf[ChangeBeneficiaryDetailsView]

        val beneficiaryDetailsSummaryList = SummaryListViewModel(
          rows = Seq(
            BeneficiaryTypeSummary.row(srn, 0, userAnswers)(using messages(application)).get,
            BeneficiaryIndividualNameSummary.row(srn, 0, userAnswers)(using messages(application)).get,
            BeneficiaryHasNinoSummary.row(srn, 0, userAnswers)(using messages(application)).get,
            BeneficiaryNinoSummary.row(srn, 0, userAnswers)(using messages(application)).get,
            BeneficiaryCountrySummary.row(srn, 0, userAnswers, countryService)(using messages(application)).get,
            BeneficiaryAddressSummary.row(srn, 0, userAnswers)(using messages(application)).get,
            BeneficiaryIhtPayableSummary.row(srn, 0, userAnswers)(using messages(application)).get,
            BeneficiaryInterestPayableSummary.row(srn, 0, userAnswers)(using messages(application)).get
          )
        )

        status(result) mustEqual OK
        contentAsString(result) mustEqual view(
          srn,
          beneficiaryDetailsSummaryList,
          None,
          "Firstname Lastname"
        )(using
          request,
          messages(application)
        ).toString
      }
    }

    "must redirect to Journey Recovery on a GET when the beneficiary name is missing" in {
      val userAnswers = emptyUserAnswers
        .set(AreBeneficiariesKnownPage, false)
        .success
        .value
        .set(IhtPayablePage, BigDecimal("12.34"))
        .success
        .value
        .set(InterestPayablePage, BigDecimal("1.23"))
        .success
        .value

      val application = applicationBuilder(userAnswers = Some(userAnswers)).build()

      running(application) {
        val request = onPageLoadFakeRequest
        val result = route(application, request).value

        status(result) mustEqual SEE_OTHER
        redirectLocation(result).value mustEqual controllers.routes.JourneyRecoveryController.onPageLoad().url
      }
    }
  }
}
