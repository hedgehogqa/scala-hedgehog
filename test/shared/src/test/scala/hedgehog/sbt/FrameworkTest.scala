package hedgehog.sbt

import hedgehog._
import hedgehog.core.{Result => _, _}
import hedgehog.runner._
import _root_.sbt.{testing => sbtt}

import java.util.concurrent.atomic.AtomicInteger
import scala.collection.mutable.ListBuffer

object FrameworkTest extends Properties {

  override def tests: List[Test] =
    List(
      example("a SuiteSelector runs every property in order", testSuiteSelector)
    , example("no selectors runs every property in order", testNoSelectors)
    , example("a NestedTestSelector runs every property, because there are no nested suites", testNestedTestSelector)
    , example("the event of a passed property is a success without a throwable", testEventOk)
    , example("the event of a failed property has one stack frame per source location", testEventFailedStackTrace)
    , example("a TestSelector runs only the property with exactly that name", testTestSelector)
    , example("more than one TestSelector runs each named property in the order of the suite", testTestSelectors)
    , example("a TestWildcardSelector runs the properties whose name contains the text", testTestWildcardSelector)
    , example("a TestSelector and a TestWildcardSelector run the properties that either selects", testTestSelectorAndWildcard)
    , example("a TestSelector next to a SuiteSelector runs every property", testTestSelectorAndSuiteSelector)
    , example("selectors that match no property run nothing and log a warning each", testSelectorWithoutMatch)
    , example("a selector that matches no property logs a warning also when another selector matches", testSelectorsWithOneMatch)
    , example("a TestSelector for a suite without properties logs a warning", testTestSelectorForEmptySuite)
    , example("a selector that matches no property logs no warning next to a SuiteSelector", testNoMatchAndSuiteSelector)
    , example("a SuiteSelector for a suite without properties logs no warning", testEmptySuite)
    , example("a task evaluates the tests of the suite once", testEvaluatesTestsOnce)
    , example("the event of a failed property has the report and the seed in its message", testRunFailed)
    , example("the event of a property which gave up has the report and the seed in its message", testRunGaveUp)
    , example("Event.fromReport without a seed source gives a failed property the report as its message", testEventFailedMessage)
    , example("Event.fromReport without a seed source gives a property which gave up the report as its message", testEventGaveUpMessage)
    )

  /* The fixtures are nested, so that sbt does not find and run them. */

  object Fixture extends Properties {
    override def tests: List[Test] =
      List("one", "two", "twenty two").map(name => example(name, Result.success))
  }

  object FailedFixture extends Properties {
    override def tests: List[Test] =
      List(example("fails", Result.failure(SourcePos("x/Spec.scala", "Spec.scala", 7)).log(Info("boom"))))
  }

  object GaveUpFixture extends Properties {
    override def tests: List[Test] =
      List(
        property("gives up", Property.discard.map(_ => Result.success))
          .config(_.copy(discardLimit = DiscardCount(3)))
      )
  }

  object EmptyFixture extends Properties {
    override def tests: List[Test] =
      Nil
  }

  object CountingFixture extends Properties {
    val evaluations: AtomicInteger = new AtomicInteger(0)

    override def tests: List[Test] = {
      val _ = evaluations.incrementAndGet()
      List(example("one", Result.success))
    }
  }

  def testSuiteSelector: Result =
    run(Fixture, List(new sbtt.SuiteSelector)).names ==== List("one", "two", "twenty two")

  def testNoSelectors: Result =
    run(Fixture, Nil).names ==== List("one", "two", "twenty two")

  def testNestedTestSelector: Result =
    run(Fixture, List(new sbtt.NestedTestSelector("nested", "one"))).names ==== List("one", "two", "twenty two")

  def testEventOk: Result = {
    val event = fromReport(report(OK))
    Result.all(List(
      event.status() ==== sbtt.Status.Success
    , throwable(event) ==== None
    ))
  }

  def testEventFailedStackTrace: Result = {
    val event = fromReport(report(Failed(ShrinkCount(0), failureLog)))
    Result.all(List(
      event.status() ==== sbtt.Status.Failure
    , stackTrace(event) ====
        Some(List(new StackTraceElement("pkg.Spec", "someTest", "Spec.scala", 7)))
    ))
  }

