package hedgehog.core

import hedgehog._
import hedgehog.predef._

/**
 * Generator for random values of `A`.
 */
case class GenT[A](run: (Size, Seed) => Tree[(Seed, Option[A])]) {

  def map[B](f: A => B): GenT[B] =
    GenT((size, seed) => run(size, seed).map(t => t.copy(_2 = t._2.map(f))))

  def flatMap[B](f: A => GenT[B]): GenT[B] =
    GenT((size, seed) => run(size, seed).flatMap(x =>
      x._2.fold(Tree.TreeApplicative.point(x.copy(_2 = Option.empty[B])))(a => f(a).run(size, x._1))
    ))

  def mapTree[B](f: Tree[(Seed, Option[A])] => Tree[(Seed, Option[B])]): GenT[B] =
    GenT((size, seed) => f(run(size, seed)))

  /**
   * Widens this generator to produce values of a supertype `B` of `A`.
   *
   * `GenT` is invariant, so a `Gen[Cat]` is not a `Gen[Animal]` even when
   * `Cat` extends `Animal`. Use `widen` to combine generators of subtypes
   * into a generator of their common supertype:
   *
   * {{{
   * sealed trait Animal
   * final case class Cat(name: String) extends Animal
   * final case class Dog(name: String) extends Animal
   *
   * // Either name the supertype at each call site:
   * val genAnimal: Gen[Animal] =
   *   Gen.choice1(genCat.widen[Animal], genDog.widen[Animal])
   *
   * // or name it once on the combinator:
   * val genAnimal2: Gen[Animal] =
   *   Gen.choice1[Animal](genCat.widen, genDog.widen)
   * }}}
   *
   * Prefer naming the target type explicitly, as in both examples above.
   * Leaving it fully inferred (e.g. `Gen.choice1(genCat.widen, genDog.widen)`)
   * may infer an unintended type such as `Animal with Product with Serializable`
   * on Scala 2, while Scala 3 infers `Animal`.
   *
   * Sampling and shrinking are unchanged: the widened generator produces
   * exactly the values and shrink tree of the original.
   */
  def widen[B >: A]: GenT[B] =
    /* Safe: `A` occurs only in the output of `run`, so a `GenT[A]` is
     * behaviourally a `GenT[B]` for any `B >: A`. Same approach as cats'
     * `Functor.widen`.
     */
    this.asInstanceOf[GenT[B]]

  /**********************************************************************/
  // Shrinking

  /**
   * Apply a shrinking function to a generator.
   */
  def shrink(f: A => List[A]): GenT[A] =
    shrinkLazy(a => LazyList.fromList(f(a)))

  private[hedgehog] def shrinkLazy(f: A => LazyList[A]): GenT[A] =
    mapTree(_.expandLazy(x =>
      x._2.fold(LazyList.nil[(Seed, Option[A])])(a => f(a).map(y => (x._1, Some(y))))
    ))

  /**
   * Throw away a generator's shrink tree.
   */
  def prune: GenT[A] =
    mapTree(_.prune)

  /**********************************************************************/
  // Combinators - Property

  def log(name: Name): PropertyT[A] =
    // TODO Add better render, although I don't really like Show
    forAllWithLog(x => ForAll(name, x.toString))

  def forAll: PropertyT[A] =
    // TODO Add better render, although I don't really like Show
    forAllWithLog(x => x.toString)

  def forAllWithLog(f: A => Log): PropertyT[A] =
    for {
      x <- propertyT.fromGen(this)
      _ <- propertyT.writeLog(f(x))
    } yield x

  // Different from Haskell version, which uses the MonadGen typeclass
  def lift: PropertyT[A] =
    propertyT.fromGen(this)

  /**********************************************************************/
  // Combinators - Size

  /**
   * Override the size parameter. Returns a generator which uses the given size
   * instead of the runtime-size parameter.
   */
  def resize(size: Size): GenT[A] =
    if (size.value < 0)
      sys.error("Hedgehog.Random.resize: negative size")
    else
      GenT((_, seed) => run(size, seed))

  /**
   * Adjust the size parameter by transforming it with the given function.
   */
  def scale(f: Size => Size): GenT[A] =
    Gen.sized(n => resize(f(n)))

  /**
   * Make a generator smaller by scaling its size parameter.
   */
  def small: GenT[A] =
    scale(_.golden)

  /**********************************************************************/
  // Combinators - Conditional

  /**
   * Discards the generator if the generated value does not satisfy the predicate.
   */
  def ensure(p: A => Boolean): GenT[A] =
    this.flatMap(x => if (p(x)) Gen.constant(x) else Gen.discard)

  /**
   * Generates a value that satisfies a predicate.
   *
   * We keep some state to avoid looping forever.
   * If we trigger these limits then the whole generator is discarded.
   *
   * Each retry increases the size by 2, up to [[hedgehog.Size.max]]. When the
   * size reaches [[hedgehog.Size.max]], the retries stay at
   * [[hedgehog.Size.max]]. They do not wrap back to a small size.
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
  def filter(p: A => Boolean): GenT[A] =
    Gen.filter(this)(p)

  /**
   * Generates a value that satisfies a predicate.
   *
   * Equivalent to `filter` and is used in for-comprehensions.
   */
  def withFilter(p: A => Boolean): GenT[A] =
    filter(p)

  /**********************************************************************/
  // Combinators - Collections

  /** Generates a 'None' some of the time. */
  def option: GenT[Option[A]] =
    Gen.sized(size =>
      Gen.frequency1(
        2 -> Gen.constant(Option.empty[A])
      , 1 + size.value -> this.map(some)
      )
    )

  /** Generates a list using a 'Range' to determine the length. */
  def list(range: Range[Int]): GenT[List[A]] =
    Gen.list(this, range)
}

