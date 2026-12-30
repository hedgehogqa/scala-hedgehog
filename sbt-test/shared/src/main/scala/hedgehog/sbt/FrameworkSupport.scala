package hedgehog.sbt

import hedgehog.core._
import hedgehog.runner._
import _root_.sbt.{testing => sbtt}

/** The parts of the sbt test framework that are the same on every platform. */
private[sbt] object FrameworkSupport {

  /**
    * The tests to run for the selectors of a `TaskDef`, in the order of the suite.
    *
    * The selectors only limit the tests when each of them selects single tests, that is, when each
    * is a `TestSelector` or a `TestWildcardSelector`. A client such as Bloop sends these to run a
    * part of a suite. Otherwise all tests run: sbt sends a `SuiteSelector` for a whole suite, the
    * selectors can be empty, and Hedgehog has no nested suites for the nested selectors to select.
    */
  def selectTests(tests: List[Test], selectors: List[sbtt.Selector]): List[Test] = {
    val predicates = selectors.map(testNamePredicate)
    if (predicates.isEmpty || predicates.exists(_.isEmpty))
      tests
    else
      tests.filter(t => predicates.flatten.exists(matches => matches(t.name)))
  }

  /** `None` when the selector does not select single tests. */
  private def testNamePredicate(selector: sbtt.Selector): Option[String => Boolean] =
    selector match {
      case s: sbtt.TestSelector =>
        Some(_ == s.testName())
      case s: sbtt.TestWildcardSelector =>
        Some(_.contains(s.testWildcard()))
      case _ =>
        None
    }

  def renderNoMatch(className: String, selectors: List[sbtt.Selector]): String =
    s"No property in $className matches ${selectors.mkString(", ")}"

  /**
    * The exception for the event of a property which did not pass. Its message is the same report as
    * in the log, and then the seed line, so that a JUnit XML report or an IDE shows everything that
    * is needed to reproduce the failure.
    */
  def throwable(
      className: String
    , selector: sbtt.Selector
    , report: Report
    , seedSource: Option[SeedSource]
    ): Option[Throwable] =
    report.status match {
      case Failed(_, log) =>
        Some(messageOnlyException(className, selector, report, seedSource, log))
      case GaveUp =>
        Some(messageOnlyException(className, selector, report, seedSource, Nil))
      case OK =>
        None
    }

  private def messageOnlyException(
      className: String
    , selector: sbtt.Selector
    , report: Report
    , seedSource: Option[SeedSource]
    , log: List[Log]
    ): Throwable = {
    val testName =
      selector match {
        case ts: sbtt.TestSelector =>
          ts.testName()
        case _ =>
          "<unknown>"
      }
    val body = Test.renderReportBody(report, className + "." + testName)
    val e = new MessageOnlyException((body :: seedSource.map(_.renderLog).toList).mkString("\n"))
    e.setStackTrace(sourceLocationStackTrace(className, testName, log))
    e
  }

  /**
    * One frame per source location captured at a failing assertion, so an IDE can jump
    * straight to it. The array is set even when it is empty, so that a failure without
    * any captured location does not fall back to the meaningless frames from in here.
    */
  private def sourceLocationStackTrace(
      className: String
    , testName: String
    , log: List[Log]
    ): Array[StackTraceElement] =
    log.collect { case SourceLocation(pos) =>
      new StackTraceElement(className, testName, pos.fileName, pos.line)
    }.toArray
}
