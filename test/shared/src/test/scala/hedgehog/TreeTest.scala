package hedgehog

import hedgehog.core._
import hedgehog.predef.LazyList
import hedgehog.runner._

import scala.annotation.tailrec

object TreeTest extends Properties {

  def tests: List[Test] =
    List(
      example("applicative", testApplicative)
    , example("monad", testMonad)
    , example("zipAll", testZipAll)
    , property("zipAll matches sequence", testZipAllMatchesSequence)
    , example("zipAll is stack safe", testZipAllStackSafe)
    , example("zipAllWithRemovals shrinks the elements also after a removal", testZipAllWithRemovals)
    , property("zipAllWithRemovals matches a strict reference", testZipAllWithRemovalsMatchesReference)
    , property("zipAllWithRemovals removes elements first when there are more than 10", testZipAllWithRemovalsLongMatchesReference)
    , example("zipAllWithRemovals does not read the elements of a long list before the removals", testZipAllWithRemovalsLongIsLazy)
    , example("zipAllWithRemovals does not read an element or remove elements before it is needed", testZipAllWithRemovalsIsLazy)
    , example("zipAllWithRemovals does not read the children for the joint shrinks before the other shrinks", testZipAllWithRemovalsJointIsLazy)
    , example("zipAllWithRemovals shrinks the elements first after a joint shrink", testZipAllWithRemovalsAfterJointShrink)
    , example("zipAllWithRemovals is stack safe for many removals", testZipAllWithRemovalsStackSafe)
    , example("zipAllWithRemovals is stack safe for many elements without shrinks", testZipAllWithRemovalsElementsStackSafe)
    , example("zipAllWithRemovals is stack safe for the joint shrink of many elements", testZipAllWithRemovalsJointStackSafe)
    , example("filterChildren keeps, replaces and removes children by the filter", testFilterChildren)
    , example("filterChildren keeps the root when the root does not pass", testFilterChildrenKeepsRoot)
    , example("filterChildren does not read the children before they are needed", testFilterChildrenIsLazy)
    , example("filterChildren does not read below a removed child or the children of a replaced child", testFilterChildrenDoesNotReadRemoved)
    , example("filterChildren does not read the next siblings or the children of a kept child", testFilterChildrenKeepIsLazy)
    , example("filterChildren does not read a replaced child before the kept children, or its next siblings", testFilterChildrenReplaceIsLazy)
    , example("filterChildren runs the filter once on each child", testFilterChildrenRunsFilterOnce)
    , example("filterChildren computes each kept child once and a replaced child twice", testFilterChildrenComputations)
    , property("filterChildren matches a strict reference", testFilterChildrenMatchesReference)
    , example("filterChildren keeps at most 10000 children of the replaced children", testFilterChildrenSearchLimit)
    , example("filterChildren does not count the rejected children for the search limit", testFilterChildrenSearchLimitSkipsRejected)
    , example("filterChildren does not compute the children after the search limit", testFilterChildrenSearchLimitIsLazy)
    , example("filterChildren is stack safe for many replaced and removed children", testFilterChildrenStackSafe)
    )

  def testApplicative: Result = {
    TTree.fromTree(100, 100, forTupled(
      TTree(1, List(TTree(2, List()))).toTree
    , TTree(3, List(TTree(4, List()))).toTree
    )) ==== TTree((1, 3), List(
        TTree((2, 3), List(TTree((2, 4), List())))
      , TTree((1, 4), List(TTree((2, 4), List())))
      ))
  }

  def testMonad: Result = {
    TTree.fromTree(100, 100, for {
       a <- TTree(1, List(TTree(2, List()))).toTree
       b <- TTree(3, List(TTree(4, List()))).toTree
    } yield (a, b)
    ) ==== TTree((1, 3), List(
        TTree((2, 3), List(TTree((2, 4), List())))
      , TTree((1, 4), List()))
      )
   }

