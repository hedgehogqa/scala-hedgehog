package hedgehog

import hedgehog.core._
import hedgehog.runner._

object ShrinkTest extends Properties {

  def tests: List[Test] =
    List(
      example("test that shrinking only 'runs' the test once per shrink", testLazy)
    , example("towardsFloat tries the destination first when the difference overflows", testTowardsFloatOverflow)
    , example("towardsFloat shrinks down when the difference overflows", testTowardsFloatOverflowDown)
    , example("towardsFloat returns no shrinks when x or the destination is infinite", testTowardsFloatInfinite)
    , property("testTowardsFloat is always in range", testTowardsFloatShrinkingRange.property)
    , example("testTowardsFloat is always in range", testTowardsFloatShrinkingRange.test((Double.MinPositiveValue, 0.1)))
    , example("list", testList)
    , example("removes", testRemoves)
    , property("listLazy matches list", testListLazyMatchesList)
    , example("a generator that throws while shrinking gives a failure", testThrowWhileShrinking)
    , example("a generator that throws while shrinking an example does not throw", testThrowWhileShrinkingExample)
    , example("a generator that throws after a few shrinks keeps the smallest failure and its logs", testThrowAfterShrinks)
    , example("a generator that throws after a few shrinks of an example keeps the smallest example", testThrowAfterShrinksExample)
    )

  // https://github.com/hedgehogqa/scala-hedgehog/issues/66
  def testLazy: Result = {
    // What's that, mutable state?!?
    // We really want to observe how many times our test is _actually_ run, not just what hedgehog thinks it ran.
    // In previous incarnations we were accidentally running the test for _each_ shrink,
    // but only taking the first failed result. For any non-trivial test (ie IO test) this would basically make
    // shrinking useless.
    var failed = 0

    val r = Property.check(PropertyConfig.default, for {
      // NOTE: We're also generating lists-of-lists here at the same time
      // If implemented too strictly the shrinking _will_ run out of memory
      // https://github.com/hedgehogqa/scala-hedgehog/issues/62
      x <- Gen.string(Gen.alpha, Range.linear(0, 100)).list(Range.linear(0, 100)).log("x")
    } yield {
      val b = x.length < 5
      if (!b) {
        failed = failed + 1
      }
      Result.assert(b)
    }, Seed.fromTime())

    r.status match {
      case Failed(s, _) =>
        // This count also includes the first failure case
        ShrinkCount(failed - 1) ==== s
      case _ =>
        Result.failure.log("Test failed incorrectly")
    }
  }

  def testTowardsFloatShrinkingRange: PropertyR[(Double, Double)] = {
    PropertyR(for {
      d <- Gen.double(Range.linearFracFrom(0, Double.MinValue, Double.MaxValue)).filter(!_.isInfinity).log("d")
      x <- Gen.double(Range.linearFrac(d, Double.MaxValue)).log("x")
    } yield (d, x)){ case (d, x) =>
      val fs = Shrink.towardsFloat(d, x)
      Result.all(fs.map(f =>
        Result.assert(d <= f) and Result.assert(f <= x)
      ))
    }
  }

  /** The origin of the range is 0, so the first shrink of every value is 0,
    * and the generator throws for 0. The value is never 0 before shrinking.
    */
  def testThrowWhileShrinking: Result = {
    val gen = Gen.int(Range.constantFrom(0, 10, 100)).map(x => 1000 / x)
    val r = Property.check(PropertyConfig.default, for {
      x <- gen.log("x")
    } yield Result.assert(x > 1000), Seed.fromLong(5489))
    r.status match {
      case Failed(_, logs) =>
        Result.assert(logs.exists {
          case Info(s) => s.startsWith("Shrinking stopped because a shrink threw java.lang.ArithmeticException")
          case _ => false
        }).log(logs.toString)
      case s =>
        Result.failure.log(s"Expected a failure but got $s")
    }
  }

  /** A passed test shrinks to find the smallest example of each label. The
    * first shrink of every value is 0, and the generator throws for 0.
    */
  def testThrowWhileShrinkingExample: Result = {
    val gen = Gen.int(Range.constantFrom(0, 10, 100)).map(x => 1000 / x)
    val r = Property.check(PropertyConfig.default, for {
      _ <- gen.log("x").classify("any", _ => true)
    } yield Result.success, Seed.fromLong(5489))
    r.status ==== Status.ok
  }

