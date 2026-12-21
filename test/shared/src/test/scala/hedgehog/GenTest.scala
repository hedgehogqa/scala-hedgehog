package hedgehog

import hedgehog.core._
import hedgehog.runner._

import scala.annotation.tailrec
import scala.util.Try

object GenTest extends Properties {

  def tests: List[Test] =
    List(
      property("long generates correctly", testLong)
    , property("withFilter filters values", testWithFilter)
    , example("filter retries increase the size by 2", testFilterRetrySizeIncreasesBy2)
    , example("filter retries never use a size below the start size", testFilterRetrySizeNeverDecreases)
    , example("filter retries reach the largest size", testFilterRetryReachesMaxSize)
    , example("filter tries 101 times and stays at the largest size", testFilterAllTriesSizes)
    , example("frequency is random", testFrequency)
    , property("frequency handles large weights", testFrequencyLargeWeights).withTests(100000)
    , property("frequency fails if weight is non-positive", testFrequencyNonPositiveWeight)
    , example("fromSome some", testFromSomeSome)
    , example("fromSome none", testFromSomeNone)
    , example("applicative", testApplicative)
    , example("monad", testMonad)
    , example("withFilter is lazy", testWithFilterIsLazy)
    , example("list is stack safe", testListStackSafe)
    , example("string is stack safe", testStringStackSafe)
    , example("bytes is stack safe", testBytesStackSafe)
    , property("list matches replicateM", testListMatchesReplicateM).withTests(200)
    , example("list shrinking of a large list", testListShrinkLarge)
    )

  def testLong: Property = {
    for {
      l <- Gen.long(Range.linear(Long.MaxValue / 2, Long.MaxValue)).forAll
    } yield Result.assert(l >= Long.MaxValue / 2)
  }

  def testFrequency: Result = {
    val g = Gen.frequency1((1, Gen.constant("a")), (1, Gen.constant("b")))
    val r1 = g.run(Size(1), Seed.fromLong(1)).value._2
    val r2 = g.run(Size(1), Seed.fromLong(3)).value._2

    r1 ==== Some("a") and r2 ==== Some("b")
  }

  def testFrequencyLargeWeights: Property = {
    for {
      _ <- Gen.frequency1(
        (Int.MaxValue, Gen.constant(true)),
        (Int.MaxValue, Gen.constant(false))
      ).forAll
        .cover(CoverPercentage(45), LabelName("First generator"), Cover.Boolean2Cover)
        .cover(CoverPercentage(45), LabelName("Second generator"), b => Cover.Boolean2Cover(!b))
    } yield Result.success
  }

  def testFrequencyNonPositiveWeight: Property = {
    val genPositive = Gen.int(Range.linear(1, Int.MaxValue))
    val genNonPositive = Gen.int(Range.linear(0, Int.MinValue))
    for {
      positiveWeights <- Gen.list(genPositive, Range.linear(0, 10)).forAll
      nonPositiveWeight <- genNonPositive.forAll
      position <- Gen.int(Range.linear(0, positiveWeights.size)).forAll
    } yield {
      val weights = positiveWeights.take(position) ::: nonPositiveWeight :: positiveWeights.drop(position)
      val frequencies = weights.map(_ -> Gen.constant(true))
      val attempt = Try(Gen.frequency(
        frequencies.head,
        frequencies.tail
      ))
      val expected = new RuntimeException("Invariant: a non-positive weight was given")
      Result.diffNamed("=== Failed With ===", attempt, expected) {
        case (scala.util.Failure(ex), b) => ex.getMessage == b.getMessage
        case _ => false
      }
    }
  }

  def testFromSomeSome: Result = {
    val r = Property.checkRandom(PropertyConfig.default, Gen.fromSome(Gen.constant(Result.success).option).forAll)
    r ==== Report(SuccessCount(100), DiscardCount(0), Coverage.empty, Examples.empty, OK)
  }

  def testFromSomeNone: Result = {
    val r = Property.checkRandom(PropertyConfig.default, Gen.fromSome(Gen.constant(Option.empty[Result])).forAll)
    r ==== Report(SuccessCount(0), DiscardCount(100), Coverage.empty, Examples.empty, GaveUp)
  }

  def testApplicative: Result = {
    val r = TTree.fromTree(100, 100, forTupled(
      Gen.int(Range.linear(0, 1))
    , Gen.int(Range.linear(0, 1))
    /* Seed 3 starts the tree at (1, 1), so that both values shrink. */
    ).run(Size(100), Seed.fromLong(3)).map(_._2.orNull))
    r ==== TTree((1, 1), List(
        TTree((0, 1), List(TTree((0, 0), List())))
      , TTree((1, 0), List(TTree((0, 0), List())))
      ))
  }

  def testMonad: Result = {
    val r = TTree.fromTree(100, 100, (for {
      x <- Gen.int(Range.linear(0, 1))
      y <- Gen.int(Range.linear(0, 1))
    /* Seed 3 starts the tree at (1, 1), so that both values shrink. */
    } yield (x, y)).run(Size(100), Seed.fromLong(3)).map(_._2.orNull))
    r ==== TTree((1, 1), List(
        TTree((0, 1), List(TTree((0, 0), List())))
      , TTree((1, 0), List())
      ))
  }

  def testWithFilter: Property = {
    val genEvens = for {
      n <- Gen.int(Range.linear(0, 1))
      if n % 2 == 0
    } yield n
    for {
      n <- genEvens.forAll
    } yield n % 2 ==== 0
  }

  /** A generator that gives the size it runs with. */
  def genSize: Gen[Int] =
    Gen.sized(size => Gen.constant(size.value))