  def testZipAll: Result = {
    TTree.fromTree(100, 100, Tree.zipAll(Vector(
      TTree(1, List(TTree(2, List()))).toTree
    , TTree(3, List(TTree(4, List()))).toTree
    ))) ==== TTree(List(1, 3), List(
        TTree(List(2, 3), List(TTree(List(2, 4), List())))
      , TTree(List(1, 4), List(TTree(List(2, 4), List())))
      ))
  }

  def genTTree(depth: Int): Gen[TTree[Int]] =
    for {
      v <- Gen.int(Range.linear(0, 100))
      cs <-
        if (depth <= 0)
          Gen.constant(List.empty[TTree[Int]])
        else
          genTTree(depth - 1).list(Range.linear(0, 2))
    } yield TTree(v, cs)

  def testZipAllMatchesSequence: Property =
    for {
      ts <- genTTree(2).list(Range.linear(0, 3)).forAll
    } yield {
      val trees = ts.map(_.toTree)
      TTree.fromTree(100, 100, Tree.zipAll(trees.toVector)) ====
        TTree.fromTree(100, 100, predef.sequence(trees))
    }

  def testZipAllStackSafe: Result = {
    val n = 100000
    val t = Tree.zipAll(Vector.fill(n)(TTree(1, List(TTree(0, List()))).toTree))
    // Follow the first child down; only one child is forced per level.
    @tailrec
    def firstChild[A](t: Tree[A], depth: Int): Tree[A] =
      if (depth <= 0)
        t
      else
        t.children.value match {
          case LazyList.Nil() => t
          case LazyList.Cons(h, _) => firstChild(h(), depth - 1)
        }
    firstChild(t, 10).value.sum ==== n - 10
  }

  /** 1 shrinks to 2, and 3 shrinks to 4. */
  def testZipAllWithRemovals: Result = {
    def node(values: Int*)(children: TTree[List[Int]]*): TTree[List[Int]] =
      TTree(values.toList, children.toList)
    val empty = node()()
    val two = node(2)(empty)
    val four = node(4)(empty)
    val twoFour = node(2, 4)(empty, four, two)
    TTree.fromTree(100, 100, Tree.zipAllWithRemovals(Vector(
      TTree(1, List(TTree(2, List()))).toTree
    , TTree(3, List(TTree(4, List()))).toTree
    ))) ==== node(1, 3)(
        node(2, 3)(twoFour, empty, node(3)(four, empty), two)
      , node(1, 4)(twoFour, empty, four, node(1)(two, empty))
      , empty
      , node(3)(four, empty)
      , node(1)(two, empty)
      , twoFour
      )
  }

  /**
   * The strict definition of `zipAllWithRemovals`, down to `depth` levels. A
   * list with more than 10 elements removes elements first.
   */
  def zipAllWithRemovalsReference[A](depth: Int, ts: List[TTree[A]]): TTree[List[A]] =
    zipAllReference(depth, ts, removalsFirst = ts.length > 10)

  /**
   * After an element shrink or a joint shrink, the element shrinks come first
   * for each length. The joint shrinks always come last.
   */
  def zipAllReference[A](depth: Int, ts: List[TTree[A]], removalsFirst: Boolean): TTree[List[A]] =
    TTree(
      ts.map(_.value)
    , if (depth <= 0)
        List()
      else {
        val elementShrinks = ts.zipWithIndex
          .flatMap { case (t, i) => t.children.map(ts.updated(i, _)) }
          .map(zipAllReference(depth - 1, _, removalsFirst = false))
        val removals = Shrink.list(ts).map(zipAllWithRemovalsReference(depth - 1, _))
        val jointShrinks = List.range(0, ts.map(_.children.length).foldLeft(0)(math.max(_, _)))
          .filter(i => ts.count(_.children.length > i) >= 2)
          .map(i => ts.map(t => t.children.lift(i).getOrElse(t)))
          .map(zipAllReference(depth - 1, _, removalsFirst = false))
        (if (removalsFirst) removals ++ elementShrinks else elementShrinks ++ removals) ++ jointShrinks
      }
    )

