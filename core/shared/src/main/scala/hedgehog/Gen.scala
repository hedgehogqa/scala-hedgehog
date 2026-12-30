package hedgehog

import hedgehog.core._
import hedgehog.predef._

import scala.annotation.nowarn

trait GenTOps extends MonadGenOps[Gen] {

  /**********************************************************************/
  // Combinators

  /**
   * Generates a list using a 'Range' to determine the length.
   *
   * The list shrinks by removing elements and by shrinking its elements. The
   * elements that stay can still shrink after a removal. A long list removes
   * elements first, and a short list shrinks its elements first. At the end,
   * all the elements shrink together, for example for a property that fails
   * only for equal elements. No shrink is shorter than the lower bound of the
   * range.
   */
  override def list[A](gen: GenT[A], range: Range[Int])(implicit F: Monad[GenT], G: MonadGen[GenT]): GenT[List[A]] =
    sized(size =>
      ensure(
        F.bind(integral_(range, _.toInt))(k => GenT.replicateWithRemovals(k, gen))
      , Range.atLeast(range.lowerBound(size), _)
      )
    )

  /**********************************************************************/
  // Combinators - Integral

  def int(range: Range[Int]): GenT[Int] =
    integral(range, _.toInt)

  def short(range: Range[Short]): GenT[Short] =
    integral(range, _.toShort)

  def long(range: Range[Long]): GenT[Long] =
    integral(range, identity)

  def byte(range: Range[Byte]): GenT[Byte] =
    integral(range, _.toByte)

  def char(lo: Char, hi: Char): GenT[Char] =
    long(Range.constant(lo.toLong, hi.toLong)).map(_.toChar)

  /**********************************************************************/
  // Combinators - Enumeration

  /**
   * Generates a random boolean.
   *
   * _This generator shrinks to 'False'._
   */
  def boolean: GenT[Boolean] =
    element1(false, true)

  /**********************************************************************/
  // Combinators - Fractional

  def double(range: Range[Double]): GenT[Double] =
    double_(range).shrink(Shrink.towardsFloat(range.origin, _))

  def double_(range: Range[Double]): GenT[Double] =
    Gen.generate((size, seed) => {
      val (x, y) = range.bounds(size)
      seed.chooseDouble(x, y)
    })

  /**********************************************************************/
  // Combinators - Choice

  /**
   * Trivial generator that always produces the same element.
   */
  def constant[A](x: => A): GenT[A] =
    GenT.GenApplicative.point(x)

  /**
   * Randomly selects one of the elements in the list.
   *
   * This generator shrinks towards the first element in the list.
   */
  def element1[A](x: A, xs: A*): GenT[A] =
    element(x, xs.toList)

  /**
   * Randomly selects one of the elements in the list.
   *
   * This generator shrinks towards the first element in the list.
   */
  def element[A](x: A, xs: List[A]): GenT[A] =
    int(Range.constant(0, xs.length)).map(i => (x :: xs)(i))

  /**
   * Randomly selects one of the elements in the list.
   *
   * This generator shrinks towards the first element in the list.
   *
   * WARNING: This may throw an exception if the list is empty,
   * please use one of the other `element` variants if possible
   */
  def elementUnsafe[A](xs: List[A]): GenT[A] =
    xs match {
      case Nil =>
        sys.error("element: used with empty list")
      case h :: t =>
        element(h, t)
    }

  /**
   * Randomly selects one of the generators in the list.
   *
   * This generator shrinks towards the first generator in the list.
   */
  def choice1[A](x: GenT[A], xs: GenT[A]*): GenT[A] =
    choice(x, xs.toList)

  /**
   * Randomly selects one of the generators in the list.
   *
   * This generator shrinks towards the first generator in the list.
   */
  def choice[A](x: GenT[A], xs: List[GenT[A]]): GenT[A] =
    int(Range.constant(0, xs.length)).flatMap(i => (x :: xs)(i))

  /**
   * Uses a weighted distribution to randomly select one of the generators in the list.
   *
   * This generator shrinks towards the first generator in the list.
   */
   def frequency1[A](a: (Int, GenT[A]), l: (Int, GenT[A])*): GenT[A] =
     frequency(a, l.toList)

