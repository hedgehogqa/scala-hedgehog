package hedgehog

import hedgehog.core.Seed
import hedgehog.random.MersenneTwister64
import hedgehog.runner._

import scala.annotation.tailrec

object SeedTest extends Properties {

  /**
   * The fast deterministic examples come first. A regression in the rejection, for example a signed compare,
   * can make `chooseLong` loop for a very long time on some ranges, so a fast example must fail and be
   * reported before a test that calls such a range runs.
   */
  def tests: List[Test] =
    List(
      example("issue #307: chooseLong uses one random Long for a small range", testChooseLongSmallRangeOneDraw)
    , example("chooseLong uses one random Long and keeps the low 63 bits for [0, Long.MaxValue]", testChooseLongZeroToMaxValue)
    , example("chooseLong uses one random Long for [Long.MinValue, Long.MaxValue - 1]", testChooseLongAllButMaxValue)
    , example("chooseLong stays in range and needs about 2 random Longs for [-1, Long.MaxValue]", testChooseLongWorstRejection)
    , example("chooseLong returns from and uses one random Long when from == to", testChooseLongSingleton)
    , example("chooseLong returns the random Long as it is for the full Long range", testChooseLongFullRange)
    , example("chooseLong is uniform for [0, 9]", testChooseLongUniformSmall)
    , example("issue #307: chooseLong is uniform for [0, 3 * 2^61]", testChooseLongUniformLarge)
    , example("issue #307: chooseLong is uniform for [0, Long.MaxValue - 1]", testChooseLongUniformNearMaxValue)
    , example("chooseLong is uniform for [Long.MinValue / 2, Long.MaxValue]", testChooseLongUniformOverHalfLongs)
    , example("chooseLong is uniform for [-1, Long.MaxValue]", testChooseLongUniformWorstRejection)
    , property("chooseLong returns a value in [min, max] for any bounds", testChooseLongInRange).withTests(1000)
    , property("chooseLong gives the same result when from and to are swapped", testChooseLongSwapped).withTests(1000)
    )

  private val edgeLongs: List[Long] =
    List(Long.MinValue, Long.MinValue + 1, -1L, 0L, 1L, Long.MaxValue - 1, Long.MaxValue)

  def genBound: Gen[Long] =
    Gen.frequency1(
      50 -> Gen.long(Range.linearFrom(0L, Long.MinValue, Long.MaxValue))
    , 30 -> Gen.element(edgeLongs.head, edgeLongs.tail)
    , 20 -> Gen.long(Range.constant(-10L, 10L))
    )

  def genSeed: Gen[Seed] =
    Gen.long(Range.linearFrom(0L, Long.MinValue, Long.MaxValue)).map(Seed.fromLong)

  /** Returns how many random `Long`s were taken from `from` to get `to`, or 1000 when it is 1000 or more. */
  def drawsUsed(from: Seed, to: Seed): Int = {
    @tailrec
    def loop(state: MersenneTwister64, n: Int): Int =
      if (n >= 1000 || (n > 0 && state === to.seed)) n else loop(state.nextLong._1, n + 1)
    loop(from.seed, 0)
  }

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
        ((y ==== x) and Result.assert(s.seed === seed.seed.nextLong._1)).log(s"x: $x, seed: $n")
      }
    )

  /** `bound` is 0 (`2^64` values) in both orders of the bounds. */
  def testChooseLongFullRange: Result =
    Result.all(
      for {
        (from, to) <- List((Long.MinValue, Long.MaxValue), (Long.MaxValue, Long.MinValue))
        n <- (0L until 1000L).toList
      } yield {
        val seed = Seed.fromLong(n)
        val (expectedState, expected) = seed.seed.nextLong
        val (s, y) = seed.chooseLong(from, to)
        ((y ==== expected) and Result.assert(s.seed === expectedState)).log(s"from: $from, to: $to, seed: $n")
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

  /** `bound` is `2^63` and the threshold is 0, so no random `Long` is rejected. The result is the random `Long` without its sign bit. */
  def testChooseLongZeroToMaxValue: Result =
    Result.all(
      (0L until 1000L).toList.map { n =>
        val seed = Seed.fromLong(n)
        val (expectedState, x) = seed.seed.nextLong
        val (s, y) = seed.chooseLong(0L, Long.MaxValue)
        ((y ==== (x & Long.MaxValue)) and Result.assert(s.seed === expectedState)).log(s"seed: $n")
      }
    )

  /**
   * `bound` is `2^64 - 1` and the threshold is 1, so only the random `Long` 0 is rejected.
   * The random `Long` -1 (`2^64 - 1` as unsigned) gives `Long.MinValue`, and each other one gives `Long.MinValue + x`.
   */
  def testChooseLongAllButMaxValue: Result =
    Result.all(
      (0L until 1000L).toList.map { n =>
        val seed = Seed.fromLong(n)
        val (expectedState, x) = seed.seed.nextLong
        val (s, y) = seed.chooseLong(Long.MinValue, Long.MaxValue - 1)
        val expected = if (x == -1L) Long.MinValue else Long.MinValue + x
        ((y ==== expected) and Result.assert(s.seed === expectedState)).log(s"seed: $n, x: $x")
      }
    )

  /**
   * `bound` is `2^63 + 1` and the threshold is `2^63 - 1`, so almost half of the random `Long`s are rejected.
   * This is the worst case. Each result needs 2 random `Long`s on average.
   */
  def testChooseLongWorstRejection: Result = {
    val results =
      (0L until 2000L).toList.map { n =>
        val seed = Seed.fromLong(n)
        val (s, y) = seed.chooseLong(-1L, Long.MaxValue)
        (y, drawsUsed(seed, s))
      }
    val average = results.map(_._2).sum.toDouble / results.length
    Result.all(
      Result.assert(average <= 2.3).log(s"average random Longs for each result: $average, expected: 2") ::
        results.map { case (y, _) => Result.assert(-1L <= y).log(s"y: $y") }
    )
  }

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

  /** Checks that the share of values below `cut` is `expected`, within 0.02 (about 7 standard deviations for 30000 values). */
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

  /**
   * This checks the range from issue #307, where the old `max - min + 2` overflowed. It does not check the rejection:
   * the threshold is 2, so the test passes with or without the rejection.
   */
  def testChooseLongUniformNearMaxValue: Result =
    shareBelow(0L, Long.MaxValue - 1, 1L << 62, 0.5)

  def testChooseLongUniformOverHalfLongs: Result =
    shareBelow(Long.MinValue / 2, Long.MaxValue, 0L, 1.0 / 3)

  /**
   * This checks the range with the most rejections. Without the rejection, only the 2 highest values would be
   * less likely than the others, so this share does not detect a missing rejection. `testChooseLongUniformLarge` does.
   */
  def testChooseLongUniformWorstRejection: Result =
    shareBelow(-1L, Long.MaxValue, 1L << 62, 0.5)
}