  def testZipAllWithRemovalsMatchesReference: Property =
    for {
      ts <- genTTree(2).list(Range.linear(0, 4)).forAll
    } yield
      TTree.fromTree(3, Int.MaxValue, Tree.zipAllWithRemovals(ts.map(_.toTree).toVector)) ====
        zipAllWithRemovalsReference(3, ts)

  /** The lengths are on both sides of the limit of 10 elements. */
  def testZipAllWithRemovalsLongMatchesReference: Property =
    for {
      ts <- genTTree(1).list(Range.constant(9, 13)).forAll
    } yield
      TTree.fromTree(2, Int.MaxValue, Tree.zipAllWithRemovals(ts.map(_.toTree).toVector)) ====
        zipAllWithRemovalsReference(2, ts)

  /** The elements throw when their children are read, and the removals come before them. */
  def testZipAllWithRemovalsLongIsLazy: Result = {
    val removals = Shrink.list(List.range(0, 11))
    Tree.zipAllWithRemovals(Vector.tabulate(11)(unreadable(_))).children.value match {
      case LazyList.Cons(h, _) =>
        Result.all(List(
          h().value ==== List()
        , Tree.zipAllWithRemovals(Vector.tabulate(11)(leaf(_))).children.value.toList(Int.MaxValue).map(_.value) ==== removals
        ))
      case LazyList.Nil() =>
        Result.failure.log("no children")
    }
  }

  /**
   * Reading the first shrink must not read the children of the next element.
   * Reading the element shrinks must not read the children of the elements
   * that shrank, and reading the removals must not read any children.
   */
  def testZipAllWithRemovalsIsLazy: Result = {
    val shrinksOnce = Tree(1, predef.Identity(LazyList(unreadable(0))))
    def values(length: Int, ts: Tree[Int]*): List[List[Int]] =
      Tree.zipAllWithRemovals(ts.toVector).children.value.toList(length).map(_.value)
    Result.all(List(
      Tree.zipAllWithRemovals(Vector(unreadable(1))).value ==== List(1)
    , (Tree.zipAllWithRemovals(Vector(shrinksOnce, unreadable(5))).children.value match {
        case LazyList.Cons(h, _) =>
          h().value ==== List(0, 5)
        case LazyList.Nil() =>
          Result.failure.log("no children")
      })
    , values(10, shrinksOnce, leaf(5)) ==== List(List(0, 5), List(), List(5), List(1))
    ))
  }

  /**
   * 2 elements have 2 element shrinks and 3 removals. Reading these 5 shrinks
   * reads the children of each element once. Only the step to the next shrink
   * reads them again, for the joint shrinks.
   */
  def testZipAllWithRemovalsJointIsLazy: Result = {
    val reads = scala.collection.mutable.ListBuffer.empty[Int]
    def recorded(n: Int): Tree[Int] =
      Tree(n, predef.Identity {
        reads += n
        LazyList(leaf(0))
      })
    @tailrec
    def readShrinks(ts: LazyList[Tree[List[Int]]], n: Int, acc: List[List[Int]]): (List[List[Int]], () => LazyList[Tree[List[Int]]]) =
      ts match {
        case LazyList.Cons(h, t) =>
          val values = h().value :: acc
          if (n <= 1) (values.reverse, t) else readShrinks(t(), n - 1, values)
        case LazyList.Nil() =>
          (acc.reverse, () => ts)
      }
    val (shrinks, next) = readShrinks(Tree.zipAllWithRemovals(Vector(recorded(1), recorded(2))).children.value, 5, List())
    val readsBefore = reads.toList
    val joint = next().toList(10).map(_.value)
    Result.all(List(
      shrinks ==== List(List(0, 2), List(1, 0), List(), List(2), List(1))
    , readsBefore ==== List(1, 2)
    , joint ==== List(List(0, 0))
    , reads.toList ==== List(1, 2, 1, 2)
    ))
  }

