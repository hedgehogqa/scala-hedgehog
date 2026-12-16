package hedgehog.scalatest

import hedgehog.{Property, Result}
import hedgehog.core.{DiscardCount, Info, PropertyConfig, SourcePos}
import hedgehog.runner.Test
import org.scalatest.Assertion
import org.scalatest.exceptions.TestFailedException
import org.scalatest.funspec.AnyFunSpec

/** Checks the failure message which `HedgehogSupport.check` gives to ScalaTest.
 *
 * Each test checks a property that fails on purpose, catches the
 * `TestFailedException` which `check` throws, and checks its message. So CI
 * checks the output of a failed property on every platform.
 */
class HedgehogSupportReportTest extends AnyFunSpec {

  private implicit val config: PropertyConfig = PropertyConfig.default

  private val seedLog =
    "Using (random seed|seed from environment variable HEDGEHOG_SEED): -?\\d+".r

  private val failing: Property =
    Property.point(
      Result
        .failure(SourcePos("x/Spec.scala", "Spec.scala", 7))
        .log(Info("boom"))
    )

  private def assertFailureMessage(expectedReport: String)(run: => Any): Assertion = {
    val message = intercept[TestFailedException](run).getMessage
    val lastNewline = message.lastIndexOf('\n')
    assert(message.substring(0, lastNewline) == expectedReport)
    val seedLine = message.substring(lastNewline + 1)
    assert(seedLog.pattern.matcher(seedLine).matches(), seedLine)
  }

  it("check(test) fails with the report and the seed") {
    val support = new HedgehogSupport {}
    val qualifiedName = s"${support.getClass.getName}.fails"
    assertFailureMessage(
      s"""Falsified after 0 passed tests
         |> x/Spec.scala:7
         |> at $qualifiedName(Spec.scala:7)
         |> boom""".stripMargin
    )(support.check(Test("fails", failing)))
  }

  it("check(property) fails with the report and the seed") {
    val support = new HedgehogSupport {}
    val qualifiedName = s"${support.getClass.getName}.check"
    assertFailureMessage(
      s"""Falsified after 0 passed tests
         |> x/Spec.scala:7
         |> at $qualifiedName(Spec.scala:7)
         |> boom""".stripMargin
    )(support.check(failing))
  }

  it("a property which gave up fails with the report and the seed") {
    val gaveUp = Test("gives up", Property.discard.map(_ => Result.Success)).config(_.copy(discardLimit = DiscardCount(3)))
    assertFailureMessage(
      "Gave up after only 0 passed test. 3 were discarded"
    )(HedgehogSupport.check(gaveUp))
  }

  it("a passed property does not fail") {
    assert(HedgehogSupport.check(Test("passes", Property.point(Result.success))) == succeed)
  }
}
