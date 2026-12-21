package hedgehog

import hedgehog.core._
import hedgehog.Gen._
import hedgehog.runner._

object PropertyTest extends Properties {

  def tests: List[Test] =
    List(
      example("example1", example1)
    , example("applicative", testApplicative)
    , property("applicative shrink", testApplicativeShrinking)
    , example("monad shrinking", testMonadShrinking)
    , example("total", total)
    , example("fail", fail)
    , property("matchPatternExample", matchPatternExample)
    , property("matchMoreThanOnePatternExample", matchMoreThanOnePatternExample)
    , property("matchShouldFailureForNonMatchingCaseExample", matchShouldFailureForNonMatchingCaseExample)
    , example("a test limit of 0 passes with 0 tests", testZeroTestLimit)
    )

  def testZeroTestLimit: Result = {
    val r = Property.check(
      PropertyConfig.default.copy(testLimit = SuccessCount(0)),
      Property.point(Result.success),
      Seed.fromLong(5489)
    )
    (r.status ==== Status.ok) and (r.tests ==== SuccessCount(0))
  }

  def example1: Result = {
    /* Seed 437 gives the same `Report` as seed 5489 gave before issue #307: 5 successes, 16 discards and 3 shrinks. */
    val seed = Seed.fromLong(437)
    val r = Property.check(PropertyConfig.default, for {
      x <- Gen.char('a', 'z').log("x")
      y <- int(Range.linear(0, 50)).log("y")
      _ <- if (y % 2 == 0) Property.discard else Property.point(())
    } yield Result.assert(y < 87 && x <= 'r'), seed)
    r ==== Report(SuccessCount(5), DiscardCount(16), Coverage.empty, Examples.empty, Failed(ShrinkCount(3), List(
        ForAll("x", "s")
      , ForAll("y", "3")
      /* `SourceLocation` equality ignores the position, so any `SourcePos` will do here. */
      , SourceLocation(SourcePos.unknown))
      ))
  }

  def testApplicative: Result = {
    /* Seed 437 gives the same `Report` as seed 5489 gave before issue #307: 5 successes, 16 discards and 3 shrinks. */
    val seed = Seed.fromLong(437)
    val r = Property.check(PropertyConfig.default, forTupled(
      Gen.char('a', 'z').log("x")
    , Gen.int(Range.linear(0, 50)).log("y")
    )
    .flatMap { case (x, y) =>
      (if (y % 2 == 0) Property.discard else Property.point(())).map(_ =>
      Result.assert(y < 87 && x <= 'r')
    )}, seed)
    r ==== Report(SuccessCount(5), DiscardCount(16), Coverage.empty, Examples.empty, Failed(ShrinkCount(3), List(
        ForAll("x", "s")
      , ForAll("y", "3")
      /* `SourceLocation` equality ignores the position, so any `SourcePos` will do here. */
      , SourceLocation(SourcePos.unknown))
      ))
  }

  def testApplicativeShrinking: Property = {
    for {
      l <- Gen.long(Range.linearFrom(0L, Long.MinValue, Long.MaxValue)).forAll
    } yield {
      val seed = Seed.fromLong(l)
      val r = Property.report(PropertyConfig.default, Some(Size(100)), seed, forTupled(
        Gen.int(Range.linear(0, 10)).log("x")
      , Gen.int(Range.linear(0, 10)).log("y")
      ).map { case (x, y) => Result.assert(x < y) })
      statusLog(r.status) ==== List(ForAll("x", "0"), ForAll("y", "0"), SourceLocation(SourcePos.unknown))
    }
  }

  def testMonadShrinking: Result = {
    /* This is one example where using a monad we don't find the optimal shrink (like we do with applicative) */
    /* Seed 61 gives a shrink that stops at x = 10, not at the optimal x = 0. */
    val seed = Seed.fromLong(61)
    val r = Property.report(PropertyConfig.default, Some(Size(100)), seed, for {
      x <- Gen.int(Range.linear(0, 10)).log("x")
      y <- Gen.int(Range.linear(0, 10)).log("y")
    } yield Result.assert(x < y))
    statusLog(r.status) ==== List(ForAll("x", "10"), ForAll("y", "0"), SourceLocation(SourcePos.unknown))
  }

  case class USD(value: Long)
  case class Item(name: String, price: USD)
  case class Order(items: List[Item]) {

    def total: USD =
      USD(items.map(_.price.value).sum)
  }

  def merge(xs: Order, ys: Order): Order = {
    val extra =
      if (xs.items.exists(_.price.value > 50) || ys.items.exists(_.price.value > 50) )
        List(Item("processing", USD(1)))
      else
        Nil
    Order(xs.items ++ ys.items ++ extra)
  }

  def cheap: Gen[Item] =
    for {
      n <- element("sandwich", List("noodles"))
      p <- long(Range.constant(5, 10)).map(USD.apply)
    } yield Item(n, p)

  def expensive: Gen[Item] =
    for {
      n <- element("oculus", List("vive"))
      p <- long(Range.linear(1000, 2000)).map(USD.apply)
    } yield Item(n, p)

  def order(gen: Gen[Item]): Gen[Order] =
    gen.list(Range.linear(0, 50)).map(Order.apply)

  def total: Result = {
    val seed = Seed.fromLong(5489)
    val r = Property.check(PropertyConfig.default, for {
      x <- order(cheap).log("cheap")
      y <- order(expensive).log("expensive")
    } yield Result.assert(merge(x, y).total.value == x.total.value + y.total.value)
      , seed)
    r ==== Report(SuccessCount(3), DiscardCount(0), Coverage.empty, Examples.empty, Failed(ShrinkCount(3), List(
        ForAll("cheap", "Order(List())")
      , ForAll("expensive", "Order(List(Item(oculus,USD(1000))))")
      , SourceLocation(SourcePos.unknown)
      )))
  }

  def fail: Result =
    Property.checkRandom(PropertyConfig.default, Property.point(Result.failure)).status ====
      Failed(ShrinkCount(0), List(SourceLocation(SourcePos.unknown)))

  def statusLog(s: Status): List[Log]=
    s match {
      case f@Failed(_, _) =>
        f.log
      case _ =>
        Nil
    }

  def matchPatternExample: Property =
    for {
      x <- Gen.element1("abc").log("x")
      y <- Gen.integral[Long](Range.constant(5L, 10L), identity).map(USD.apply).lift
    } yield {
      Item(x, y) matchPattern { case Item("abc", _) => }
    }

  def matchMoreThanOnePatternExample: Property =
    for {
      x <- Gen.element1("abc", "bbb", "ccc").log("x")
      y <- Gen.integral[Long](Range.constant(5L, 10L), identity).map(USD.apply).log("y")
    } yield {
      Item(x, y) matchPattern {
        case Item("abc", USD(_)) =>
        case Item("bbb", USD(_)) =>
        case Item("ccc", USD(_)) =>
      }
    }

  def matchShouldFailureForNonMatchingCaseExample: Property =
    for {
      x <- Gen.element1("abc", "bbb", "ccc").log("x")
      y <- Gen.integral[Long](Range.constant(5L, 10L), identity).map(USD.apply).log("y")
    } yield {
      val result = Item(x, y) matchPattern {
        case Item("abc", USD(_)) =>
        case Item("ccc", USD(_)) =>
      }
      if (x == "bbb") {
        result ==== Result.failure
      } else {
        result ==== Result.success
      }
    }

}