  /** The last tree of `ts`. It computes only that one. */
  @tailrec
  def lastTree[A](ts: LazyList[Tree[A]], acc: Option[() => Tree[A]]): Option[Tree[A]] =
    ts match {
      case LazyList.Nil() =>
        acc.map(_())
      case LazyList.Cons(h, t) =>
        lastTree(t(), Some(h))
    }

  /** 11 elements remove elements first, but not after the joint shrink from 2 to 1. */
  def testZipAllWithRemovalsAfterJointShrink: Result = {
    val element = TTree(2, List(TTree(1, List(TTree(0, List()))))).toTree
    val joint = lastTree(Tree.zipAllWithRemovals(Vector.fill(11)(element)).children.value, None)
    Result.all(List(
      joint.map(_.value) ==== Some(List.fill(11)(1))
    , joint.map(_.children.value.toList(1).map(_.value)) ==== Some(List(0 :: List.fill(10)(1)))
    ))
  }

  /**
   * Many elements without shrinks come after the only element that has one.
   * The removals come first and there is no joint shrink, so the last child is
   * the element shrink. Its own children start with the search for an element
   * shrink in all the elements.
   */
  def testZipAllWithRemovalsElementsStackSafe: Result = {
    val n = 100000
    val root = Tree.zipAllWithRemovals(Tree(1, predef.Identity(LazyList(leaf(0)))) +: Vector.fill(n - 1)(leaf(0)))
    lastTree(root.children.value, None).map(_.children.value.toList(2).map(_.value.length)) ==== Some(List(0, n / 2))
  }

  /** The last child is the joint shrink, which shrinks each element from 1 to 0. */
  def testZipAllWithRemovalsJointStackSafe: Result = {
    val n = 100000
    val root = Tree.zipAllWithRemovals(Vector.fill(n)(Tree(1, predef.Identity(LazyList(leaf(0))))))
    lastTree(root.children.value, None).map(t => (t.value.length, t.value.sum)) ==== Some((n, 0))
  }

  /**
   * Removes the first half of a long list 5 times. The list always has more
   * than 10 elements, so the removals come first at each step.
   */
  def testZipAllWithRemovalsStackSafe: Result = {
    val n = 100000
    @tailrec
    def lastChild(t: Tree[List[Int]], steps: Int): Tree[List[Int]] =
      if (steps <= 0)
        t
      else
        t.children.value match {
          case LazyList.Nil() =>
            t
          case LazyList.Cons(_, tail) =>
            tail() match {
              case LazyList.Nil() =>
                t
              case LazyList.Cons(h, _) =>
                lastChild(h(), steps - 1)
            }
        }
    /* The second child removes the first half of the list. */
    lastChild(Tree.zipAllWithRemovals(Vector.fill(n)(leaf(0))), 5).value.length ==== n / 32
  }

  /**
   * The filter for the `filterChildren` tests: an even number is kept, an odd
   * number is replaced by its children, and a negative number is removed.
   */
  def evenFilter(n: Int): Tree.ChildFilter =
    if (n < 0)
      Tree.ChildFilter.remove
    else if (n % 2 == 0)
      Tree.ChildFilter.keep
    else
      Tree.ChildFilter.replace

  def leaf(n: Int): Tree[Int] =
    Tree(n, predef.Identity(LazyList.nil[Tree[Int]]))

  /**
   * All the children of `tree`. It reads them in a loop, because
   * `LazyList.toList` uses a stack frame for each child, and 10,000 children
   * overflow the stack on Scala.js.
   */
  def allChildren[A](tree: Tree[A]): List[Tree[A]] = {
    @tailrec
    def loop(current: LazyList[Tree[A]], read: List[Tree[A]]): List[Tree[A]] =
      current match {
        case LazyList.Nil() =>
          read.reverse
        case LazyList.Cons(h, t) =>
          loop(t(), h() :: read)
      }
    loop(tree.children.value, List.empty)
  }