   /**
    * Uses a weighted distribution to randomly select one of the generators in the list.
    *
    * This generator shrinks towards the first generator in the list.
    */
   def frequency[A](a: (Int, GenT[A]), l: List[(Int, GenT[A])]): GenT[A] = {
     @annotation.tailrec
     def pick(n: Long, x: (Int, GenT[A]), xs: List[(Int, GenT[A])]): GenT[A] =
       if (n <= x._1)
         x._2
       else
         xs match {
           case Nil =>
             sys.error("Invariant: frequency hits an impossible code path")
           case h :: t =>
             pick(n - x._1, h, t)
         }
     val hasNonPositive = (a :: l).exists {
       case (weight, _) => weight <= 0
     }
     if (hasNonPositive) sys.error("Invariant: a non-positive weight was given")
     val total = (a :: l).map(_._1.toLong).sum
     for {
       n <- long(Range.constant(1, total))
       x <- pick(n, a, l)
     } yield x
   }

  /**
    * Uses a weighted distribution to randomly select one of the generators in the list.
    *
    * This generator shrinks towards the first generator in the list.
    *
    * WARNING: This may throw an exception if the list is empty,
    * please use one of the other `frequency` variants if possible.
    */
  def frequencyUnsafe[A](xs: List[(Int, GenT[A])]): GenT[A] =
    xs match {
      case Nil =>
        sys.error("frequency: used with empty list")
      case h :: t =>
        frequency(h, t)
    }
}

trait MonadGenOps[M[_]] {

  /**********************************************************************/
  // Combinators

  /**
   * Runs a `Option` generator until it produces a `Some`.
   *
   * This is implemented using `filter` and has the same caveats.
   */
  def fromSome[A](gen: M[Option[A]])(implicit F: Monad[M], G: MonadGen[M]): M[A] =
    F.map(filter(gen)(_.isDefined))(
      _.getOrElse(sys.error("fromSome: internal error, unexpected None"))
    )

  /**
   * Construct a generator that depends on the size parameter.
   */
  def generate[A](f: (Size, Seed) => (Seed, A))(implicit G: MonadGen[M]): M[A] =
    G.lift(GenT((size, seed) => {
      val (s2, a) = f(size, seed)
      Tree.TreeApplicative.point((s2, some(a)))
    }))

  /** Generates a list using a 'Range' to determine the length. */
  def list[A](gen: M[A], range: Range[Int])(implicit F: Monad[M], G: MonadGen[M]): M[List[A]] =
    sized(size =>
      ensure(
        G.shrink(
          F.bind(integral_(range, _.toInt))(k => replicateM[M, A](k, gen))
        , Shrink.list
        )
      , Range.atLeast(range.lowerBound(size), _)
      )
    )

  /**********************************************************************/
  // Combinators - Size

  /**
   * Construct a generator that depends on the size parameter.
   */
  def sized[A](f: Size => M[A])(implicit F: Monad[M], G: MonadGen[M]): M[A] =
    F.bind(generate((size, seed) => (seed, size)))(f)

  /**********************************************************************/
  // Combinators - Integral

  /**
   * Generates a random integral number in the given `[inclusive,inclusive]` range.
   *
   * When the generator tries to shrink, it will shrink towards the
   * [[Range.origin]] of the specified [[Range]].
   *
   * For example, the following generator will produce a number between `1970`
   * and `2100`, but will shrink towards `2000`:
   *
   * {{{
   * Gen.integral(Range.constantFrom(2000, 1970, 2100))
   * }}}
   *
   * Some sample outputs from this generator might look like:
   *
   * {{{
   * === Outcome ===
   * 1973
   * === Shrinks ===
   * 2000
   * 1987
   * 1980
   * 1976
   * 1974
   *
   * === Outcome ===
   * 2061
   * === Shrinks ===
   * 2000
   * 2031
   * 2046
   * 2054
   * 2058
   * 2060
   * }}}
   */
  def integral[A : Integral](range: Range[A], fromLong : Long => A)(implicit F: MonadGen[M]): M[A] =
    F.shrink(integral_[A](range, fromLong), Shrink.towards(range.origin, _))

