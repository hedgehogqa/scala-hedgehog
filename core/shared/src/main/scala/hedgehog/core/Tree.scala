package hedgehog.core

import hedgehog.predef._

import scala.annotation.tailrec

/**
 * NOTE: This differs from the Haskell version by not having an effect on the `Node` for performance reasons.
 * See `haskell-difference.md` for more information.
 *
 * FIXME The `LazyList` here is critical to avoid running extra tests during shrinking.
 * The alternative might be something like:
 * https://github.com/hedgehogqa/scala-hedgehog/compare/topic/issue-66-lazy-shrinking
 */
case class Tree[A](value: A, children: Identity[LazyList[Tree[A]]]) {

  def map[B](f: A => B): Tree[B] =
    Tree.TreeFunctor.map(this)(f)

  def flatMap[B](f: A => Tree[B]): Tree[B] =
    Tree.TreeMonad.bind(this)(f)

  def expand(f: A => List[A]): Tree[A] =
    expandLazy(a => LazyList.fromList(f(a)))

  private[hedgehog] def expandLazy(f: A => LazyList[A]): Tree[A] =
    Tree(
      this.value, this.children.map(_.map(_.expandLazy(f)) ++ Tree.unfoldForestLazy(f, this.value))
    )

  def prune: Tree[A] =
    Tree(this.value, Identity(LazyList()))
}

abstract class TreeImplicits1 {

  implicit val TreeFunctor: Functor[Tree] =
    new Functor[Tree] {
      override def map[A, B](fa: Tree[A])(f: A => B): Tree[B] =
        Tree(f(fa.value), fa.children.map(_.map(_.map(f))))
    }
}

abstract class TreeImplicits2 extends TreeImplicits1 {

  implicit val TreeApplicative: Applicative[Tree] =
    new Applicative[Tree] {
      def point[A](a: => A): Tree[A] =
        Tree(a, Identity(LazyList()))
      def ap[A, B](fa: => Tree[A])(f: => Tree[A => B]): Tree[B] =
        Tree(
          f.value(fa.value)
        , Identity(f.children.value match {
            case LazyList.Nil() =>
              /* Without `Tree.append`, a long `sequence` of trees that have no children needs less stack. */
              fa.children.value.map(fal => ap(fal)(f))
            case fls =>
              Tree.append(fls.map(fl => ap(fa)(fl)), () => fa.children.value.map(fal => ap(fal)(f)))
          })
        )
    }
}

object Tree extends TreeImplicits2 {

  implicit val TreeMonad: Monad[Tree] =
    new Monad[Tree] {
      override def map[A, B](fa: Tree[A])(f: A => B): Tree[B] =
        fa.map(f)
      override def point[A](a: => A): Tree[A] =
        TreeApplicative.point(a)
      override def ap[A, B](fa: => Tree[A])(f: => Tree[A => B]): Tree[B] =
        TreeApplicative.ap(fa)(f)
      override def bind[A, B](fa: Tree[A])(f: A => Tree[B]): Tree[B] = {
        val y = f(fa.value)
        Tree(
          y.value, fa.children.map {
            case LazyList.Nil() =>
              /* As in `ap`, a long chain of `flatMap` calls on trees that have no children needs less stack. */
              y.children.value
            case x =>
              Tree.append(x.map(_.flatMap(f)), () => y.children.value)
          }
        )
      }
    }

  /**
   * `xs`, then `ys`. Unlike `LazyList.++`, it reads `ys` only after all of
   * `xs`.
   *
   * `bind` and `ap` use it to put the outer shrinks before the inner shrinks.
   * Reading the inner shrinks can run code of the user: `filter` runs its
   * predicate to find the first shrink that passes. So a predicate that throws
   * on an inner shrink must not stop the shrinker before it tries the outer
   * shrinks.
   */
  private[core] def append[A](xs: LazyList[A], ys: () => LazyList[A]): LazyList[A] =
    xs match {
      case LazyList.Nil() =>
        ys()
      case LazyList.Cons(h, t) =>
        LazyList.Cons(h, () => append(t(), ys))
    }

  /** Stack-safe `sequence` with `TreeApplicative`. */
  def zipAll[A](ts: Vector[Tree[A]]): Tree[List[A]] =
    Tree(ts.iterator.map(_.value).toList, Identity(zipAllChildren(ts, 0, zipAll[A])))

