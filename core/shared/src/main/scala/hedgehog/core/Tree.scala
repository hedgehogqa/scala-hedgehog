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
        , Identity(
             f.children.value.map(fl => ap(fa)(fl))
          ++ fa.children.value.map(fal => ap(fal)(f))
          )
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
          y.value, fa.children.flatMap(x => y.children.map(ys => x.map(_.flatMap(f)) ++ ys))
        )
      }
    }

  /** Stack-safe `sequence` with `TreeApplicative`. */
  def zipAll[A](ts: Vector[Tree[A]]): Tree[List[A]] =
    Tree(ts.iterator.map(_.value).toList, Identity(zipAllChildren(ts, 0)))

  private def zipAllChildren[A](ts: Vector[Tree[A]], from: Int): LazyList[Tree[List[A]]] = {
    @tailrec
    def loop(i: Int): LazyList[Tree[List[A]]] =
      if (i >= ts.length)
        LazyList.nil
      else
        ts(i).children.value match {
          case LazyList.Nil() =>
            loop(i + 1)
          case cs =>
            zipAllReplace(ts, i, cs)
        }
    loop(from)
  }

  private def zipAllReplace[A](ts: Vector[Tree[A]], i: Int, cs: LazyList[Tree[A]]): LazyList[Tree[List[A]]] =
    cs match {
      case LazyList.Nil() =>
        zipAllChildren(ts, i + 1)
      case LazyList.Cons(h, t) =>
        LazyList.Cons(() => zipAll(ts.updated(i, h())), () => zipAllReplace(ts, i, t()))
    }

  /**
   * What [[filterChildren]] does with a child of a tree.
   */
  private[hedgehog] sealed trait ChildFilter

  private[hedgehog] object ChildFilter {

    /** Keep the child, and filter its children with the same filter. */
    case object Keep extends ChildFilter

    /**
     * Replace the child with its own children that are kept. Its other
     * children are removed with their subtrees.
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
   * The children stay lazy: `f` runs on a child only when the shrinker reads
   * the children of its parent.
   */
  private[hedgehog] def filterChildren[A](tree: Tree[A])(f: A => ChildFilter): Tree[A] =
    Tree(tree.value, tree.children.map(filterForest(_, Option.empty, f)))

  /**
   * Filters `trees`, then the forest in `after`, if there is one.
   *
   * `after` is set while the loop is in the children of a replaced tree. It
   * holds the siblings after that tree. In the children of a replaced tree,
   * only the trees that are kept stay. The loop skips the trees that it
   * replaces or removes without a stack frame for each of them, so many such
   * trees in a row do not overflow the stack.
   */
  private def filterForest[A](
      trees: LazyList[Tree[A]]
    , after: Option[() => LazyList[Tree[A]]]
    , f: A => ChildFilter
    ): LazyList[Tree[A]] = {
    @tailrec
    def loop(current: LazyList[Tree[A]], rest: Option[() => LazyList[Tree[A]]]): LazyList[Tree[A]] =
      current match {
        case LazyList.Nil() =>
          rest match {
            case Some(siblings) =>
              loop(siblings(), Option.empty)
            case None =>
              LazyList.nil
          }
        case LazyList.Cons(h, t) =>
          val tree = h()
          f(tree.value) match {
            case ChildFilter.Keep =>
              LazyList.Cons(() => filterChildren(tree)(f), () => filterForest(t(), rest, f))
            case ChildFilter.Replace =>
              rest match {
                case Some(_) =>
                  /* `tree` is a child of a replaced tree, so it is not replaced again. */
                  loop(t(), rest)
                case None =>
                  loop(tree.children.value, Some(t))
              }
            case ChildFilter.Remove =>
              loop(t(), rest)
          }
      }
    loop(trees, after)
  }

  def unfoldTree[A, B](f: B => A, g: B => List[B], x: B): Tree[A] =
    Tree(f(x), Identity(unfoldForest(f, g, x)))

  def unfoldForest[A, B](f: B => A, g: B => List[B], x: B): LazyList[Tree[A]] =
    LazyList.fromList(g(x).map(y => unfoldTree(f, g, y)))

  private def unfoldForestLazy[A](g: A => LazyList[A], x: A): LazyList[Tree[A]] =
    g(x).map(y => Tree(y, Identity(unfoldForestLazy(g, y))))
}