  /** The generator always gives 80 and shrinks it toward 0: 80, 40, 20, 10, 5.
    * The shrinks of 5 are 0, 3 and 4, and the generator throws for 3.
    * No shrink before that is 3.
    */
  def genThrowAfterShrinks: Gen[Int] =
    Gen.int(Range.constantFrom(0, 80, 80)).map { x =>
      if (x == 3) throw new IllegalArgumentException("x is 3") else x
    }

  /** The value 0 passes and all other values fail, so the shrinking goes
    * 80, 40, 20, 10, 5 (4 shrinks) and stops at 5 when the generator throws.
    * The logs of the counterexample must stay in the failure.
    */
  def testThrowAfterShrinks: Result = {
    val r = Property.check(PropertyConfig.default, for {
      x <- genThrowAfterShrinks.log("x")
      _ <- Property.info(s"info for $x")
    } yield Result.assert(x == 0).log(s"result log for $x"), Seed.fromLong(5489))
    r.status match {
      case Failed(n, logs) =>
        (n ==== ShrinkCount(4)) and
          (logs.take(2) ==== List(ForAll(Name("x"), "5"), Info("info for 5"))) and
          Result.assert(logs.contains(Info("result log for 5"))).log(logs.toString) and
          (logs.lastOption ==== Some(Info("Shrinking stopped because a shrink threw java.lang.IllegalArgumentException: x is 3")))
      case s =>
        Result.failure.log(s"Expected a failure but got $s")
    }
  }

  /** Only values from 5 cover the label, so the shrinking for the example goes
    * 80, 40, 20, 10, 5 and stops at 5 when the generator throws.
    */
  def testThrowAfterShrinksExample: Result = {
    val r = Property.check(PropertyConfig.default.copy(testLimit = SuccessCount(1)), for {
      _ <- genThrowAfterShrinks.log("x").classify("from 5", _ >= 5)
    } yield Result.success, Seed.fromLong(5489))
    (r.status ==== Status.ok) and
      (r.examples.examples.get(LabelName("from 5")) ==== Some(List(ForAll(Name("x"), "5"))))
  }

  def testList: Result =
    Shrink.list(List(1, 2, 3)) ==== List(List(), List(2, 3), List(1, 3), List(1, 2)) and
      Shrink.list("abcd".toList).map(_.mkString) ==== List("", "cd", "ab", "bcd", "acd", "abd", "abc")

  def testRemoves: Result =
    Shrink.removes(2, "abcdef".toList).map(_.mkString) ==== List("cdef", "abef", "abcd") and
      Shrink.removes(2, "abcde".toList).map(_.mkString) ==== List("cde", "abe")

  def testListLazyMatchesList: Property =
    for {
      xs <- Gen.int(Range.linear(0, 100)).list(Range.linear(0, 50)).forAll
    } yield Shrink.listLazy(xs).toList(Int.MaxValue) ==== Shrink.list(xs)

  def testTowardsFloatOverflow: Result = {
    val fs = Shrink.towardsFloat(-Double.MaxValue, Double.MaxValue)
    Result.all(
      (fs.headOption ==== Some(-Double.MaxValue)) ::
        Result.assert(fs.length > 1).log(s"shrinks: $fs") ::
        fs.map(f => Result.assert(-Double.MaxValue <= f && f < Double.MaxValue).log(s"out of range: $f"))
    )
  }

  def testTowardsFloatOverflowDown: Result = {
    val fs = Shrink.towardsFloat(Double.MaxValue, -Double.MaxValue)
    Result.all(
      (fs.headOption ==== Some(Double.MaxValue)) ::
        Result.assert(fs.length > 1).log(s"shrinks: $fs") ::
        fs.map(f => Result.assert(-Double.MaxValue < f && f <= Double.MaxValue).log(s"out of range: $f"))
    )
  }

  def testTowardsFloatInfinite: Result =
    Result.all(
      List(
        Shrink.towardsFloat(0.0, Double.PositiveInfinity) ==== Nil
      , Shrink.towardsFloat(0.0, Double.NegativeInfinity) ==== Nil
      , Shrink.towardsFloat(Double.MaxValue, Double.PositiveInfinity) ==== Nil
      , Shrink.towardsFloat(-Double.MaxValue, Double.NegativeInfinity) ==== Nil
      , Shrink.towardsFloat(Double.PositiveInfinity, 0.0) ==== Nil
      , Shrink.towardsFloat(Double.NegativeInfinity, 0.0) ==== Nil
      )
    )
}