  /**
   * The largest number of elements for which [[zipAllWithRemovals]] shrinks
   * the elements before it removes elements.
   *
   * It is a rule of thumb. For lists of integers, larger values usually ran
   * the property more often, and with 50 some long filtered lists reached the
   * default limit of 1000 shrinks. A larger value does not replace the joint
   * shrinks: 20 equal elements in a list of up to 300 elements still stopped
   * at large values with 30.
   */
  private val MaxLengthForElementsFirst: Int =
    10

  /**
   * Like [[zipAll]], but the children also include the lists with elements
   * removed, in the order of `Shrink.list`, and the lists in which all the
   * elements shrink together. `Gen.list` uses it.
   *
   * A removal removes the trees of the elements, and the trees that stay give
   * the children of the new list. So the elements of a list can still shrink
   * after a removal (issue #374). `interleave` of Haskell Hedgehog does the
   * same, but it always puts the removals first, and it has no joint shrinks.
   *
   * Here, the order depends on the number of elements, because each fixed
   * order is bad for some lists:
   *
   *  - More than [[MaxLengthForElementsFirst]] elements: the removals come
   *    first. If the element shrinks came first, a long list could use all the
   *    shrinks of the shrink limit before the first removal.
   *  - Fewer elements: the element shrinks come first. If the removals came
   *    first, a property that fails for some equal elements would lose the
   *    spare elements, which let the equal ones shrink one at a time.
   *  - After an element shrink or a joint shrink, for each length: the element
   *    shrinks come first. If the removals came first, the shrinker would try
   *    all of them again after each element shrink. That is slow when the
   *    smallest list is long.
   *
   * The joint shrinks always come last. They help when no element can shrink
   * without the others, for example when the property needs equal elements and
   * the list has no spare ones.
   *
   * Each part of the children is computed only after the shrinker has read all
   * of the parts before it.
   */
  private[hedgehog] def zipAllWithRemovals[A](ts: Vector[Tree[A]]): Tree[List[A]] =
    if (ts.length > MaxLengthForElementsFirst)
      Tree(
        ts.iterator.map(_.value).toList
      , Identity(append(removals(ts), () => append(elementShrinks(ts), () => jointShrinks(ts))))
      )
    else
      zipAllElementsFirst(ts)

  private def zipAllElementsFirst[A](ts: Vector[Tree[A]]): Tree[List[A]] =
    Tree(
      ts.iterator.map(_.value).toList
    , Identity(append(elementShrinks(ts), () => append(removals(ts), () => jointShrinks(ts))))
    )

  private def elementShrinks[A](ts: Vector[Tree[A]]): LazyList[Tree[List[A]]] =
    zipAllChildren(ts, 0, zipAllElementsFirst[A])

  private def removals[A](ts: Vector[Tree[A]]): LazyList[Tree[List[A]]] =
    Shrink.listLazy(ts.toList).map(kept => zipAllWithRemovals(kept.toVector))

  /**
   * All the elements take their first shrink together, then all take their
   * second shrink, and so on. An element that has no more shrinks keeps its
   * value.
   *
   * It stops when fewer than 2 elements have a shrink left, because the child
   * would then be the same as an element shrink. So there are never more joint
   * shrinks than shrinks of one element, and they need no other limit.
   */
  private def jointShrinks[A](ts: Vector[Tree[A]]): LazyList[Tree[List[A]]] = {
    def go(shrinks: Vector[LazyList[Tree[A]]]): LazyList[Tree[List[A]]] = {
      val canShrink = shrinks.iterator.filter {
        case LazyList.Cons(_, _) => true
        case LazyList.Nil() => false
      }
      if (canShrink.take(2).length < 2)
        LazyList.nil
      else
        LazyList.Cons(
          () => zipAllElementsFirst(ts.zip(shrinks).map {
            case (_, LazyList.Cons(h, _)) => h()
            case (t, LazyList.Nil()) => t
          })
        , () => go(shrinks.map {
            case LazyList.Cons(_, t) => t()
            case LazyList.Nil() => LazyList.nil[Tree[A]]
          })
        )
    }
    go(ts.map(_.children.value))
  }

