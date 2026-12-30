package hedgehog.core

import hedgehog.Size
import hedgehog.predef._

import scala.annotation.tailrec

trait MonadGenT[M[_]] {

  def lift[A](gen: GenT[A]): M[A]

  def scale[A](gen: M[A], f: Size => Size): M[A]

  def shrink[A](gen: M[A], f: A => List[A]): M[A]

  /**
   * Generates a value that satisfies a predicate, and keeps only the shrinks
   * that satisfy it.
   *
   * When the generated value fails `p`, it runs `gen` again. Try `k` (from 0
   * to 100) runs `gen` with the size that `filter` gets plus `2 * k`, up to
   * [[hedgehog.Size.max]]. When all 101 tries fail, the whole generator is
   * discarded. When `gen` discards, `filter` discards too and does not try
   * again.
   *
   * It does not run `gen` again for the shrinks of the generated value. (A
   * shrink of an outer value in a `flatMap` runs the whole filter again. When
   * `gen` itself uses `flatMap`, its own shrinks can have new random values.)
   * It runs `p` on each shrink when the shrinker reads it: a shrink that fails
   * `p` is replaced by its own direct shrinks that pass `p`, and a discarded
   * shrink is removed. It does not search more than one level below a shrink
   * that fails `p`, and it keeps at most 10000 of these direct shrinks for each
   * value that the shrinker reaches. The shrinks that pass `p` come before the
   * shrinks that replace the others.
   */
  def filter[A](gen: M[A], p: A => Boolean): M[A]
}

object MonadGenT {

  implicit val GenMonadGenT: MonadGenT[GenT] =
    new MonadGenT[GenT] {

      def lift[A](gen: GenT[A]): GenT[A] =
        gen

      def scale[A](gen: GenT[A], f: Size => Size): GenT[A] =
        gen.scale(f)

      def shrink[A](gen: GenT[A], f: A => List[A]): GenT[A] =
        gen.shrink(f)

      def filter[A](gen: GenT[A], p: A => Boolean): GenT[A] =
        gen match {
          case filtered: FilteredGenT[x, A] =>
            new FilteredGenT[x, A](
              firstPassingTry(filtered.unfiltered, (y: x) => p(filtered.f(y)))
            , y => filtered.p(y) && p(filtered.f(y))
            , filtered.f
            )
          case _ =>
            new FilteredGenT[A, A](firstPassingTry(gen.run, p), p, identity)
        }
    }

  /**
   * A generator that `filter` made. `unfiltered` gives the tree of the first
   * try that passes, with its shrinks not filtered yet. So the next `filter`
   * in a row can join the predicates for the shrinks, and still does its own
   * tries for the generated value.
   *
   * `f` is the function of the `map` calls after the filter. `map` only
   * remembers it, so a filter after a `map` is joined too. The predicate of
   * that filter needs the result of `f`, so `f` runs one more time for each
   * shrink that such a filter checks.
   *
   * If the next `filter` searched below the shrinks that this one filtered,
   * each filter in a row would make the shrinker try many more values. If it
   * joined the predicates for the generated value too, the filters would share
   * one set of 101 tries. Then the same seed could give another value, and a
   * rare value could be discarded more often.
   */
  private final class FilteredGenT[X, A](
      val unfiltered: (Size, Seed) => Tree[(Seed, Option[X])]
    , val p: X => Boolean
    , val f: X => A
    ) extends GenT[A]((size, seed) =>
        Tree.filterChildren(unfiltered(size, seed))(shrinkFilter(p)).map(t => (t._1, t._2.map(f)))) {
    override def map[B](g: A => B): GenT[B] =
      new FilteredGenT[X, B](unfiltered, p, x => g(f(x)))
  }

  /**
   * Gives the tree of the first try whose value passes `p`. Its shrinks are not
   * filtered. A discarded try, or 101 tries that fail, give a discard with no
   * shrinks.
   */
  private def firstPassingTry[A](
      run: (Size, Seed) => Tree[(Seed, Option[A])]
    , p: A => Boolean
    ): (Size, Seed) => Tree[(Seed, Option[A])] =
    (size, seed) => {
      @tailrec
      def try_(k: Int, trySeed: Seed): Tree[(Seed, Option[A])] =
        if (k > 100)
          Tree.TreeApplicative.point((trySeed, Option.empty[A]))
        else {
          val tree = run(Size(math.min(Size.max, size.value + 2 * k)), trySeed)
          tree.value match {
            case (nextSeed, Some(a)) =>
              if (p(a))
                tree
              else
                try_(k + 1, nextSeed)
            case (_, None) =>
              /* The generator discarded, so `filter` discards too. */
              Tree.TreeApplicative.point(tree.value)
          }
        }
      try_(0, seed)
    }

  /**
   * The filter for the shrinks of a value that passes `p`: a shrink that
   * passes `p` is kept, a shrink that fails `p` is replaced by its own shrinks
   * that pass `p`, and a discarded shrink is removed with its shrinks.
   */
  private def shrinkFilter[A](p: A => Boolean)(node: (Seed, Option[A])): Tree.ChildFilter =
    node match {
      case (_, Some(a)) =>
        if (p(a))
          Tree.ChildFilter.keep
        else
          Tree.ChildFilter.replace
      case (_, None) =>
        Tree.ChildFilter.remove
    }

  implicit def StateTMonadGenT[M[_], S](implicit F: Functor[M], G: MonadGenT[M]): MonadGenT[StateT[M, S, *]] =
    new MonadGenT[StateT[M, S, *]] {

      def lift[A](gen: GenT[A]): StateT[M, S, A] =
        StateT(s => F.map(G.lift(gen))(a => (s, a)))

      def scale[A](gen: StateT[M, S, A], f: Size => Size): StateT[M, S, A] =
        gen.hoist(a =>  G.scale(a, f))

      def shrink[A](gen: StateT[M, S, A], f: A => List[A]): StateT[M, S, A] =
        gen.hoist(s => G.shrink(s, x => f(x._2).map(x._1 -> _)))

      /** Each try runs from the state that `filter` gets, not from the state that a failed try left. */
      def filter[A](gen: StateT[M, S, A], p: A => Boolean): StateT[M, S, A] =
        gen.hoist(m => G.filter[(S, A)](m, { case (_, a) => p(a) }))
    }
}