  /**
   * Run `genSize.filter(p)` with the start size `start`. `genSize` does not use
   * the seed, so a fixed seed is enough.
   */
  def runFilteredSize(start: Int)(p: Int => Boolean): Option[Int] =
    genSize.filter(p).run(Size(start), Seed.fromLong(0L)).value._2

  /** Each start size from 1 to `Size.max`. */
  def allStartSizes: List[Int] =
    (1 to Size.max).toList

  /**
   * Each `filter` retry increases the size by 2 while the size stays at or
   * below `Size.max`. So the first retry size that is `target` or more is
   * `start + 2 * k`, with the smallest `k` that reaches `target`. The fix for
   * issue #338 does not change this. The test checks each pair of `start` and
   * `target`.
   */
  def testFilterRetrySizeIncreasesBy2: Result =
    Result.all(
      for {
        start <- allStartSizes
        /* The largest retry size `start + 2 * k` that is at or below `Size.max`. */
        largest = start + 2 * ((Size.max - start) / 2)
        target <- (start to largest).toList
      } yield {
        val expected = start + 2 * ((target - start + 1) / 2)
        (runFilteredSize(start)(_ >= target) ==== Some(expected))
          .log(s"start: $start, target: $target")
      }
    )

  /**
   * Each `filter` retry uses a size that is not smaller than the start size.
   * Before the fix for issue #338, the size wrapped at `Size.max`, so the
   * retries from size 99 used sizes 1, 3, 5 and so on. The test checks each
   * start size.
   */
  def testFilterRetrySizeNeverDecreases: Result =
    Result.all(allStartSizes.map { start =>
      /* Only a retry with a size below `start` can pass, so the filter must discard. */
      (runFilteredSize(start)(_ < start) ==== None)
        .log(s"start: $start")
    })

  /**
   * The `filter` retries grow the size up to `Size.max`, so a predicate that
   * needs the largest size passes for each start size.
   */
  def testFilterRetryReachesMaxSize: Result =
    Result.all(allStartSizes.map { start =>
      (runFilteredSize(start)(_ == Size.max) ==== Some(Size.max))
        .log(s"start: $start")
    })

  /**
   * When no value passes, `filter` tries 101 times (`k` from 0 to 100) and
   * then discards. Try `k` uses the size `math.min(Size.max, start + 2 * k)`,
   * so the size stays at `Size.max` after it reaches `Size.max`. The test
   * records each size that the generator runs with, for each start size.
   */
  def testFilterAllTriesSizes: Result =
    Result.all(allStartSizes.map { start =>
      val sizes = scala.collection.mutable.ListBuffer.empty[Int]
      val genRecordedSize: Gen[Int] =
        Gen.sized { size =>
          sizes += size.value
          Gen.constant(size.value)
        }
      val actual = genRecordedSize.filter(_ => false).run(Size(start), Seed.fromLong(0L)).value._2
      val expected = (0 to 100).toList.map(k => math.min(Size.max, start + 2 * k))
      Result.all(List(
        actual ==== None
      , sizes.toList ==== expected
      )).log(s"start: $start")
    })

  def testWithFilterIsLazy: Result = {
    val _ = Gen.constant("Better watch out...").withFilter { _ =>
      throw new IllegalStateException("I told you so!")
    }
    Result.success
  }

  def testListStackSafe: Result = {
    val n = 100000
    val r = Gen.list(Gen.int(Range.linear(0, 100)), Range.singleton(n)).run(Size(100), Seed.fromLong(0))
    r.value._2.map(_.length) ==== Some(n)
  }

  def testStringStackSafe: Result = {
    val n = 100000
    val r = Gen.string(Gen.alpha, Range.singleton(n)).run(Size(100), Seed.fromLong(0))
    r.value._2.map(_.length) ==== Some(n)
  }

  def testBytesStackSafe: Result = {
    val n = 100000
    val r = Gen.bytes(Range.singleton(n)).run(Size(100), Seed.fromLong(0))
    r.value._2.map(_.length) ==== Some(n)
  }

  def testListMatchesReplicateM: Property =
    for {
      n <- Gen.int(Range.linear(0, 6)).log("n")
      seed <- Gen.long(Range.linearFrom(0, Long.MinValue, Long.MaxValue)).log("seed")
      size <- Gen.int(Range.linear(1, 100)).log("size")
    } yield {
      val g = Gen.int(Range.linear(0, 5)).ensure(_ != 3)
      def flatten(t: Tree[(Seed, Option[List[Int]])]) =
        TTree.fromTree(4, 20, t)
      val expected = predef.replicateM[GenT, Int](n, g).run(Size(size), Seed.fromLong(seed))
      val actual = GenT.replicate(n, g).run(Size(size), Seed.fromLong(seed))
      flatten(actual) ==== flatten(expected)
    }

  def testListShrinkLarge: Result = {
    val t = Gen.list(Gen.constant(0), Range.constant(0, 100000)).run(Size(100), Seed.fromLong(0))
    // Greedy shrink, as the property runner does: take the first child that still fails.
    def fails(x: (Seed, Option[List[Int]])): Boolean =
      x._2.exists(_.length >= 1000)
    @tailrec
    def shrink(t: Tree[(Seed, Option[List[Int]])]): Tree[(Seed, Option[List[Int]])] =
      predef.findMap(t.children.value)(c => if (fails(c.value)) Some(c) else None) match {
        case None => t
        case Some(c) => shrink(c)
      }
    val start = t.value._2.map(_.length).getOrElse(0)
    Result.assert(start > 10000).log("start: " + start) and
      shrink(t).value._2.map(_.length) ==== Some(1000)
  }
}