  /**
   * The children that shrink one of the trees in `ts`, starting with the tree
   * at `from`. `zip` makes the tree of each child.
   */
  private def zipAllChildren[A](
      ts: Vector[Tree[A]]
    , from: Int
    , zip: Vector[Tree[A]] => Tree[List[A]]
    ): LazyList[Tree[List[A]]] = {
    @tailrec
    def loop(i: Int): LazyList[Tree[List[A]]] =
      if (i >= ts.length)
        LazyList.nil
      else
        ts(i).children.value match {
          case LazyList.Nil() =>
            loop(i + 1)
          case cs =>
            zipAllReplace(ts, i, cs, zip)
        }
    loop(from)
  }

  private def zipAllReplace[A](
      ts: Vector[Tree[A]]
    , i: Int
    , cs: LazyList[Tree[A]]
    , zip: Vector[Tree[A]] => Tree[List[A]]
    ): LazyList[Tree[List[A]]] =
    cs match {
      case LazyList.Nil() =>
        zipAllChildren(ts, i + 1, zip)
      case LazyList.Cons(h, t) =>
        LazyList.Cons(() => zip(ts.updated(i, h())), () => zipAllReplace(ts, i, t(), zip))
    }

  /**
   * What [[filterChildren]] does with a child of a tree.
   */
  private[hedgehog] sealed trait ChildFilter

  private[hedgehog] object ChildFilter {

    /** Keep the child, and filter its children with the same filter. */
    case object Keep extends ChildFilter

    /**
     * Replace the child with its own children that are kept. They come after
     * the kept siblings of the child. Its other children are removed with
     * their subtrees.
     */
    case object Replace extends ChildFilter

    /** Remove the child with its subtree. */
    case object Remove extends ChildFilter

    def keep: ChildFilter =
      Keep

    def replace: ChildFilter =
      Replace

    def remove: ChildFilter =
      Remove
  }

  /**
   * The largest number of children of the replaced children that
   * [[filterChildren]] keeps for one tree.
   *
   * Each rejected shrink of a list has about as many shrinks as the list. So
   * without a limit, the number of property runs could grow with the square of
   * the number of shrinks of the list (issue #380).
   *
   * Only the kept children count, because only they can run the property. When
   * the rejected children counted too, the search could stop before it reached
   * the shrinks that make a filtered list shorter, and the counterexample could
   * be about 30 times longer.
   *
   * It is a rule of thumb. With a lower limit, the property runs less often, but
   * the shrinking can stop at a larger counterexample. The replacements that
   * come first can use up the limit before the search reaches the shrinks that
   * make a list shorter. With 3000, a filter on both the length and the sum of a
   * list could stop at 69 elements instead of 12. For the filtered lists of
   * integers that were measured, 10000 ran the property up to about 3 times
   * more often than 3000, and the counterexamples had the same mean length as
   * without a limit.
   */
  private val MaxReplacements: Int =
    10000

  /**
   * Filters the descendants of `tree` with `f`. The root stays, so the caller
   * must check the root.
   *
   * `filter` uses it for the shrinks of a value that passes the predicate: a
   * shrink that passes is kept, a shrink that fails is replaced by its own
   * shrinks that pass, and a discarded shrink is removed. A shrink is never
   * replaced by shrinks that are more than one level below it. Haskell
   * Hedgehog searches all levels. Here, that can take exponential time,
   * because the integer shrink trees overlap (issue #371). For lists, a search
   * of all levels is too slow even when the integer shrink trees do not
   * overlap.
   *
   * For each tree, it keeps at most [[MaxReplacements]] children of the replaced
   * children, and removes the rest. The children of the tree itself do not
   * count, and the children of the replaced children that are not kept do not
   * count either.
   *
   * The kept children come first, in their order. After them come the kept
   * children of the replaced children, in the order of the replaced children.
   * The order matters for a list in `StateT` (`MonadGenOps.list`): a shrink
   * that removes elements has only more removals as shrinks, so its elements
   * cannot shrink any more (issue #378). When an element shrink fails, the
   * removals below it must not come before the other element shrinks, or the
   * shrinking stops at a list with large elements.
   *
   * The children stay lazy: `f` runs on the children of a tree, and on the
   * children of its replaced children, only when the shrinker reads the
   * filtered children of that tree. It runs on the children of the replaced
   * children only after it ran on all the children of the tree. Reading the
   * filtered children once runs `f` at most once on each of them. It computes
   * each kept child once, but a replaced child twice: once for `f`, and once
   * for its children. So the `map` and `flatMap` functions of the user run
   * again for a replaced child.
   */
  private[hedgehog] def filterChildren[A](tree: Tree[A])(f: A => ChildFilter): Tree[A] =
    Tree(tree.value, tree.children.map(filterForest(_, List.empty, f)))

