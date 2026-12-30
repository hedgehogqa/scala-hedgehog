package hedgehog.sbt

import hedgehog._
import hedgehog.core._
import hedgehog.runner._
import _root_.sbt.{testing => sbtt}
import org.portablescala.reflect.Reflect

class Framework extends sbtt.Framework {

  override def name(): String =
    "Hedgehog"

  override def fingerprints(): Array[sbtt.Fingerprint] = {
    def mkFP(mod: Boolean, cname: String): sbtt.SubclassFingerprint =
      new sbtt.SubclassFingerprint {
        override def superclassName(): String = cname
        override def isModule(): Boolean = mod
        override def requireNoArgConstructor(): Boolean = true
      }

    Array(
      mkFP(false, classOf[Properties].getName)
    , mkFP(true, classOf[Properties].getName)
    )
  }

  override def runner(args: Array[String], remoteArgs: Array[String], testClassLoader: ClassLoader): sbtt.Runner =
    new Runner(args, remoteArgs, testClassLoader)

  def slaveRunner(args: Array[String], remoteArgs: Array[String], testClassLoader: ClassLoader, send: String => Unit): sbtt.Runner =
    new SlaveRunner(args, remoteArgs, testClassLoader, send)
}

class Runner(
    val args: Array[String]
  , val _remoteArgs: Array[String]
  , testClassLoader: ClassLoader
  ) extends sbtt.Runner {

  @inline override def remoteArgs(): Array[String] = _remoteArgs

  override def tasks(taskDefs: Array[sbtt.TaskDef]): Array[sbtt.Task] =
    taskDefs.map(mkTask).flatMap(_.toList)

  private def mkTask(td: sbtt.TaskDef): Option[sbtt.Task] =
    try {
      Some(new Task(td, td.fingerprint().asInstanceOf[sbtt.SubclassFingerprint], testClassLoader))
    } catch {
      case e: ClassCastException =>
        None
    }

  override def done(): String =
    ""

  def deserializeTask(task: String, deserializer: String => sbtt.TaskDef): sbtt.Task =
    mkTask(deserializer(task)).getOrElse(throw new RuntimeException)

  def receiveMessage(msg: String): Option[String] = None

  def serializeTask(task: sbtt.Task, serializer: sbtt.TaskDef => String): String =
   serializer(task.taskDef())
}

class SlaveRunner(
    args: Array[String]
  , remoteArgs: Array[String]
  , testClassLoader: ClassLoader
  , send: String => Unit
  ) extends Runner(args, remoteArgs, testClassLoader) {
}

class Task(
    val _taskDef: sbtt.TaskDef
  , fingerprint: sbtt.SubclassFingerprint
  , testClassLoader: ClassLoader
  ) extends _root_.sbt.testing.Task {

  @inline override def taskDef(): sbtt.TaskDef = _taskDef

  override def tags(): Array[String] =
    Array()

  override def execute(eventHandler: sbtt.EventHandler, loggers: Array[sbtt.Logger]): Array[sbtt.Task] = {
    run(eventHandler, loggers)
    Array()
  }

  def execute(eventHandler: sbtt.EventHandler, loggers: Array[sbtt.Logger], continuation: Array[sbtt.Task] => Unit): Unit = {
    run(eventHandler, loggers)
    continuation(Array())
  }

  private def run(eventHandler: sbtt.EventHandler, loggers: Array[sbtt.Logger]) = {
    val config = PropertyConfig.default
    val seedSource = SeedSource.fromEnvOrTime()
    val seed = Seed.fromLong(seedSource.seed)
    loggers.foreach(logger => logger.info(seedSource.renderLog))
    val properties =
      if (fingerprint.isModule()) {
        Reflect.lookupLoadableModuleClass(taskDef().fullyQualifiedName() + "$", testClassLoader).get.loadModule().asInstanceOf[Properties]
      } else {
        Reflect.lookupInstantiatableClass(taskDef().fullyQualifiedName(), testClassLoader).get.newInstance().asInstanceOf[Properties]
      }
    val allTests = properties.tests
    val selectors = taskDef().selectors().toList
    FrameworkSupport.selectorsWithoutMatch(allTests, selectors).foreach(selector =>
      loggers.foreach(logger => logger.warn(FrameworkSupport.renderNoMatch(taskDef().fullyQualifiedName(), selector)))
    )
    FrameworkSupport.selectTests(allTests, selectors).foreach(t => {
      val startTime = System.currentTimeMillis
      val report = Property.check(t.withConfig(config), t.result, seed)
      val endTime = System.currentTimeMillis
      loggers.foreach(logger => logger.info(Test.renderReport(taskDef().fullyQualifiedName(), t, report, logger.ansiCodesSupported())))
      eventHandler.handle(Event.fromReport(taskDef(), new sbtt.TestSelector(t.name), report, endTime - startTime, seedSource))
    })
  }
}

case class Event(
   _fullyQualifiedName: String
 , _fingerprint: sbtt.Fingerprint
 , _selector: sbtt.Selector
 , _status: sbtt.Status
 , throwableO: Option[Throwable]
 , _duration: Long
 ) extends sbtt.Event {

  @inline override def fullyQualifiedName(): String = _fullyQualifiedName

  @inline override def fingerprint(): sbtt.Fingerprint = _fingerprint

  @inline override def selector(): sbtt.Selector = _selector

  @inline override def status(): sbtt.Status = _status

  @inline override def duration(): Long = _duration

  override def throwable(): sbtt.OptionalThrowable =
    throwableO.fold(new sbtt.OptionalThrowable())(new sbtt.OptionalThrowable(_))
}

object Event {

  /** The message of the throwable has no seed line. Use the overload with a `SeedSource` to add it. */
  def fromReport(taskDef: sbtt.TaskDef, selector: sbtt.Selector, report: Report, duration: Long): Event =
    fromReport(taskDef, selector, report, duration, None)

  def fromReport(
      taskDef: sbtt.TaskDef
    , selector: sbtt.Selector
    , report: Report
    , duration: Long
    , seedSource: SeedSource
    ): Event =
    fromReport(taskDef, selector, report, duration, Some(seedSource))

  private def fromReport(
      taskDef: sbtt.TaskDef
    , selector: sbtt.Selector
    , report: Report
    , duration: Long
    , seedSource: Option[SeedSource]
    ): Event = {
    val status = report.status match {
      case Failed(_, _) => sbtt.Status.Failure
      case GaveUp => sbtt.Status.Error
      case OK => sbtt.Status.Success
    }
    val maybeThrowable = FrameworkSupport.throwable(taskDef.fullyQualifiedName(), selector, report, seedSource)
    Event(taskDef.fullyQualifiedName(), taskDef.fingerprint(), selector, status, maybeThrowable, duration)
  }
}

/**
  * This exception carries the rendered report of a property which did not pass, plus a stack trace synthesised from
  * the source locations captured at the failing assertions - at most one frame per failure,
  * and none at all when no location was captured.
  *
  * It used to suppress printStackTrace entirely to keep the JUnit test report XML free of a
  * noisy and meaningless stacktrace. That is no longer necessary now that the trace is
  * synthesised rather than filled in from wherever this happened to be constructed, and
  * letting it print is what makes the failure navigable.
  *
  * Reference:
  * - https://github.com/hedgehogqa/scala-hedgehog/pull/93#issuecomment-512032204
  * - https://github.com/sbt/sbt/blob/d4df289f2d6a0b8f6582346f331cd44408112c95/testing/src/main/scala/sbt/JUnitXmlTestsListener.scala#L128
  */
class MessageOnlyException(message: String) extends Exception(message)
