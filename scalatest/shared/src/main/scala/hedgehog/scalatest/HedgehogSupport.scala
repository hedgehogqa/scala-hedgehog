package hedgehog.scalatest

import hedgehog.Property
import hedgehog.core._
import hedgehog.runner.{SeedSource, Test}
import org.scalactic.source.Position
import org.scalatest.Assertion
import org.scalatest.Assertions.succeed
import org.scalatest.exceptions.TestFailedException

/**
 * A trait that provides a method to check Hedgehog properties and assert the results using
 * ScalaTest. It converts the Hedgehog property-based test into a result that ScalaTest can
 * understand.
 */
trait HedgehogSupport {

  private val seedSource = SeedSource.fromEnvOrTime()
  private val seed = Seed.fromLong(seedSource.seed)

  /**
   * The default configuration for `check` and `forAll`. Override it to change the configuration
   * for one suite. To change it for one test, declare a local implicit value with the same name,
   * `hedgehogConfig`. On Scala 2, a local implicit value with another name is ambiguous with this
   * one.
   */
  implicit def hedgehogConfig: PropertyConfig = PropertyConfig.default

  /**
   * Converts the Hedgehog property based test into a result scalatest can understand.
   *
   * @param property
   *   The property to be checked.
   * @param config
   *   The config to be used to check the property.
   * @param pos
   *   the <code>Position</code> of the caller site
   */
  def check(property: Property)(implicit config: PropertyConfig, pos: Position): Assertion =
    check(Test("", property))(config, pos)

  /**
   * Converts the Hedgehog property based test into a result scalatest can understand.
   *
   * @param test
   *   The test to be checked.
   * @param config
   *   The config to be used to check the property.
   * @param pos
   *   the <code>Position</code> of the caller site
   */
  def check(test: Test)(implicit config: PropertyConfig, pos: Position): Assertion = {
    val report = Property.check(test.withConfig(config), test.result, seed)

    val qualifiedTestName = s"${getClass.getName}.${if (test.name.isEmpty) "check" else test.name}"
    val rendered = Test.renderReportBody(
      report,
      qualifiedTestName,
    )
    val completeMessage = s"$rendered\n${seedSource.renderLog}"
    if (report.status != Status.ok)
      // fail the test using scalatest
      throw new TestFailedException(_ => Some(completeMessage), None, pos)
    else succeed
  }
}

object HedgehogSupport extends HedgehogSupport