  /**
   * Gives the kept trees of `trees`, then the kept children of the replaced
   * trees.
   *
   * `replaced` has the replaced trees before `trees`, the last one first. It
   * has the functions that compute them, not the trees. A tree of a long list
   * is large, and the shrinker can read many kept trees before it needs the
   * replaced ones, so keeping the trees could use up the memory. This does not
   * help when `trees` come from another `filterChildren`, because the function
   * of a kept tree holds the tree that was computed for the filter.
   *
   * The loop skips the trees that it replaces or removes without a stack frame
   * for each of them, so many such trees in a row do not overflow the stack.
   */
  private def filterForest[A](
      trees: LazyList[Tree[A]]
    , replaced: List[() => Tree[A]]
    , f: A => ChildFilter
    ): LazyList[Tree[A]] = {
    @tailrec
    def loop(current: LazyList[Tree[A]], replacedTrees: List[() => Tree[A]]): LazyList[Tree[A]] =
      current match {
        case LazyList.Nil() =>
          keptChildren(LazyList.nil, replacedTrees.reverse, MaxReplacements, f)
        case LazyList.Cons(h, t) =>
          val tree = h()
          f(tree.value) match {
            case ChildFilter.Keep =>
              LazyList.Cons(() => filterChildren(tree)(f), () => filterForest(t(), replacedTrees, f))
            case ChildFilter.Replace =>
              loop(t(), h :: replacedTrees)
            case ChildFilter.Remove =>
              loop(t(), replacedTrees)
          }
      }
    loop(trees, replaced)
  }

  /**
   * Gives the kept trees of `trees`, then the kept children of each tree in
   * `replaced`. `trees` are children of a replaced tree, so they are not
   * replaced again: a tree that is not kept is removed. The loop is stack safe
   * like the loop in `filterForest`.
   *
   * It keeps at most `limit` trees. The trees that are not kept do not count, so
   * it can run `f` on more than `limit` trees. It does not compute the trees
   * after the last one that it keeps for the limit.
   */
  private def keptChildren[A](
      trees: LazyList[Tree[A]]
    , replaced: List[() => Tree[A]]
    , limit: Int
    , f: A => ChildFilter
    ): LazyList[Tree[A]] = {
    @tailrec
    def loop(current: LazyList[Tree[A]], rest: List[() => Tree[A]], left: Int): LazyList[Tree[A]] =
      if (left <= 0)
        LazyList.nil
      else
        current match {
          case LazyList.Nil() =>
            rest match {
              case next :: others =>
                loop(next().children.value, others, left)
              case Nil =>
                LazyList.nil
            }
          case LazyList.Cons(h, t) =>
            val tree = h()
            f(tree.value) match {
              case ChildFilter.Keep =>
                LazyList.Cons(() => filterChildren(tree)(f), () => keptChildren(t(), rest, left - 1, f))
              case ChildFilter.Replace | ChildFilter.Remove =>
                loop(t(), rest, left)
            }
        }
    loop(trees, replaced, limit)
  }

  def unfoldTree[A, B](f: B => A, g: B => List[B], x: B): Tree[A] =
    Tree(f(x), Identity(unfoldForest(f, g, x)))

  def unfoldForest[A, B](f: B => A, g: B => List[B], x: B): LazyList[Tree[A]] =
    LazyList.fromList(g(x).map(y => unfoldTree(f, g, y)))

  private def unfoldForestLazy[A](g: A => LazyList[A], x: A): LazyList[Tree[A]] =
    g(x).map(y => Tree(y, Identity(unfoldForestLazy(g, y))))
}