  def testTestSelector: Result = {
    val outcome = run(Fixture, List(new sbtt.TestSelector("two")))
    Result.all(List(
      outcome.names ==== List("two")
    , outcome.warnings ==== Nil
    ))
  }

  def testTestSelectors: Result =
    run(Fixture, List(new sbtt.TestSelector("twenty two"), new sbtt.TestSelector("one"))).names ====
      List("one", "twenty two")

  def testTestWildcardSelector: Result =
    run(Fixture, List(new sbtt.TestWildcardSelector("tw"))).names ==== List("two", "twenty two")

  def testTestSelectorAndWildcard: Result =
    run(Fixture, List(new sbtt.TestSelector("one"), new sbtt.TestWildcardSelector("twenty"))).names ====
      List("one", "twenty two")

  def testTestSelectorAndSuiteSelector: Result =
    run(Fixture, List(new sbtt.TestSelector("one"), new sbtt.SuiteSelector)).names ====
      List("one", "two", "twenty two")

  def testSelectorWithoutMatch: Result = {
    val outcome = run(Fixture, List(new sbtt.TestSelector("three"), new sbtt.TestWildcardSelector("four")))
    Result.all(List(
      outcome.names ==== Nil
    , outcome.warnings ==== List(
        s"No property in ${className(Fixture)} matches TestSelector(three)"
      , s"No property in ${className(Fixture)} matches TestWildcardSelector(four)"
      )
    ))
  }

  def testSelectorsWithOneMatch: Result = {
    val outcome = run(Fixture, List(new sbtt.TestSelector("one"), new sbtt.TestSelector("tow")))
    Result.all(List(
      outcome.names ==== List("one")
    , outcome.warnings ==== List(s"No property in ${className(Fixture)} matches TestSelector(tow)")
    ))
  }

  def testTestSelectorForEmptySuite: Result = {
    val outcome = run(EmptyFixture, List(new sbtt.TestSelector("one")))
    Result.all(List(
      outcome.names ==== Nil
    , outcome.warnings ==== List(s"No property in ${className(EmptyFixture)} matches TestSelector(one)")
    ))
  }

  def testNoMatchAndSuiteSelector: Result = {
    val outcome = run(Fixture, List(new sbtt.TestSelector("three"), new sbtt.SuiteSelector))
    Result.all(List(
      outcome.names ==== List("one", "two", "twenty two")
    , outcome.warnings ==== Nil
    ))
  }

  def testEmptySuite: Result = {
    val outcome = run(EmptyFixture, List(new sbtt.SuiteSelector))
    Result.all(List(
      outcome.names ==== Nil
    , outcome.warnings ==== Nil
    ))
  }

  def testEvaluatesTestsOnce: Result = {
    val before = CountingFixture.evaluations.get()
    val outcome = run(CountingFixture, List(new sbtt.TestSelector("one")))
    Result.all(List(
      outcome.names ==== List("one")
    , CountingFixture.evaluations.get() - before ==== 1
    ))
  }

  def testRunFailed: Result = {
    val outcome = run(FailedFixture, List(new sbtt.SuiteSelector))
    val expected =
      List(
        "Falsified after 0 passed tests"
      , "> x/Spec.scala:7"
      , s"> at ${className(FailedFixture)}.fails(Spec.scala:7)"
      , "> boom"
      ).mkString("\n")
    messageWithSeed(outcome, sbtt.Status.Failure, expected)
  }

  def testRunGaveUp: Result =
    messageWithSeed(
      run(GaveUpFixture, List(new sbtt.SuiteSelector))
    , sbtt.Status.Error
    , "Gave up after only 0 passed test. 3 were discarded"
    )

  /** The first line that a task logs is the seed line, so the message must end with the same line. */
  private def messageWithSeed(outcome: Outcome, status: sbtt.Status, expected: String): Result =
    (outcome.events, outcome.infos) match {
      case (event :: Nil, seedLine :: _) =>
        Result.all(List(
          event.status() ==== status
        , message(event) ==== Some(expected + "\n" + seedLine)
        , Result.assert(seedLine.startsWith("Using ")).log(Info(seedLine))
        ))
      case (events, infos) =>
        Result.failure.log(Info(s"Expected one event and a seed line but got $events and $infos"))
    }