  /** A tree whose children throw when they are read. */
  def unreadable(n: Int): Tree[Int] =
    Tree(n, predef.Identity[LazyList[Tree[Int]]](throw new IllegalStateException(s"the children of $n were read")))

  /**
   * The kept children 4 and 6 come first, then the children of the replaced
   * children 3 and 5.
   *
   * - 3 is replaced by its children that are kept: 2. 1 is removed.
   * - 2 keeps 0, and its child 5 is replaced by 4.
   * - 5 is replaced by its children that are kept: 12. 7 is not kept, so it is
   *   removed with 8.
   * - -2 is removed with its child 6.
   * - 6 is kept. Its child 9 is replaced by 8, and the child 1 of 8 is
   *   replaced by nothing.
   */
  def testFilterChildren: Result = {
    val tree = TTree(10, List(
        TTree(3, List(TTree(1, List()), TTree(2, List(TTree(0, List()), TTree(5, List(TTree(4, List())))))))
      , TTree(4, List())
      , TTree(5, List(TTree(7, List(TTree(8, List()))), TTree(12, List())))
      , TTree(-2, List(TTree(6, List())))
      , TTree(6, List(TTree(9, List(TTree(8, List(TTree(1, List())))))))
      ))
    TTree.fromTree(100, 100, Tree.filterChildren(tree.toTree)(evenFilter)) ==== TTree(10, List(
        TTree(4, List())
      , TTree(6, List(TTree(8, List())))
      , TTree(2, List(TTree(0, List()), TTree(4, List())))
      , TTree(12, List())
      ))
  }

  /** `filterChildren` filters only the children. The caller checks the root. */
  def testFilterChildrenKeepsRoot: Result = {
    val tree = TTree(1, List(TTree(3, List()), TTree(2, List())))
    TTree.fromTree(100, 100, Tree.filterChildren(tree.toTree)(evenFilter)) ====
      TTree(1, List(TTree(2, List())))
  }

  /**
   * The shrinker reads the children of a tree only when it shrinks that tree,
   * so `filterChildren` must not read them before.
   */
  def testFilterChildrenIsLazy: Result =
    Tree.filterChildren(unreadable(2))(evenFilter).value ==== 2

  /**
   * A removed child is removed with its subtree, and a child of a replaced
   * child is never replaced, so `filterChildren` does not read the children
   * of either.
   */
  def testFilterChildrenDoesNotReadRemoved: Result = {
    val tree = Tree(0, predef.Identity(LazyList(
        unreadable(-1)
      , Tree(1, predef.Identity(LazyList(unreadable(3), unreadable(-2), leaf(2))))
      )))
    TTree.fromTree(100, 100, Tree.filterChildren(tree)(evenFilter)) ==== TTree(0, List(TTree(2, List())))
  }

  /**
   * The shrinker reads the first shrink before it reads the next ones, and
   * reads the shrinks of a shrink only when that shrink fails too. So reading
   * the first kept child must not read its next siblings or its children.
   */
  def testFilterChildrenKeepIsLazy: Result = {
    val tree = Tree(0, predef.Identity[LazyList[Tree[Int]]](
      LazyList.Cons(() => unreadable(2), () => throw new IllegalStateException("the next siblings of 2 were read"))
    ))
    Tree.filterChildren(tree)(evenFilter).children.value match {
      case LazyList.Cons(h, _) =>
        h().value ==== 2
      case LazyList.Nil() =>
        Result.failure.log("no children")
    }
  }

