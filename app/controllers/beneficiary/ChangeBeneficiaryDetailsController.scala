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

import services.CountryService
import utils.BeneficiaryNameHelper
import play.api.mvc.{Action, AnyContent, MessagesControllerComponents}
import com.google.inject.Inject
import models.SchemeId.Srn
import views.html.beneficiary.ChangeBeneficiaryDetailsView
import utils.CheckYourAnswersHelper.findBeneficiaryPageToContinue
import uk.gov.hmrc.govukfrontend.views.viewmodels.summarylist.SummaryList
import controllers.actions._
import models.UserAnswers
import play.api.i18n.{I18nSupport, Messages, MessagesApi}
import viewmodels.CheckAnswers.beneficiary._
import controllers.IhtpBaseController

import scala.concurrent.ExecutionContext

class ChangeBeneficiaryDetailsController @Inject() (
  override val messagesApi: MessagesApi,
  identify: IdentifierAction,
  allowAccess: AllowAccessActionProvider,
  getData: DataRetrievalAction,
  requireData: DataRequiredAction,
  val controllerComponents: MessagesControllerComponents,
  view: ChangeBeneficiaryDetailsView,
  countryService: CountryService
)(implicit ec: ExecutionContext)
    extends IhtpBaseController
    with I18nSupport {

  def onPageLoad(srn: Srn, index: Int): Action[AnyContent] =
    identify.andThen(allowAccess(srn)).andThen(getData).andThen(requireData) { implicit request =>

      val userAnswers: UserAnswers = request.userAnswers
      val continuePage = findBeneficiaryPageToContinue(userAnswers, srn, index)

      continuePage match {
        case Some(value) =>
          Redirect(controllers.beneficiary.routes.ChangeBeneficiaryDetailsController.onPageLoadContinue(srn, index))
        case None =>
          BeneficiaryNameHelper.withName(request.userAnswers, index)(
            logAndJourneyRecovery("Beneficiary name is missing, cannot load the page")
          ) { beneficiaryName =>
            Ok(
              view(
                srn,
                buildSummaryList(srn, index, userAnswers, countryService.nameForCode),
                continuePage,
                beneficiaryName
              )
            )
          }
      }
    }

  def onPageLoadContinue(srn: Srn, index: Int): Action[AnyContent] =
    identify.andThen(allowAccess(srn)).andThen(getData).andThen(requireData) { implicit request =>

      val userAnswers: UserAnswers = request.userAnswers
      val continuePage = findBeneficiaryPageToContinue(userAnswers, srn, index)
      BeneficiaryNameHelper.withName(request.userAnswers, index)(
        logAndJourneyRecovery("Beneficiary name is missing, cannot load the page")
      ) { beneficiaryName =>
        Ok(
          view(
            srn,
            buildSummaryList(srn, index, userAnswers, countryService.nameForCode),
            continuePage,
            beneficiaryName
          )
        )
      }
    }

  def onSubmit(srn: Srn): Action[AnyContent] =
    identify.andThen(allowAccess(srn)).andThen(getData).andThen(requireData) { implicit request =>
      Redirect(controllers.beneficiary.routes.BeneficiaryListController.onPageLoad(srn))
    }

  private def buildSummaryList(srn: Srn, index: Int, userAnswers: UserAnswers, countryName: String => String)(implicit
    messages: Messages
  ): SummaryList =
    SummaryList(
      rows = Seq(
        BeneficiaryTypeSummary.row(srn, index, userAnswers),
        BeneficiaryIndividualNameSummary.row(srn, index, userAnswers),
        BeneficiaryTrustNameSummary.row(
          srn,
          index,
          userAnswers
        ),
        BeneficiaryTrustContactNameSummary.row(
          srn,
          index,
          userAnswers
        ),
        BeneficiaryHasNinoSummary.row(srn, index, userAnswers),
        BeneficiaryNinoSummary.row(srn, index, userAnswers),
        BeneficiaryNoNinoReasonSummary.row(srn, index, userAnswers),
        BeneficiaryCountrySummary.row(srn, index, userAnswers, countryName),
        BeneficiaryAddressSummary.row(srn, index, userAnswers),
        BeneficiaryIhtPayableSummary.row(srn, index, userAnswers),
        BeneficiaryInterestPayableSummary.row(srn, index, userAnswers)
      ).flatten
    )
}
