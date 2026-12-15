import sbt._

object AppDependencies {

  private val bootstrapVersion = "10.10.0"
  private val hmrcMongoVersion = "2.14.0"

  val compile = Seq(
    play.sbt.PlayImport.ws,
    "uk.gov.hmrc" %% "play-frontend-hmrc-play-30" % "13.19.0",
    "uk.gov.hmrc" %% "bootstrap-frontend-play-30" % bootstrapVersion,
    "uk.gov.hmrc.mongo" %% "hmrc-mongo-play-30" % hmrcMongoVersion,
    "uk.gov.hmrc" %% "crypto-json-play-30" % "8.4.0",
    "uk.gov.hmrc" %% "domain-play-30" % "13.0.0"
  )

  val test = Seq(
    "uk.gov.hmrc" %% "domain-test-play-30" % "13.0.0",
    "uk.gov.hmrc" %% "bootstrap-test-play-30" % bootstrapVersion,
    "uk.gov.hmrc.mongo" %% "hmrc-mongo-test-play-30" % hmrcMongoVersion,
    "org.scalatestplus" %% "scalacheck-1-18" % "3.2.19.0"
  ).map(_ % Test)

  def apply(): Seq[ModuleID] = compile ++ test
}