  def testEventFailedMessage: Result = {
    val failed = report(Failed(ShrinkCount(0), failureLog)).copy(coverage = coverage)
    val expected =
      List(
        "Falsified after 5 passed tests"
      , "> n: 23"
      , "> x/Spec.scala:7"
      , "> at pkg.Spec.someTest(Spec.scala:7)"
      , "> boom"
      , "> 60% large number 50% ✓"
      ).mkString("\n")
    message(fromReport(failed)) ==== Some(expected)
  }

  def testEventGaveUpMessage: Result = {
    val event = fromReport(report(GaveUp))
    Result.all(List(
      event.status() ==== sbtt.Status.Error
    , message(event) ==== Some("Gave up after only 5 passed test. 3 were discarded")
      /* The frames from inside Hedgehog have no meaning for the user. */
    , stackTrace(event) ==== Some(Nil)
    ))
  }

  /**********************************************************************/

  final case class Outcome(events: List[sbtt.Event], infos: List[String], warnings: List[String]) {

    def names: List[String] =
      events.map(_.selector()).collect { case s: sbtt.TestSelector => s.testName() }
  }

  private def throwable(event: sbtt.Event): Option[Throwable] =
    if (event.throwable().isDefined()) Some(event.throwable().get()) else None

  private def message(event: sbtt.Event): Option[String] =
    throwable(event).map(_.getMessage)

  private def stackTrace(event: sbtt.Event): Option[List[StackTraceElement]] =
    throwable(event).map(_.getStackTrace.toList)

  private def className(suite: Properties): String =
    suite.getClass.getName.stripSuffix("$")

  private val coverage: Coverage[CoverCount] =
    Coverage(Map(LabelName("large number") -> Label(LabelName("large number"), CoverPercentage(50), CoverCount(3))))

  private val failureLog: List[Log] =
    List(
      ForAll(Name("n"), "23")
    , SourceLocation(SourcePos("x/Spec.scala", "Spec.scala", 7))
    , Info("boom")
    )

  private def report(status: Status): Report =
    Report(SuccessCount(5), DiscardCount(3), Coverage.empty, Examples.empty, status)

  private def fromReport(report: Report): sbtt.Event =
    Event.fromReport(taskDef("pkg.Spec", Nil), new sbtt.TestSelector("someTest"), report, 0L)

  private def taskDef(className: String, selectors: List[sbtt.Selector]): sbtt.TaskDef =
    new sbtt.TaskDef(className, moduleFingerprint, false, selectors.toArray)

  private def moduleFingerprint: sbtt.Fingerprint =
    new Framework().fingerprints().collect { case fp: sbtt.SubclassFingerprint if fp.isModule() => fp }.head

  /** Runs the properties of a fixture in the way that sbt does it. */
  private def run(suite: Properties, selectors: List[sbtt.Selector]): Outcome = {
    val events = ListBuffer.empty[sbtt.Event]
    val infos = ListBuffer.empty[String]
    val warnings = ListBuffer.empty[String]
    val eventHandler = new sbtt.EventHandler {
      override def handle(event: sbtt.Event): Unit = {
        val _ = events += event
      }
    }
    val logger = new sbtt.Logger {
      override def ansiCodesSupported(): Boolean = false
      override def error(msg: String): Unit = ()
      override def warn(msg: String): Unit = {
        val _ = warnings += msg
      }
      override def info(msg: String): Unit = {
        val _ = infos += msg
      }
      override def debug(msg: String): Unit = ()
      override def trace(t: Throwable): Unit = ()
    }
    new Framework()
      .runner(Array.empty[String], Array.empty[String], TestClassLoader.get)
      .tasks(Array(taskDef(className(suite), selectors)))
      .foreach(_.execute(eventHandler, Array[sbtt.Logger](logger)))
    Outcome(events.toList, infos.toList, warnings.toList)
  }
}
