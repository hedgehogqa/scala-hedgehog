package hedgehog.core

import hedgehog.random._

case class Seed(seed: MersenneTwister64) {

  /**
   * Returns a value in `[min(from, to), max(from, to)]`. Each value has the same probability.
   *
   * The number of values in the range (`bound`) can be up to `2^64`, so it is kept as an unsigned `Long`,
   * which cannot overflow. A random `Long`, treated as unsigned, below `2^64 % bound` is rejected, because these values would make
   * the lowest values of the range more likely than the others. The rejection probability is less than 1/2,
   * and it is close to 0 for small ranges, so almost every call uses one random `Long`.
   */
  def chooseLong(from: Long, to: Long): (Seed, Long) = {
    val next =
      if (from == to) {
        (seed.nextLong._1, from)
      } else {
        val min = math.min(from, to)
        /* The number of values in [min, max] as an unsigned Long. It is 0 when the range has all 2^64 values. */
        val bound = math.max(from, to) - min + 1
        if (bound == 0L) {
          seed.nextLong
        } else {
          /* (2^64 - bound) % bound == 2^64 % bound */
          val threshold = java.lang.Long.remainderUnsigned(-bound, bound)
          @annotation.tailrec
          def loop(state: MersenneTwister64): (MersenneTwister64, Long) = {
            val (nextState, x) = state.nextLong
            if (java.lang.Long.compareUnsigned(x, threshold) < 0)
              loop(nextState)
            else
              (nextState, min + java.lang.Long.remainderUnsigned(x, bound))
          }
          loop(seed)
        }
      }
    (Seed(next._1), next._2)
  }

  def chooseDouble(from: Double, to: Double): (Seed, Double) = {
    // Previously was doing something like:
    // https://github.com/typelevel/scalacheck/blob/86bd34e20ef4ce91a5f3ae5d70b6d96bfac885cf/src/main/scala/org/scalacheck/Gen.scala#L366-L379
    // Have updated to use the more stable haskell version
    // http://hackage.haskell.org/package/random-1.1/docs/src/System.Random.html#randomRFloating
    val (s2, next) = seed.nextDouble
    (Seed(s2), 2.0 * (0.5 * from + next * (0.5 * to - 0.5 * from)))
  }
}

object Seed {

  // FIX: predef IO
  def fromTime(): Seed =
    fromLong(System.nanoTime)

  def fromLong(seed: Long): Seed =
    Seed(MersenneTwister64.fromSeed(seed))
}

