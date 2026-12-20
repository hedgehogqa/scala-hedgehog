package hedgehog

import hedgehog.core.Seed
import hedgehog.runner._

import scala.annotation.tailrec

object SeedTest extends Properties {

  def tests: List[Test] =
    List(
      property("chooseLong returns a value in [min, max] for any bounds", testChooseLongInRange).withTests(1000)
    , property("chooseLong gives the same result when from and to are swapped", testChooseLongSwapped).withTests(1000)
    , example("chooseLong returns from and uses one random Long when from == to", testChooseLongSingleton)
    , example("chooseLong returns the random Long as it is for the full Long range", testChooseLongFullRange)
    , example("issue #307: chooseLong uses one random Long for a small range", testChooseLongSmallRangeOneDraw)
    , example("chooseLong is uniform for [0, 9]", testChooseLongUniformSmall)
    , example("issue #307: chooseLong is uniform for [0, 3 * 2^61]", testChooseLongUniformLarge)
    , example("issue #307: chooseLong is uniform for [0, Long.MaxValue - 1]", testChooseLongUniformNearMaxValue)
    , example("chooseLong is uniform for [Long.MinValue / 2, Long.MaxValue]", testChooseLongUniformOverHalfLongs)
    )

  private val edgeLongs: List[Long] =
    List(Long.MinValue, Long.MinValue + 1, -1L, 0L, 1L, Long.MaxValue - 1, Long.MaxValue)

  def genBound: Gen[Long] =
    Gen.frequency1(
      50 -> Gen.long(Range.linearFrom(0L, Long.MinValue, Long.MaxValue))
    , 30 -> Gen.element1(edgeLongs.head, edgeLongs.tail: _*)
    , 20 -> Gen.long(Range.constant(-10L, 10L))
    )

  def genSeed: Gen[Seed] =
    Gen.long(Range.linearFrom(0L, Long.MinValue, Long.MaxValue)).map(Seed.fromLong)

  def testChooseLongInRange: Property =
    for {
      from <- genBound.log("from")
      to   <- genBound.log("to")
      seed <- genSeed.forAll
    } yield {
      val (_, x) = seed.chooseLong(from, to)
      Result.assert(math.min(from, to) <= x && x <= math.max(from, to)).log(s"x: $x")
    }

  def testChooseLongSwapped: Property =
    for {
      from <- genBound.log("from")
      to   <- genBound.log("to")
      seed <- genSeed.forAll
    } yield {
      val (s1, x1) = seed.chooseLong(from, to)
      val (s2, x2) = seed.chooseLong(to, from)
      (x1 ==== x2) and Result.assert(s1.seed === s2.seed)
    }

  def testChooseLongSingleton: Result =
    Result.all(
      for {
        x <- edgeLongs
        n <- 0L until 10L
      } yield {
        val seed = Seed.fromLong(n)
        val (s, y) = seed.chooseLong(x, x)
        (y ==== x) and Result.assert(s.seed === seed.seed.nextLong._1).log(s"x: $x, seed: $n")
      }
    )

  def testChooseLongFullRange: Result =
    Result.all(
      (0L until 1000L).toList.map { n =>
        val seed = Seed.fromLong(n)
        val (expectedState, expected) = seed.seed.nextLong
        val (s, y) = seed.chooseLong(Long.MinValue, Long.MaxValue)
        (y ==== expected) and Result.assert(s.seed === expectedState).log(s"seed: $n")
      }
    )

  /** The old code rejected every negative random Long, so about half of the results needed a second random Long. */
  def testChooseLongSmallRangeOneDraw: Result =
    Result.all(
      (0L until 1000L).toList.map { n =>
        val seed = Seed.fromLong(n)
        val (s, _) = seed.chooseLong(0L, 10L)
        Result.assert(s.seed === seed.seed.nextLong._1).log(s"seed: $n")
      }
    )

  /** Chains `count` calls of `chooseLong(from, to)` from one seed and returns the results. */
  def sample(from: Long, to: Long, count: Int): List[Long] = {
    @tailrec
    def loop(seed: Seed, n: Int, acc: List[Long]): List[Long] =
      if (n <= 0) {
        acc
      } else {
        val (next, x) = seed.chooseLong(from, to)
        loop(next, n - 1, x :: acc)
      }
    loop(Seed.fromLong(0L), count, Nil)
  }

  /** Checks that the share of values below `cut` is `expected`, within 0.02 (more than 7 standard deviations for 30000 values). */
  def shareBelow(from: Long, to: Long, cut: Long, expected: Double): Result = {
    val count = 30000
    val share = sample(from, to, count).count(_ < cut).toDouble / count
    Result.assert(math.abs(share - expected) <= 0.02)
      .log(s"share of values below $cut in [$from, $to]: $share, expected: $expected")
  }

  def testChooseLongUniformSmall: Result = {
    val count = 20000
    val counts = sample(0L, 9L, count).groupBy(identity).map { case (k, xs) => k -> xs.length }
    Result.all(
      (0L to 9L).toList.map { k =>
        val c = counts.getOrElse(k, 0)
        /* Expected 2000 for each value. The standard deviation is about 42. */
        Result.assert(1800 <= c && c <= 2200).log(s"count of $k: $c")
      }
    )
  }

  /** The old code returned values in the lowest third of this range for about half of the results. */
  def testChooseLongUniformLarge: Result =
    shareBelow(0L, 3L << 61, 1L << 61, 1.0 / 3)

  def testChooseLongUniformNearMaxValue: Result =
    shareBelow(0L, Long.MaxValue - 1, 1L << 62, 0.5)

  def testChooseLongUniformOverHalfLongs: Result =
    shareBelow(Long.MinValue / 2, Long.MaxValue, 0L, 1.0 / 3)
}