  /**
   * The children of a replaced child come after the kept children. So reading
   * the kept child 2 must not read the children of the replaced child 1 before
   * it, or the siblings after 2. Reading the first kept child of a replaced
   * child must not read the next siblings of that child, or the children of
   * the next replaced child.
   */
  def testFilterChildrenReplaceIsLazy: Result = {
    def firstChild(children: LazyList[Tree[Int]]): Option[Int] =
      Tree.filterChildren(Tree(0, predef.Identity(children)))(evenFilter).children.value match {
        case LazyList.Cons(h, _) =>
          Some(h().value)
        case LazyList.Nil() =>
          None
      }
    def thenUnreadable(child: Tree[Int]): LazyList[Tree[Int]] =
      LazyList.Cons(() => child, () => throw new IllegalStateException(s"the next siblings of ${child.value} were read"))
    Result.all(List(
      firstChild(LazyList.Cons(() => unreadable(1), () => thenUnreadable(unreadable(2)))) ==== Some(2)
    , firstChild(LazyList(Tree(1, predef.Identity(thenUnreadable(unreadable(2)))), unreadable(3))) ==== Some(2)
    ))
  }

  /**
   * The predicate of a user can be slow, so one pass over the children must
   * not run the filter on a child again to find the replaced children.
   */
  def testFilterChildrenRunsFilterOnce: Result = {
    val filtered = scala.collection.mutable.ListBuffer.empty[Int]
    val tree = Tree(0, predef.Identity(LazyList(
        Tree(1, predef.Identity(LazyList(leaf(2), leaf(3))))
      , leaf(4)
      , leaf(-1)
      , Tree(5, predef.Identity(LazyList(leaf(6))))
      )))
    val children = Tree.filterChildren(tree) { n =>
      filtered += n
      evenFilter(n)
    }.children.value.toList(10).map(_.value)
    Result.all(List(
      children ==== List(4, 2, 6)
    , filtered.toList ==== List(1, 4, -1, 5, 2, 3, 6)
    ))
  }

  /**
   * Computing a child runs the `map` and `flatMap` functions of the user, so
   * `filterChildren` must compute a kept child only once. 2, 4 and 6 are kept,
   * and 6 comes from the replaced child 1. The replaced child is computed a
   * second time when its children are read, because `filterChildren` must not
   * keep its tree in memory until then.
   */
  def testFilterChildrenComputations: Result = {
    val computed = scala.collection.mutable.ListBuffer.empty[Int]
    val tree = Tree(0, predef.Identity(LazyList(
        leaf(2)
      , Tree(1, predef.Identity(LazyList(leaf(3), leaf(6))))
      , leaf(4)
      ))).map { n =>
        computed += n
        n
      }
    computed.clear()
    val children = Tree.filterChildren(tree)(evenFilter).children.value.toList(10).map(_.value)
    Result.all(List(
      children ==== List(2, 4, 6)
    , computed.toList ==== List(2, 1, 4, 1, 3, 6)
    ))
  }

  /**
   * The strict definition of `filterChildren`: the kept children, then the
   * kept children of the replaced children.
   */
  def filterChildrenReference[A](tree: TTree[A])(f: A => Tree.ChildFilter): TTree[A] = {
    def kept(t: TTree[A]): List[TTree[A]] =
      f(t.value) match {
        case Tree.ChildFilter.Keep =>
          List(filterChildrenReference(t)(f))
        case Tree.ChildFilter.Replace | Tree.ChildFilter.Remove =>
          List()
      }
    val replaced = tree.children.filter(child => f(child.value) == Tree.ChildFilter.Replace)
    TTree(tree.value, tree.children.flatMap(kept) ++ replaced.flatMap(_.children.flatMap(kept)))
  }

  /** Like `genTTree`, but with negative values too, so that some children are removed. */
  def genFilterTTree(depth: Int): Gen[TTree[Int]] =
    for {
      v <- Gen.int(Range.linear(-20, 100))
      cs <-
        if (depth <= 0)
          Gen.constant(List.empty[TTree[Int]])
        else
          genFilterTTree(depth - 1).list(Range.linear(0, 3))
    } yield TTree(v, cs)

