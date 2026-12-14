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

import services.{LockService, ReportSubmissionService, UserAnswersService}
import play.api.mvc.{Action, AnyContent, MessagesControllerComponents}
import pages.{PaymentNoticeDatePage, PspDeclarationPsaIdPage}
import config.Constants._
import controllers.actions._
import play.api.i18n.MessagesApi
import uk.gov.hmrc.play.http.HeaderCarrierConverter
import views.html.PspDeclarationView
import models.SchemeId.Srn
import forms.PspDeclarationFormProvider
import uk.gov.hmrc.http.{HeaderCarrier, UpstreamErrorResponse}

import scala.concurrent.{ExecutionContext, Future}

import javax.inject.Inject

class PspDeclarationController @Inject() (
  override val messagesApi: MessagesApi,
  identify: IdentifierAction,
  allowAccess: AllowAccessActionProvider, // Invalidate the authorisation cache on declaration
  getData: DataRetrievalAction,
  requireData: DataRequiredAction,
  formProvider: PspDeclarationFormProvider,
  reportSubmissionService: ReportSubmissionService,
  userAnswersService: UserAnswersService,
  val controllerComponents: MessagesControllerComponents,
  view: PspDeclarationView,
  lockService: LockService
)(implicit ec: ExecutionContext)
    extends IhtpBaseController {

  def onPageLoad(srn: Srn): Action[AnyContent] = identify
    .andThen(allowAccess(srn))
    .andThen(getData)
    .andThen(requireData) { implicit request =>
      val form = formProvider(request.request.schemeDetails.authorisingPSAID)
      Ok(view(form, srn, request.request.schemeDetails.schemeName))
    }

  def onSubmit(srn: Srn): Action[AnyContent] = identify
    .andThen(allowAccess(srn))
    .andThen(getData)
    .andThen(requireData)
    .async { implicit request =>
      implicit val hc: HeaderCarrier = HeaderCarrierConverter.fromRequestAndSession(request, request.session)
      val form = formProvider(request.request.schemeDetails.authorisingPSAID)

      form
        .bindFromRequest()
        .fold(
          formWithErrors =>
            Future.successful(BadRequest(view(formWithErrors, srn, request.request.schemeDetails.schemeName))),
          value =>
            val submissionResult = for {
              updatedAnswers <- Future.fromTry(request.userAnswers.set(PspDeclarationPsaIdPage, value))
              setResult <- userAnswersService.set(updatedAnswers)(using hc, request.request)
              submitResult <-
                if (setResult.isRight) {
                  reportSubmissionService.submitReport(updatedAnswers)(using hc, request.request)
                } else {
                  Future.successful(Left(UpstreamErrorResponse("", 500)))
                }
            } yield submitResult
            submissionResult.map {
              case Right(submissionResponse) =>
                lockService
                  .releaseLock(s"${srn.value}-${request.userAnswers.uuid}", request.request.getUserId)
                  .failed
                  .foreach(_ => ())
                Redirect(routes.ConfirmationController.onPageLoad(srn))
                  .addingToSession(PAYMENT_REFERENCE -> submissionResponse.success.ihtResponse.ihtPaymentReference)
                  .addingToSession(FORM_BUNDLE_NO -> submissionResponse.success.ihtResponse.formBundleNo)
                  .addingToSession(
                    DUE_DATE -> calculateDueDateDefaultToNow(request.userAnswers.get(PaymentNoticeDatePage))
                  )
                  .addingToSession(NEED_TO_PAY -> calculateNeedToPay(request.userAnswers))
              case Left(errorResponse) if errorResponse.message.contains("duplicate submission") =>
                logAndDuplicateSubmissionError(srn, "duplicate submission error received")
              case Left(_) => logAndJourneyRecovery("unable to submit the IHTP report")
            }
        )
    }
}