abstract class GenImplicits1 {

  implicit val GenFunctor: Functor[GenT] =
    new Functor[GenT] {
      override def map[A, B](fa: GenT[A])(f: A => B): GenT[B] =
        fa.map(f)
    }
}

abstract class GenImplicits2 extends GenImplicits1 {

  implicit val GenApplicative: Applicative[GenT] =
    new Applicative[GenT] {
      def point[A](a: => A): GenT[A] =
        GenT((_, s) => Tree.TreeApplicative.point((s, Some(a))))
      override def ap[A, B](fa: => GenT[A])(f: => GenT[A => B]): GenT[B] =
        GenT((size, seed) => {
          val f2 = f.run(size, seed)
          val fa2 = fa.run(size, f2.value._1)
          Applicative.zip(fa2, f2).map { case ((seed2, oa), (_, o)) =>
            (seed2, o.flatMap(y => oa.map(y(_))))
          }
        })
    }
}

object GenT extends GenImplicits2 {

  /** Stack-safe `replicateM(n, gen)`. */
  def replicate[A](n: Int, gen: GenT[A]): GenT[List[A]] =
    replicateWith(n, gen)(Tree.zipAll(_))

  /**
   * Like [[replicate]], but the list can also shrink by removing elements. The
   * elements that stay can still shrink after a removal.
   */
  private[hedgehog] def replicateWithRemovals[A](n: Int, gen: GenT[A]): GenT[List[A]] =
    replicateWith(n, gen)(Tree.zipAllWithRemovals(_))

  /** Runs `gen` `n` times. `zip` makes the tree of the list from the trees of the elements. */
  private def replicateWith[A](n: Int, gen: GenT[A])(
      zip: Vector[Tree[(Seed, Option[A])]] => Tree[List[(Seed, Option[A])]]
    ): GenT[List[A]] =
    GenT((size, seed0) => {
      val trees = Vector.newBuilder[Tree[(Seed, Option[A])]]
      var seed = seed0
      var i = 0
      while (i < n) {
        val t = gen.run(size, seed)
        trees += t
        seed = t.value._1
        i += 1
      }
      zip(trees.result()).map(xs => (seed, sequenceOption(xs.map(_._2))))
    })

  private def sequenceOption[A](xs: List[Option[A]]): Option[List[A]] =
    if (xs.forall(_.isDefined)) Some(xs.map(_.get)) else None

  implicit val GenMonad: Monad[GenT] =
    new Monad[GenT] {

     override def map[A, B](fa: GenT[A])(f: A => B): GenT[B] =
       fa.map(f)

     override def point[A](a: => A): GenT[A] =
       GenApplicative.point(a)

     override def ap[A, B](fa: => GenT[A])(f: => GenT[A => B]): GenT[B] =
       GenApplicative.ap(fa)(f)

      override def bind[A, B](fa: GenT[A])(f: A => GenT[B]): GenT[B] =
        fa.flatMap(f)
    }
}