  /**
   * Generates a random integral number in the `[inclusive,inclusive]` range.
   *
   * ''This generator does not shrink.''
   */
  def integral_[A](range: Range[A], fromLong : Long => A)(implicit G: MonadGen[M], I: Integral[A]): M[A] =
    generate((size, seed) => {
      val (x, y) = range.bounds(size)
      val (s2, a) = seed.chooseLong(I.toLong(x), I.toLong(y))
      (s2, fromLong(a))
    })

  /**********************************************************************/
  // Combinators - Conditional

  /**
   * Discards the whole generator.
   */
  def discard[A](implicit G: MonadGen[M]): M[A] =
    G.lift(
      GenT((_, seed) => Tree.TreeApplicative.point((seed, None)))
    )

  /**
   * Generates a value that satisfies a predicate.
   *
   * We keep some state to avoid looping forever.
   * If we trigger these limits then the whole generator is discarded.
   *
   * Each retry increases the size by 2, up to [[Size.max]]. When the size
   * reaches [[Size.max]], the retries stay at [[Size.max]]. They do not wrap
   * back to a small size.
   *
   * So a predicate that passes only for values near the range origin can
   * discard often. To avoid the discards, generate from a narrower range
   * instead of filtering.
   *
   * The generator does not run again while the value shrinks. Instead, the
   * predicate runs on each shrink: a shrink that fails it is replaced by its
   * own direct shrinks that satisfy it, and a discarded shrink is removed. So
   * every shrink satisfies the predicate, and `filter` adds no new random
   * values. The shrinks that satisfy the predicate come first. The shrinks that
   * replace the others come after them.
   *
   * A `flatMap` can still give new random values while the value shrinks:
   *
   *  - When the generator itself uses `flatMap` (also `Gen.choice1` and
   *    `Gen.frequency`), its own shrinks can have new random values.
   *  - When `filter` is inside a `flatMap`, a shrink of the outer value runs it
   *    again, so the inner value can be a new random value. An `if` guard in a
   *    `for` is a `filter` too.
   *
   * The search goes only one level below a shrink that fails the predicate.
   * For each value that the shrinker reaches, it also keeps at most 10000 of the
   * shrinks that replace the others. A long list can have many more of them, and
   * keeping all of them could run the property hundreds of thousands of times.
   *
   * So the shrinking can stop before it reaches the smallest counterexample.
   * This can occur when few values satisfy the predicate, for lists, and for
   * generators that use `flatMap`. To avoid it, generate only values that
   * satisfy the predicate. For example, use `map(_ * 7)` instead of
   * `filter(_ % 7 == 0)`, with a range that is 7 times smaller.
   *
   * Filters in a row, also `if` guards in a row, filter the shrinks as one
   * filter with all the conditions. Each filter still does its own tries for
   * the generated value. A `map` between two filters does not change this, also
   * when it comes from a `b = f(a)` line in a `for` or from `Gen.fromSome`.
   *
   * Something else between two filters, such as a `flatMap`, separates them.
   * Then each filter searches one level below the shrinks of the filter before
   * it, so the predicates and the property can run many more times while the
   * value shrinks. With 3 or more such filters, or with 2 on a list, the
   * shrinking can seem to hang or use up the memory. A property that passes
   * also shrinks values when it uses labels, for example with `classify` or
   * `collect`. To avoid this, join the conditions in one predicate.
   *
   * On a long list, one filter that rejects many shrinks can also make the
   * property run many more times while it shrinks, up to 10000 more times for
   * each value that the shrinker reaches. The predicate has no such limit. It can
   * run up to about the square of the number of shrinks, so it must be fast. To
   * limit the length of a list, use its [[hedgehog.Range]] instead of `filter`.
   */
  @nowarn("msg=is never used")
  def filter[A](gen: M[A])(p: A => Boolean)(implicit F: Monad[M], G: MonadGen[M]): M[A] =
    /* `F` is not used, but it stays in the signature, so that code compiled
     * against an older Hedgehog that calls `filter` still links.
     */
    G.filter(gen, p)

  /**
   * Discards the generator if the generated value does not satisfy the predicate.
   */
  def ensure[A](gen: M[A], p: A => Boolean)(implicit F: Monad[M], G: MonadGen[M]): M[A] =
    F.bind(gen)(x => if (p(x)) F.point(x) else discard)
}