  def testFilterChildrenMatchesReference: Property =
    for {
      tree <- genFilterTTree(4).forAll
    } yield
      TTree.fromTree(100, 100, Tree.filterChildren(tree.toTree)(evenFilter)) ====
        filterChildrenReference(tree)(evenFilter)

  /**
   * The limit counts the kept children of all the replaced children together.
   * 6 is number 9,999, 8 is number 10,000, and 10 comes after the limit. The
   * direct children do not count, so the kept child 4 does not change the
   * result. The search below the kept child 8 starts to count again, so it
   * finds 12.
   */
  def testFilterChildrenSearchLimit: Result = {
    val eight = Tree(8, predef.Identity(LazyList(Tree(1, predef.Identity(LazyList(leaf(12)))))))
    val children = LazyList(
      Tree(1, predef.Identity(LazyList.fromList(List.fill(1000)(leaf(2)))))
    , Tree(1, predef.Identity(LazyList.fromList(List.fill(8998)(leaf(2))) ++ LazyList(leaf(6))))
    , Tree(1, predef.Identity(LazyList(eight, leaf(10))))
    , leaf(4)
    )
    val kept = allChildren(Tree.filterChildren(Tree(0, predef.Identity(children)))(evenFilter))
      .map(TTree.fromTree(1, 10, _))
    Result.all(List(
      kept.length ==== 10001
    , kept.take(2) ==== List(TTree(4, List()), TTree(2, List()))
    , kept.takeRight(2) ==== List(TTree(6, List()), TTree(8, List(TTree(12, List()))))
    ))
  }

  /**
   * The rejected children never run the property, so they do not count for the
   * limit. When they counted, a filtered list with many rejected shrinks could
   * stop at a list that was about 30 times longer. Here, 12,000 children
   * that fail the filter or 12,000 discarded children come before 6.
   */
  def testFilterChildrenSearchLimitSkipsRejected: Result = {
    def check(name: String, rejected: Int): Result = {
      val searched = LazyList.fromList(List.fill(12000)(leaf(rejected))) ++ LazyList(leaf(6))
      val tree = Tree(0, predef.Identity(LazyList(Tree(1, predef.Identity(searched)))))
      (TTree.fromTree(1, 10, Tree.filterChildren(tree)(evenFilter)) ==== TTree(0, List(TTree(6, List()))))
        .log(name)
    }
    Result.all(List(
      check("children that fail the filter", 3)
    , check("discarded children", -1)
    ))
  }

  /** The child after the limit throws when it is computed. */
  def testFilterChildrenSearchLimitIsLazy: Result = {
    val searched = LazyList.fromList(List.fill(10000)(leaf(2))) ++
      LazyList.cons[Tree[Int]](throw new IllegalStateException("a child after the limit was computed"), LazyList.nil)
    val tree = Tree(0, predef.Identity(LazyList(Tree(1, predef.Identity(searched)))))
    allChildren(Tree.filterChildren(tree)(evenFilter)).length ==== 10000
  }

  /**
   * The shrinks of a large list can have many children in a row that are
   * replaced or removed. `filterChildren` must skip them without a stack
   * overflow. Each replaced child here has one child that is not kept, so it
   * gives nothing, and each removed child has a child that would be kept. The
   * last replaced child has many children that are not kept before 6.
   */
  def testFilterChildrenStackSafe: Result = {
    val n = 100000
    val skipped = List.tabulate(n) { i =>
      if (i % 2 == 0)
        Tree(1, predef.Identity(LazyList(leaf(3))))
      else
        Tree(-1, predef.Identity(LazyList(leaf(2))))
    }
    val last = Tree(1, predef.Identity(LazyList.fromList(List.fill(n)(leaf(3))) ++ LazyList(leaf(6))))
    val tree = Tree(0, predef.Identity(LazyList.fromList(skipped) ++ LazyList(leaf(4), last)))
    TTree.fromTree(1, 10, Tree.filterChildren(tree)(evenFilter)) ====
      TTree(0, List(TTree(4, List()), TTree(6, List())))
  }
}
