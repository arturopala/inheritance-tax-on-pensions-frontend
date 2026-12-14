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

package controllers

import play.api.test.FakeRequest
import services.LockService
import connectors.InheritanceTaxOnPensionsConnector
import pages.{IHTPaymentReferencePage, PaymentNoticeDatePage, SubmissionDatePage}
import play.api.inject.bind
import views.html.{ConfirmationView, PaidConfirmationView}
import base.SpecBase
import config.Constants._
import play.api.libs.json.Json
import uk.gov.hmrc.http.{HttpResponse, UpstreamErrorResponse}
import models._
import org.mockito.ArgumentMatchers.any
import play.api.test.Helpers._
import org.mockito.Mockito.when

import scala.concurrent.Future

import java.time.Instant
import java.time.format.DateTimeFormatter

class ConfirmationControllerSpec extends SpecBase {

  val testSrn: SchemeId.Srn = srn
  val url: String = "http://localhost:8204/manage-pension-schemes/pension-scheme-summary/" + testSrn.value
  val formattedDate: String = testPaymentNoticeDate.plusDays(35).format(DateTimeFormatter.ofPattern("d MMM yyyy"))
  val needToPay: String = "10,000.00"

  private val submissionDate: Instant = Instant.parse("2026-04-10T16:12:49Z")

  "Confirmation Controller" - {

    "must return OK and the correct view for a GET" in {

      val application = applicationBuilder(userAnswers = Some(emptyUserAnswers), usesSession = true).build()

      running(application) {
        val request = FakeRequest(GET, routes.ConfirmationController.onPageLoad(testSrn).url)
          .withSession(PAYMENT_REFERENCE -> paymentReference)
          .withSession(FORM_BUNDLE_NO -> testFormBundleNumber)
          .withSession(DUE_DATE -> formattedDate)
          .withSession(NEED_TO_PAY -> needToPay)

        val result = route(application, request).value

        val view = application.injector.instanceOf[ConfirmationView]

        status(result) mustEqual OK
        contentAsString(result) mustEqual view(
          paymentReference,
          email,
          testSrn,
          url,
          formattedDate,
          schemeName,
          needToPay,
          testFormBundleNumber
        )(using
          request,
          messages(application)
        ).toString
      }
    }

    "must return OK and the correct confirmation view for a submitted report" in {
      val userAnswers = emptyUserAnswers
        .set(IHTPaymentReferencePage, paymentReference)
        .success
        .value
        .set(PaymentNoticeDatePage, testPaymentNoticeDate)
        .success
        .value

      val mockInheritanceTaxOnPensionsConnector = mock[InheritanceTaxOnPensionsConnector]

      when(
        mockInheritanceTaxOnPensionsConnector.getReportByFbNumber(any(), any(), any(), any(), any(), any())(using any())
      )
        .thenReturn(Future.successful(Right(HttpResponse(OK, Json.toJson(userAnswers).toString))))

      val application = applicationBuilder(userAnswers = None, usesSession = true)
        .overrides(
          bind[InheritanceTaxOnPensionsConnector].toInstance(mockInheritanceTaxOnPensionsConnector)
        )
        .build()

      running(application) {
        val request = FakeRequest(
          GET,
          routes.ConfirmationController.onViewSubmitted(testSrn, testFormBundleNumber).url
        )

        val result = route(application, request).value

        val view = application.injector.instanceOf[ConfirmationView]

        status(result) mustEqual OK
        contentAsString(result) mustEqual view(
          paymentReference,
          email,
          testSrn,
          url,
          formattedDate,
          schemeName,
          "1,000.000.000.21",
          testFormBundleNumber
        )(using
          request,
          messages(application)
        ).toString
      }
    }

    "must redirect to journey recovery when submitted report retrieval fails" in {
      val mockInheritanceTaxOnPensionsConnector = mock[InheritanceTaxOnPensionsConnector]

      when(
        mockInheritanceTaxOnPensionsConnector.getReportByFbNumber(any(), any(), any(), any(), any(), any())(using any())
      )
        .thenReturn(Future.successful(Left(UpstreamErrorResponse("failed", INTERNAL_SERVER_ERROR))))

      val application = applicationBuilder(userAnswers = None, usesSession = true)
        .overrides(bind[InheritanceTaxOnPensionsConnector].toInstance(mockInheritanceTaxOnPensionsConnector))
        .build()

      running(application) {
        val request = FakeRequest(
          GET,
          routes.ConfirmationController.onViewSubmitted(testSrn, testFormBundleNumber).url
        )

        val result = route(application, request).value

        status(result) mustEqual SEE_OTHER
        redirectLocation(result).value mustEqual routes.JourneyRecoveryController.onPageLoad().url
      }
    }

    "must return OK and the correct confirmation view for a paid report" in {
      val userAnswers = emptyUserAnswers
        .set(IHTPaymentReferencePage, paymentReference)
        .success
        .value
        .set(SubmissionDatePage, submissionDate)
        .success
        .value

      val mockInheritanceTaxOnPensionsConnector = mock[InheritanceTaxOnPensionsConnector]

      when(
        mockInheritanceTaxOnPensionsConnector.getReportByFbNumber(any(), any(), any(), any(), any(), any())(using any())
      )
        .thenReturn(Future.successful(Right(HttpResponse(OK, Json.toJson(userAnswers).toString))))

      val application = applicationBuilder(userAnswers = None, usesSession = true)
        .overrides(
          bind[InheritanceTaxOnPensionsConnector].toInstance(mockInheritanceTaxOnPensionsConnector)
        )
        .build()

      running(application) {
        val request = FakeRequest(
          GET,
          routes.ConfirmationController.onViewPaid(testSrn, testFormBundleNumber).url
        )

        val result = route(application, request).value

        val view = application.injector.instanceOf[PaidConfirmationView]

        status(result) mustEqual OK
        contentAsString(result) mustEqual view(
          paymentReference,
          testSrn,
          url,
          "10 April 2026",
          schemeName,
          testFormBundleNumber
        )(using
          request,
          messages(application)
        ).toString
      }
    }

    "must redirect to CYA onChange" in {
      val mockInheritanceTaxOnPensionsConnector = mock[InheritanceTaxOnPensionsConnector]
      when(
        mockInheritanceTaxOnPensionsConnector.getReportByFbNumber(any(), any(), any(), any(), any(), any())(using any())
      )
        .thenReturn(Future.successful(Right(HttpResponse(OK, headers = Map("uuid" -> Seq(testUuid))))))

      val application = applicationBuilder(userAnswers = Some(emptyUserAnswers), usesSession = true)
        .overrides(
          bind[InheritanceTaxOnPensionsConnector].toInstance(mockInheritanceTaxOnPensionsConnector)
        )
        .build()

      running(application) {
        val request = FakeRequest(GET, routes.ConfirmationController.onChange(testSrn, testFormBundleNumber).url)
          .withFormUrlEncodedBody()

        val result = route(application, request).value

        status(result) mustEqual SEE_OTHER
        redirectLocation(result).value mustEqual routes.CheckYourAnswersController.onPageLoad(testSrn).url
      }
    }

    "must redirect to journey recovery when paid report retrieval fails" in {
      val mockInheritanceTaxOnPensionsConnector = mock[InheritanceTaxOnPensionsConnector]

      when(
        mockInheritanceTaxOnPensionsConnector.getReportByFbNumber(any(), any(), any(), any(), any(), any())(using any())
      )
        .thenReturn(Future.successful(Left(UpstreamErrorResponse("failed", INTERNAL_SERVER_ERROR))))

      val application = applicationBuilder(userAnswers = None, usesSession = true)
        .overrides(bind[InheritanceTaxOnPensionsConnector].toInstance(mockInheritanceTaxOnPensionsConnector))
        .build()

      running(application) {
        val request = FakeRequest(
          GET,
          routes.ConfirmationController.onViewPaid(testSrn, testFormBundleNumber).url
        )

        val result = route(application, request).value

        status(result) mustEqual SEE_OTHER
        redirectLocation(result).value mustEqual routes.JourneyRecoveryController.onPageLoad().url
      }
    }

    "must redirect to journey recovery when the submission date is missing" in {
      val userAnswers = emptyUserAnswers
        .set(IHTPaymentReferencePage, paymentReference)
        .success
        .value

      val mockInheritanceTaxOnPensionsConnector = mock[InheritanceTaxOnPensionsConnector]

      when(
        mockInheritanceTaxOnPensionsConnector.getReportByFbNumber(any(), any(), any(), any(), any(), any())(using any())
      )
        .thenReturn(Future.successful(Right(HttpResponse(OK, Json.toJson(userAnswers).toString))))

      val application = applicationBuilder(userAnswers = None, usesSession = true)
        .overrides(bind[InheritanceTaxOnPensionsConnector].toInstance(mockInheritanceTaxOnPensionsConnector))
        .build()

      running(application) {
        val request = FakeRequest(
          GET,
          routes.ConfirmationController.onViewPaid(testSrn, testFormBundleNumber).url
        )

        val result = route(application, request).value

        status(result) mustEqual SEE_OTHER
        redirectLocation(result).value mustEqual routes.JourneyRecoveryController.onPageLoad().url
      }
    }

    "must redirect to CYA onChange when the session already holds the same uuid" in {
      val mockInheritanceTaxOnPensionsConnector = mock[InheritanceTaxOnPensionsConnector]
      when(
        mockInheritanceTaxOnPensionsConnector.getReportByFbNumber(any(), any(), any(), any(), any(), any())(using any())
      )
        .thenReturn(Future.successful(Right(HttpResponse(OK, headers = Map("uuid" -> Seq(testUuid))))))

      val application = applicationBuilder(userAnswers = Some(emptyUserAnswers), usesSession = true)
        .overrides(
          bind[InheritanceTaxOnPensionsConnector].toInstance(mockInheritanceTaxOnPensionsConnector)
        )
        .build()

      running(application) {
        val request = FakeRequest(GET, routes.ConfirmationController.onChange(testSrn, testFormBundleNumber).url)
          .withSession("uuid" -> testUuid)

        val result = route(application, request).value

        status(result) mustEqual SEE_OTHER
        redirectLocation(result).value mustEqual routes.CheckYourAnswersController.onPageLoad(testSrn).url
      }
    }

    "must redirect to journey recovery onChange when the report lookup fails" in {
      val mockInheritanceTaxOnPensionsConnector = mock[InheritanceTaxOnPensionsConnector]
      when(
        mockInheritanceTaxOnPensionsConnector.getReportByFbNumber(any(), any(), any(), any(), any(), any())(using any())
      )
        .thenReturn(Future.successful(Left(UpstreamErrorResponse("failed", INTERNAL_SERVER_ERROR))))

      val application = applicationBuilder(userAnswers = Some(emptyUserAnswers), usesSession = true)
        .overrides(
          bind[InheritanceTaxOnPensionsConnector].toInstance(mockInheritanceTaxOnPensionsConnector)
        )
        .build()

      running(application) {
        val request = FakeRequest(GET, routes.ConfirmationController.onChange(testSrn, testFormBundleNumber).url)

        val result = route(application, request).value

        status(result) mustEqual SEE_OTHER
        redirectLocation(result).value mustEqual routes.JourneyRecoveryController.onPageLoad().url
      }
    }

    "must redirect to locked screen onChange when the lock is held by another user" in {
      val mockInheritanceTaxOnPensionsConnector = mock[InheritanceTaxOnPensionsConnector]
      when(
        mockInheritanceTaxOnPensionsConnector.getReportByFbNumber(any(), any(), any(), any(), any(), any())(using any())
      )
        .thenReturn(Future.successful(Right(HttpResponse(OK, headers = Map("uuid" -> Seq(testUuid))))))
      val mockLockService = mock[LockService]
      when(mockLockService.acquireOrRenew(any(), any())).thenReturn(Future.successful(false))

      val application = applicationBuilder(
        userAnswers = Some(emptyUserAnswers),
        usesSession = true,
        lockService = mockLockService
      )
        .overrides(
          bind[InheritanceTaxOnPensionsConnector].toInstance(mockInheritanceTaxOnPensionsConnector)
        )
        .build()

      running(application) {
        val request = FakeRequest(GET, routes.ConfirmationController.onChange(testSrn, testFormBundleNumber).url)
          .withFormUrlEncodedBody()

        val result = route(application, request).value

        status(result) mustEqual SEE_OTHER
        redirectLocation(result).value mustEqual controllers.routes.LockedController.onPageLoad().url
      }
    }

    "must redirect to journey recovery if one of the session variables is missing" in {
      val application = applicationBuilder(userAnswers = Some(emptyUserAnswers), usesSession = true).build()

      running(application) {
        val request = FakeRequest(GET, routes.ConfirmationController.onPageLoad(testSrn).url)
          .withSession(FORM_BUNDLE_NO -> testFormBundleNumber)
          .withSession(DUE_DATE -> formattedDate)
          .withSession(NEED_TO_PAY -> formattedDate)

        val result = route(application, request).value

        status(result) mustEqual SEE_OTHER
        redirectLocation(result).value mustEqual routes.JourneyRecoveryController.onPageLoad().url
      }
    }
  }
}
