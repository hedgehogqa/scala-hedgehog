package hedgehog

import hedgehog.core._
import hedgehog.predef.LazyList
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
    , property("filter gives the root value of the first try that passes", testFilterRootIsFirstPassingTry)
    , property("filter shrinks come from the first try that passes", testFilterShrinksComeFromFirstPassingTry)
    , property("filter shrinks pass the predicate", testFilterShrinksPass)
    , example("filter does not run the generator again while it shrinks", testFilterDoesNotRunGenWhileShrinking)
    , property("filter shrinks to the smallest counterexample", testFilterShrinksToSmallestCounterexample)
    , example("filter shrinks the elements of a list before it removes elements to pass the predicate", testFilterShrinksListElements)
    , example("filter does not run the predicate on an inner shrink before the outer shrinks are tried", testFilterInnerShrinksAreLazy)
    , example("filter with a predicate that throws on an inner shrink does not stop the outer shrinks", testFilterThrowingPredicateShrinksOuter)
    , example("an if guard gives the same tree as filter", testIfGuardMatchesFilter)
    , property("filters in a row do their own tries and filter the shrinks as one filter", testFiltersInARowMatchReference)
    , example("filters in a row do not run the property many times while it shrinks", testFiltersInARowPropertyRuns)
    , example("filters on a list with a line between them do not run the property many times while it shrinks", testListFiltersPropertyRuns)
    , example("a filter that rejects many shrinks of a list does not run the property many times while it shrinks", testListFilterPropertyRuns)
    , example("a filter on the length and the sum of a list shrinks to a short list", testListFilterReachesShortList)
    , example("filters in a row run the first predicate first on a shrink", testFiltersInARowPredicateOrder)
    , property("filter on StateT gives the root value of the first try that passes", testStateTFilterRootIsFirstPassingTry)
    , property("filter on StateT starts each try from the start state", testStateTFilterStartsEachTryFromStartState)
    , example("filter on StateT starts a retry from the start state after a failed try", testStateTFilterRetryStartsFromStartState)
    , example("filter on StateT does not let a retry see the state of a failed try", testStateTFilterRetryDoesNotSeeFailedState)
    , example("filter on StateT shrinks pass the predicate and each has its own state", testStateTFilterShrinksPassWithTheirState)
    , example("filter on StateT does not run the generator again while it shrinks", testStateTFilterDoesNotRunGenWhileShrinking)
    , example("filter discards when the generator discards", testFilterDiscardsWhenGenDiscards)
    , example("filter discards when a retry discards, with the seed of that retry", testFilterDiscardsWhenRetryDiscards)
    , example("filter gives the seed after 101 failed tries and no shrinks", testFilterAllTriesFailSeedAndNoShrinks)
    , example("filter does not read the shrinks while it generates", testFilterDoesNotReadShrinksWhileGenerating)
    , example("filter removes a discarded shrink with its shrinks", testFilterRemovesDiscardedShrinks)
    , example("filter with a predicate that always passes removes only the discarded shrinks", testFilterAlwaysPassingRemovesOnlyDiscards)
    , example("Gen.filter still takes the Monad and the MonadGen instances", testFilterTakesMonadAndMonadGen)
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
    , property("list generates the same values as a random length and replicateM", testListRootMatchesReplicateM)
    , property("a short list shrinks the elements first, then removes elements and then shrinks all elements together", testListDirectShrinks)
    , property("list never shrinks below the lower bound of the range", testListKeepsLowerBound)
    , property("list has all its shrinks at each level", testListShrinksAtEachLevel)
    , property("string still shrinks the characters after a removal", testStringShrinksAfterRemoval)
    , property("bytes still shrinks the bytes after a removal", testBytesShrinksAfterRemoval)
    , example("a filtered list shrinks the elements after a removal", testFilteredListShrinksAfterRemoval)
    , example("a long filtered list does not use all the shrinks before it removes elements", testLongFilteredListShrinks)
    , example("a list with duplicates shrinks to 2 equal elements that are small", testListDuplicatesShrink)
    , example("many equal elements shrink together", testListEqualElementsShrinkTogether)
    , example("equal elements with a lower limit shrink together to that limit", testListEqualElementsShrinkToLimit)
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

  /** The base generator for the `filter` shrink tests of issue #80. */
  def genFilterBase: Gen[Int] =
    Gen.int(Range.linear(0, 1000))

  def isEven(n: Int): Boolean =
    n % 2 == 0

  def genSeed: Gen[Seed] =
    Gen.long(Range.linearFrom(0L, Long.MinValue, Long.MaxValue)).map(Seed.fromLong)

  def genStartSize: Gen[Int] =
    Gen.int(Range.linear(1, Size.max))

  /**
   * The tree of the first try that passes `p`, found the same way as the
   * `filter` retries: try `k` runs `gen` with the size
   * `math.min(Size.max, start + 2 * k)` and with the seed that the try before
   * it left. A discarded try, or 101 tries that fail, give a discard with no
   * shrinks.
   */
  def firstPassingTree[A](gen: Gen[A], p: A => Boolean, start: Int, seed: Seed): Tree[(Seed, Option[A])] = {
    @tailrec
    def loop(k: Int, trySeed: Seed): Tree[(Seed, Option[A])] =
      if (k > 100)
        Tree.TreeApplicative.point((trySeed, Option.empty[A]))
      else {
        val tree = gen.run(Size(math.min(Size.max, start + 2 * k)), trySeed)
        tree.value match {
          case (nextSeed, Some(a)) =>
            if (p(a))
              tree
            else
              loop(k + 1, nextSeed)
          case (_, None) =>
            Tree.TreeApplicative.point(tree.value)
        }
      }
    loop(0, seed)
  }

  /** The values of all the nodes of `tree` except the root. */
  def shrinkValues[A](tree: TTree[A]): List[A] =
    tree.children.flatMap(child => child.value :: shrinkValues(child))

  /**
   * `filter` gives the root value and the next seed of the first try that
   * passes. The fix for issue #80 does not change this.
   */
  def testFilterRootIsFirstPassingTry: Property =
    for {
      seed <- genSeed.forAll
      start <- genStartSize.forAll
    } yield
      genFilterBase.filter(isEven).run(Size(start), seed).value ====
        firstPassingTree(genFilterBase, isEven, start, seed).value

  /**
   * The filter that `filter` gives `Tree.filterChildren`: a shrink that passes
   * the predicate is kept, a shrink that fails it is replaced by its children
   * that pass, and a discarded shrink is removed.
   */
  def shrinkFilter[A](p: A => Boolean)(node: (Seed, Option[A])): Tree.ChildFilter =
    node match {
      case (_, Some(a)) =>
        if (p(a))
          Tree.ChildFilter.keep
        else
          Tree.ChildFilter.replace
      case (_, None) =>
        Tree.ChildFilter.remove
    }

  /** `tree` without the nodes below `depth`. */
  def takeDepth[A](depth: Int, tree: TTree[A]): TTree[A] =
    if (depth <= 0)
      TTree(tree.value, List())
    else
      TTree(tree.value, tree.children.map(takeDepth(depth - 1, _)))

  /**
   * The shrink tree of `filter` is the tree of the first try that passes,
   * filtered with the one-level rule (issue #80). Before the fix, the tree
   * also had shrinks of the tries that failed, and new values from retries
   * during shrinking.
   *
   * The expected tree comes from `TreeTest.filterChildrenReference`, the
   * strict definition of the rule, not from `Tree.filterChildren`. A node of
   * the filtered tree at depth `d` comes from a node of the unfiltered tree at
   * depth `2 * d` or less, so the reference gets 4 levels and the test
   * compares 2 levels. A value from 0 to 1000 has at most 10 shrinks
   * (`Shrink.towards`), so the width 100 keeps all of them.
   */
  def testFilterShrinksComeFromFirstPassingTry: Property =
    for {
      seed <- genSeed.forAll
      start <- genStartSize.forAll
    } yield {
      val unfiltered = TTree.fromTree(4, 100, firstPassingTree(genFilterBase, isEven, start, seed))
      val expected = takeDepth(2, TreeTest.filterChildrenReference(unfiltered)(shrinkFilter(isEven)))
      TTree.fromTree(2, 100, genFilterBase.filter(isEven).run(Size(start), seed)) ==== expected
    }

  /** Each shrink of `filter` has a value, and the value passes the predicate. */
  def testFilterShrinksPass: Property =
    for {
      seed <- genSeed.forAll
      start <- genStartSize.forAll
    } yield {
      val tree = TTree.fromTree(4, 20, genFilterBase.filter(isEven).run(Size(start), seed))
      Result.all(shrinkValues(tree).map { case (_, value) =>
        Result.assert(value.exists(isEven)).log(s"shrink: $value")
      })
    }

  /**
   * `filter` runs the generator only for its tries. Before the fix for issue
   * #80, a shrink that failed the predicate ran the generator again.
   */
  def testFilterDoesNotRunGenWhileShrinking: Result =
    Result.all((1L to 20L).toList.map { seed =>
      val runs = scala.collection.mutable.ListBuffer.empty[Int]
      val genRecordedRuns: Gen[Int] =
        Gen.sized { size =>
          runs += size.value
          genFilterBase.resize(size)
        }
      val tree = genRecordedRuns.filter(isEven).run(Size(Size.max), Seed.fromLong(seed))
      val runsForTries = runs.length
      val _ = TTree.fromTree(4, 20, tree)
      (runs.length ==== runsForTries).log(s"seed: $seed")
    })

  /**
   * The smallest even number that is 100 or more is 100. Each odd shrink is
   * replaced by its even shrinks, so the shrinking can go from 102 through 101
   * to 100. Before the fix for issue #80, the shrinks could be new random
   * values, and the shrinking often stopped at a larger even number.
   */
  def testFilterShrinksToSmallestCounterexample: Property =
    for {
      seed <- genSeed.forAll
    } yield {
      val report = Property.report(
        PropertyConfig.default
      , None
      , seed
      , genFilterBase.filter(isEven).log("n").map(n => Result.assert(n < 100))
      )
      report.status match {
        case Failed(_, logs) =>
          logs.headOption ==== Some(ForAll("n", "100"))
        case status =>
          Result.failure.log(s"Expected a failure, but the status is $status")
      }
    }

  /**
   * When an element shrink makes two elements equal, the list fails the
   * predicate. `filter` must try the other element shrinks before the removals
   * below that list. When it tried the removals first, and the elements could
   * not shrink any more after a removal (issue #374), these seeds gave `List(140, 41)`,
   * `List(0, 136, 91)` and `List(142, 211, 159, 214)`.
   */
  def testFilterShrinksListElements: Result = {
    val genDistinct = genFilterBase.list(Range.linear(0, 30)).filter(l => l.distinct.length == l.length)
    Result.all(List(
      (48L, 2, List(0, 1))
    , (5L, 3, List(0, 1, 2))
    , (1L, 4, List(0, 1, 2, 3))
    ).map { case (seed, length, expected) =>
      val report = Property.report(
        PropertyConfig.default
      , None
      , Seed.fromLong(seed)
      , genDistinct.log("l").map(l => Result.assert(l.length < length))
      )
      val result = report.status match {
        case Failed(_, logs) =>
          logs.headOption ==== Some(ForAll("l", expected.toString))
        case status =>
          Result.failure.log(s"Expected a failure, but the status is $status")
      }
      result.log(s"seed: $seed")
    })
  }

  /**
   * The outer shrinks come before the inner shrinks. So reading the shrinks of
   * a pair must not run the predicate of the inner `filter` before the
   * shrinker has tried all the outer shrinks. `filter` runs its predicate to
   * find the first inner shrink, so the inner shrinks must not be read early.
   * The outer value is never 0, so it always has shrinks.
   */
  def testFilterInnerShrinksAreLazy: Result = {
    val genOuter = Gen.int(Range.constantFrom(0, 1, 1000))
    val checked = scala.collection.mutable.ListBuffer.empty[Int]
    val genInner = genFilterBase.filter { n =>
      checked += n
      n >= 500
    }
    val genFlatMap =
      for {
        a <- genOuter
        b <- genInner
      } yield (a, b)
    Result.all(
      for {
        (name, gen) <- List(("flatMap", genFlatMap), ("forTupled", forTupled(genOuter, genInner)))
        seed <- (1L to 20L).toList
      } yield {
        val tree = gen.run(Size(Size.max), Seed.fromLong(seed))
        checked.clear()
        val hasShrinks = tree.children.value match {
          case LazyList.Cons(_, _) => true
          case LazyList.Nil() => false
        }
        Result.all(List(
          Result.assert(hasShrinks).log("no shrinks")
        , checked.toList ==== List()
        )).log(s"$name, seed: $seed")
      }
    )
  }

  /**
   * The predicate divides by the inner value, so it throws on the shrink 0.
   * The outer value must still shrink to 10, the smallest counterexample,
   * because the shrinker tries the outer shrinks first.
   */
  def testFilterThrowingPredicateShrinksOuter: Result = {
    val genInner = Gen.int(Range.constantFrom(0, 1, 100)).filter(d => 1000 / d > 10)
    val genFlatMap =
      for {
        n <- genFilterBase
        d <- genInner
      } yield (n, d)
    Result.all(
      for {
        (name, gen) <- List(("flatMap", genFlatMap), ("forTupled", forTupled(genFilterBase, genInner)))
        seed <- (1L to 5L).toList
      } yield {
        /* The last outer value that failed the property is the value that the shrinking reached. */
        val failed = scala.collection.mutable.ListBuffer.empty[Int]
        val _ = Property.report(
          PropertyConfig.default
        , None
        , Seed.fromLong(seed)
        , gen.forAll.map { case (n, _) =>
            if (n >= 10)
              failed += n
            Result.assert(n < 10)
          }
        )
        (failed.lastOption ==== Some(10)).log(s"$name, seed: $seed")
      }
    )
  }

  /**
   * An `if` guard in a `for` uses `filter`, so it retries and gives the same
   * root and shrinks. `ensure` gives a discard for a seed whose first value is
   * odd, and a guard that does nothing gives the odd value.
   */
  def testIfGuardMatchesFilter: Result = {
    val genGuarded =
      for {
        n <- genFilterBase
        if isEven(n)
      } yield n
    Result.all((1L to 20L).toList.map { seed =>
      def tree(gen: Gen[Int]): TTree[(Seed, Option[Int])] =
        TTree.fromTree(3, 20, gen.run(Size(Size.max), Seed.fromLong(seed)))
      val difference = firstTreeDifference[(Seed, Option[Int])](tree(genGuarded), tree(genFilterBase.filter(isEven)), _.toString)
      Result.assert(difference.isEmpty).log(s"seed: $seed, ${difference.getOrElse("")}")
    })
  }

  /** The conditions for the tests of filters in a row. Each of them rejects many shrinks. */
  def isMultipleOf3(n: Int): Boolean =
    n % 3 == 0

  def isMultipleOf5(n: Int): Boolean =
    n % 5 == 0

  def genFiltersInARow: Gen[Int] =
    genFilterBase.filter(isEven).filter(isMultipleOf3).filter(isMultipleOf5)

  def genGuardsInARow: Gen[Int] =
    for {
      n <- genFilterBase
      if isEven(n)
      if isMultipleOf3(n)
      if isMultipleOf5(n)
    } yield n

  /** The same filters as in `genFiltersInARow`, with a `map` between them. */
  def genFiltersWithMap: Gen[Int] =
    genFilterBase
      .filter(isEven)
      .map(_ + 1)
      .filter(n => isMultipleOf3(n - 1))
      .map(_ - 1)
      .filter(isMultipleOf5)

  /** A `b = f(a)` line in a `for` is a `map`. */
  def genGuardsWithLines: Gen[Int] =
    for {
      n <- genFilterBase
      if isEven(n)
      a = n + 1
      if isMultipleOf3(a - 1)
      b = a - 1
      if isMultipleOf5(b)
    } yield b

  /** `Gen.fromSome` is a `filter` and then a `map`. */
  def genNestedFromSome: Gen[Int] = {
    def keep(p: Int => Boolean)(n: Int): Option[Int] =
      if (p(n)) Some(n) else None
    Gen.fromSome(Gen.fromSome(Gen.fromSome(genFilterBase.map(keep(isEven))).map(keep(isMultipleOf3))).map(keep(isMultipleOf5)))
  }

  def genStateTCountRuns: IntStateGen[Int] = {
    val st = hedgehog.predef.stateT[Gen]
    for {
      _ <- st.modify[Int](_ + 1)
      a <- st.lift[Int, Int](genFilterBase)
    } yield a
  }

  /** Filters in a row on `StateT`. The generator adds 1 to the state. */
  def genStateTFiltersInARow: IntStateGen[Int] = {
    val M = MonadGen[hedgehog.predef.StateT[Gen, Int, *]]
    M.filter(M.filter(M.filter(genStateTCountRuns)(isEven))(isMultipleOf3))(isMultipleOf5)
  }

  /** Like `genStateTFiltersInARow`, with a `map` between the filters. */
  def genStateTFiltersWithMap: IntStateGen[Int] = {
    val M = MonadGen[hedgehog.predef.StateT[Gen, Int, *]]
    M.filter(
      M.filter(M.filter(genStateTCountRuns)(isEven).map(_ + 1))(n => isMultipleOf3(n - 1)).map(_ - 1)
    )(isMultipleOf5)
  }

  /** Filters in a row and filters with only a `map` between them. All of them give the same tree. */
  def genJoinedFilters: List[(String, Gen[Int])] =
    List(
      ("filter", genFiltersInARow)
    , ("if guards", genGuardsInARow)
    , ("filter with map", genFiltersWithMap)
    , ("if guards with b = f(a) lines", genGuardsWithLines)
    , ("fromSome", genNestedFromSome)
    )

  def genStateTJoinedFilters: List[(String, IntStateGen[Int])] =
    List(
      ("StateT", genStateTFiltersInARow)
    , ("StateT with map", genStateTFiltersWithMap)
    )

  /**
   * Each filter in a row does its own tries, so the root value and the next
   * seed are those of nested `firstPassingTree` calls. They are not those of
   * one filter with the joined conditions, which has only one set of 101
   * tries. The shrinks are filtered once, with the joined conditions. A `map`
   * between the filters does not change this. See
   * `testFilterShrinksComeFromFirstPassingTry` for the depths.
   */
  def testFiltersInARowMatchReference: Property =
    for {
      seed <- genSeed.forAll
      start <- genStartSize.forAll
    } yield {
      def firstPassing(gen: Gen[Int], p: Int => Boolean): Gen[Int] =
        GenT((size, trySeed) => firstPassingTree(gen, p, size.value, trySeed))
      val tries = firstPassing(firstPassing(firstPassing(genFilterBase, isEven), isMultipleOf3), isMultipleOf5)
      val unfiltered = TTree.fromTree(4, 100, tries.run(Size(start), seed))
      val joined = shrinkFilter[Int](n => isEven(n) && isMultipleOf3(n) && isMultipleOf5(n))(_)
      val expected = takeDepth(2, TreeTest.filterChildrenReference(unfiltered)(joined))
      val expectedWithState =
        mapTTree(expected) { case (nodeSeed, value) => (nodeSeed, value.map(a => (6, a))) }
      Result.all(
        genJoinedFilters.map { case (name, gen) =>
          (TTree.fromTree(2, 100, gen.run(Size(start), seed)) ==== expected).log(name)
        } ++ genStateTJoinedFilters.map { case (name, gen) =>
          (TTree.fromTree(2, 100, gen.run(5).run(Size(start), seed)) ==== expectedWithState).log(name)
        }
      )
    }

  /**
   * When each filter in a row searched below the shrinks of the filter before
   * it, each added filter made the property run many more times: more than
   * 3,000 times here for seed 1, and millions of times for a larger range or
   * for one more filter.
   */
  def testFiltersInARowPropertyRuns: Result = {
    val gens = genJoinedFilters ++ genStateTJoinedFilters.map { case (name, gen) =>
      (name, gen.run(0).map { case (_, a) => a })
    }
    Result.all(
      for {
        (name, gen) <- gens
        seed <- (1L to 5L).toList
      } yield checkPropertyRuns(gen, seed, 500)(_ < 300).log(s"$name, seed: $seed")
    )
  }

  /**
   * Checks that a property that asserts `p` fails, and that it runs at most
   * `limit` times. It throws after more runs, which stops the shrinking, so
   * this check cannot hang.
   */
  def checkPropertyRuns[A](gen: Gen[A], seed: Long, limit: Int)(p: A => Boolean): Result = {
    val runs = scala.collection.mutable.ListBuffer.empty[A]
    val report = Property.report(
      PropertyConfig.default
    , None
    , Seed.fromLong(seed)
    , gen.forAll.map { a =>
        runs += a
        if (runs.length > limit)
          sys.error(s"the property ran more than $limit times")
        else
          Result.assert(p(a))
      }
    )
    val failed = report.status match {
      case Failed(_, _) => true
      case _ => false
    }
    Result.all(List(
      Result.assert(failed).log(s"Expected a failure, but the status is ${report.status}")
    , Result.assert(runs.length <= limit).log(s"the property ran more than $limit times")
    ))
  }

  /**
   * On a list, 2 filters are enough to make the property run millions of times
   * when the second one searches below the shrinks of the first one.
   */
  def testListFiltersPropertyRuns: Result = {
    val gen =
      for {
        xs <- genFilterBase.list(Range.linear(0, 30))
        if isEven(xs.sum)
        total = xs.sum
        if isMultipleOf3(total)
      } yield xs
    Result.all((1L to 3L).toList.map { seed =>
      checkPropertyRuns(gen, seed, 10000)(_.sum < 5000).log(s"seed: $seed")
    })
  }

  /**
   * Each rejected shrink of a list has about as many shrinks as the list. When
   * `filter` kept all that passed, the first generator ran the property more
   * than 90,000 times for the seeds 20 and 29, and the second one more than
   * 400,000 times for seed 1.
   */
  def testListFilterPropertyRuns: Result = {
    val small = genFilterBase.list(Range.linear(0, 300)).filter(_.sum % 7 == 0)
    val large = Gen.int(Range.linear(0, Int.MaxValue))
      .list(Range.linear(1, 1000))
      .filter(xs => total(xs) % 2 == 0)
    Result.all(
      List(1L, 2L, 3L, 20L, 29L).map { seed =>
        checkPropertyRuns(small, seed, 15000)(_.sum < 20000).log(s"small elements, seed: $seed")
      } ++ (1L to 3L).toList.map { seed =>
        checkPropertyRuns(large, seed, 15000)(total(_) < (1L << 33)).log(s"large elements, seed: $seed")
      }
    )
  }

  /**
   * The shrinks of the first rejected element shrinks that pass can use up the
   * search limit of `filter`, so that it never reaches the shorter lists below
   * the rejected removals. With a limit of 3,000, this example stopped at a list
   * of 69 elements. 12 is the smallest length that fails the property and passes
   * the filter.
   */
  def testListFilterReachesShortList: Result = {
    val gen = Gen.int(Range.linear(0, 1000000))
      .list(Range.linear(1, 100))
      .filter(xs => xs.length % 3 == 0 && total(xs) % 2 == 0)
    val failures = scala.collection.mutable.ListBuffer.empty[List[Int]]
    val property =
      for {
        xs <- gen.forAll
      } yield {
        val passed = xs.count(_ >= 1000) < 10
        if (passed) () else failures += xs
        Result.assert(passed)
      }
    val _ = Property.report(PropertyConfig.default, None, Seed.fromLong(19), property)
    failures.lastOption.map(_.length) ==== Some(12)
  }

  /** The sum of `xs` without `Int` overflow. */
  def total(xs: List[Int]): Long =
    xs.map(_.toLong).sum

  /**
   * The second predicate can need the first one. Here it divides by the value,
   * so it must not run on the shrink 0, which fails the first predicate. When
   * it ran first, it threw and stopped the shrinking at a larger value.
   */
  def testFiltersInARowPredicateOrder: Result = {
    val gen = Gen.int(Range.constantFrom(0, 1, 100))
    val genGuards =
      for {
        n <- gen
        if n != 0
        if 1000 / n > 10
      } yield n
    Result.all(
      for {
        (name, filtered) <- List(
          ("filter", gen.filter(_ != 0).filter(1000 / _ > 10))
        , ("if guards", genGuards)
        , ("filter with map", gen.filter(_ != 0).map(n => (n, n)).filter { case (n, _) => 1000 / n > 10 }.map(_._1))
        )
        seed <- (1L to 5L).toList
      } yield {
        val report = Property.report(
          PropertyConfig.default
        , None
        , Seed.fromLong(seed)
        , filtered.log("n").map(n => Result.assert(n < 5))
        )
        val result = report.status match {
          case Failed(_, logs) =>
            logs.headOption ==== Some(ForAll("n", "5"))
          case status =>
            Result.failure.log(s"Expected a failure, but the status is $status")
        }
        result.log(s"$name, seed: $seed")
      }
    )
  }

  /** A `StateT` generator over `Gen` with an `Int` state. */
  type IntStateGen[A] = hedgehog.predef.StateT[Gen, Int, A]

  /**
   * `filter` on `StateT` gives the root value and the next seed of the first
   * try that passes. The state does not change.
   */
  def testStateTFilterRootIsFirstPassingTry: Property =
    for {
      seed <- genSeed.forAll
      start <- genStartSize.forAll
      state <- Gen.int(Range.linear(0, 100)).forAll
    } yield {
      val gen: IntStateGen[Int] =
        MonadGen[hedgehog.predef.StateT[Gen, Int, *]].filter(hedgehog.predef.stateT[Gen].lift[Int, Int](genFilterBase))(isEven)
      val (expectedSeed, expectedValue) = firstPassingTree(genFilterBase, isEven, start, seed).value
      gen.run(state).run(Size(start), seed).value ==== ((expectedSeed, expectedValue.map(a => (state, a))))
    }

  /**
   * Each `filter` try on `StateT` starts from the state that `filter` gets.
   * The generator adds 1 to the state, so the result state is the start state
   * plus 1, however many tries fail. Before the fix for issue #80, each retry
   * started from the state that the failed try left.
   */
  def testStateTFilterStartsEachTryFromStartState: Property =
    for {
      seed <- genSeed.forAll
      start <- genStartSize.forAll
      state <- Gen.int(Range.linear(0, 100)).forAll
    } yield {
      val st = hedgehog.predef.stateT[Gen]
      val genCountTries: IntStateGen[Int] =
        for {
          _ <- st.modify[Int](_ + 1)
          a <- st.lift[Int, Int](genFilterBase)
        } yield a
      val gen: IntStateGen[Int] =
        MonadGen[hedgehog.predef.StateT[Gen, Int, *]].filter(genCountTries)(isEven)
      val (_, expectedValue) = firstPassingTree(genFilterBase, isEven, start, seed).value
      gen.run(state).run(Size(start), seed).value match {
        case (_, value) =>
          value ==== expectedValue.map(a => (state + 1, a))
      }
    }

  /** The seed after one step, as a generator that reads one random `Long` leaves it. */
  def nextSeed(seed: Seed): Seed =
    seed.chooseLong(0L, 0L) match {
      case (next, _) => next
    }

  /**
   * A generator that records the size of each run, gives `value(size)`, and
   * advances the seed by one step. The root always has one child with the
   * value 2, also when `value(size)` is `None`. So a test can check that
   * `filter` does not keep the children of a try that discards or fails.
   */
  def genFixed(sizes: scala.collection.mutable.ListBuffer[Int])(value: Int => Option[Int]): Gen[Int] =
    GenT[Int] { (size, seed) =>
      sizes += size.value
      val next = nextSeed(seed)
      Tree((next, value(size.value)), predef.Identity(LazyList(Tree.TreeApplicative.point((next, Option(2))))))
    }

  /**
   * The first try gives 1, which fails, so a retry must run. The generator
   * adds 1 to the state, so the result state is the start state plus 1.
   * Before the fix for issue #80, the retry started from the state that the
   * failed try left, so the result state was the start state plus 2.
   */
  def testStateTFilterRetryStartsFromStartState: Result = {
    val sizes = scala.collection.mutable.ListBuffer.empty[Int]
    val st = hedgehog.predef.stateT[Gen]
    val genCountTries: IntStateGen[Int] =
      for {
        _ <- st.modify[Int](_ + 1)
        a <- st.lift[Int, Int](genFixed(sizes)(size => Some(if (size == 10) 1 else 2)))
      } yield a
    val gen: IntStateGen[Int] =
      MonadGen[hedgehog.predef.StateT[Gen, Int, *]].filter(genCountTries)(isEven)
    val (_, value) = gen.run(5).run(Size(10), Seed.fromLong(0L)).value
    Result.all(List(
      value ==== Some((6, 2))
    , sizes.toList ==== List(10, 12)
    ))
  }

  /**
   * The generator adds 1 to the state and gives the new state, and the
   * predicate needs 2. Each try starts from the state 0, so each of the 101
   * tries gives 1, and `filter` discards. This changes the root value for the
   * same seed. Before the fix for issue #80, the second try started from the
   * state 1 that the first try left, so it gave 2 and `filter` accepted it.
   */
  def testStateTFilterRetryDoesNotSeeFailedState: Result = {
    val st = hedgehog.predef.stateT[Gen]
    val genNextState: IntStateGen[Int] =
      for {
        _ <- st.modify[Int](_ + 1)
        s <- st.get[Int]
      } yield s
    val checked = scala.collection.mutable.ListBuffer.empty[Int]
    val gen: IntStateGen[Int] =
      MonadGen[hedgehog.predef.StateT[Gen, Int, *]].filter(genNextState) { a =>
        checked += a
        a == 2
      }
    val (_, value) = gen.run(0).run(Size(10), Seed.fromLong(0L)).value
    Result.all(List(
      value ==== None
    , checked.toList ==== List.fill(101)(1)
    ))
  }

  /** `tree` with `f` applied to each value. */
  def mapTTree[A, B](tree: TTree[A])(f: A => B): TTree[B] =
    TTree(f(tree.value), tree.children.map(mapTTree(_)(f)))

  /**
   * A `StateT` generator that runs `gen` and then adds the value to the state,
   * filtered to even values, from the state 5. So the state of each node is 5
   * plus the value of that node.
   */
  def runStateTFilter(gen: Gen[Int], seed: Long): Tree[(Seed, Option[(Int, Int)])] = {
    val st = hedgehog.predef.stateT[Gen]
    val genAddToState: IntStateGen[Int] =
      for {
        a <- st.lift[Int, Int](gen)
        _ <- st.modify[Int](_ + a)
      } yield a
    MonadGen[hedgehog.predef.StateT[Gen, Int, *]].filter(genAddToState)(isEven)
      .run(5)
      .run(Size(Size.max), Seed.fromLong(seed))
  }

  /**
   * The shrink tree of `filter` on `StateT` has the same shape and values as
   * the shrink tree of `filter` on `Gen`, and each node has its own state:
   * the start state 5 plus the value of the node. So each shrink passes the
   * predicate, and a shrink does not get the state of the root or of another
   * shrink.
   */
  def testStateTFilterShrinksPassWithTheirState: Result = {
    val results = (1L to 20L).toList.map { seed =>
      val actual = mapTTree(TTree.fromTree(4, 20, runStateTFilter(genFilterBase, seed))) {
        case (_, value) => value
      }
      val expected = mapTTree(TTree.fromTree(4, 20, genFilterBase.filter(isEven).run(Size(Size.max), Seed.fromLong(seed)))) {
        case (_, value) => value.map(a => (5 + a, a))
      }
      val difference = firstTreeDifference[Option[(Int, Int)]](actual, expected, _.toString)
      val shrinks = shrinkValues(actual)
      (shrinks.length, Result.all(List(
        Result.assert(difference.isEmpty).log(s"seed: $seed, ${difference.getOrElse("")}")
      , Result.assert(shrinks.forall(_.exists { case (_, a) => isEven(a) })).log(s"seed: $seed, a shrink is not even")
      )))
    }
    Result.all(
      Result.assert(results.map { case (count, _) => count }.sum > 0).log("no seed has shrinks") ::
        results.map { case (_, result) => result }
    )
  }

  /** `filter` on `StateT` runs the generator only for its tries. */
  def testStateTFilterDoesNotRunGenWhileShrinking: Result =
    Result.all((1L to 20L).toList.map { seed =>
      val runs = scala.collection.mutable.ListBuffer.empty[Int]
      val genRecordedRuns: Gen[Int] =
        Gen.sized { size =>
          runs += size.value
          genFilterBase.resize(size)
        }
      val tree = runStateTFilter(genRecordedRuns, seed)
      val runsForTries = runs.length
      val _ = TTree.fromTree(4, 20, tree)
      (runs.length ==== runsForTries).log(s"seed: $seed")
    })

  /**
   * When the generator discards, `filter` discards too, does not run the
   * predicate and does not try again. It gives the seed that the try left.
   * The discarded tree has a child, and `filter` does not keep it.
   */
  def testFilterDiscardsWhenGenDiscards: Result = {
    val runs = scala.collection.mutable.ListBuffer.empty[Int]
    val genRecordedDiscard = genFixed(runs)(_ => None)
    val seed = Seed.fromLong(0L)
    val tree = genRecordedDiscard.filter(_ => sys.error("the predicate ran")).run(Size(1), seed)
    val (resultSeed, value) = tree.value
    Result.all(List(
      value ==== None
    , TTree.fromTree(1, 10, tree).children ==== List()
    , runs.toList ==== List(1)
    , resultSeed ==== nextSeed(seed)
    ))
  }

  /**
   * The first try gives 1, which fails. The retry discards, so `filter`
   * discards with the seed that the retry left, and does not try a third
   * time. Each try has a child, and `filter` keeps no shrinks.
   */
  def testFilterDiscardsWhenRetryDiscards: Result = {
    val sizes = scala.collection.mutable.ListBuffer.empty[Int]
    val gen = genFixed(sizes)(size => if (size == 10) Some(1) else None)
    val seed = Seed.fromLong(0L)
    val tree = gen.filter(isEven).run(Size(10), seed)
    val (resultSeed, value) = tree.value
    Result.all(List(
      value ==== None
    , TTree.fromTree(1, 10, tree).children ==== List()
    , sizes.toList ==== List(10, 12)
    , resultSeed ==== nextSeed(nextSeed(seed))
    ))
  }

  /**
   * When all 101 tries fail, `filter` discards with the seed that the last
   * try left. Each try has a child, and `filter` keeps no shrinks.
   */
  def testFilterAllTriesFailSeedAndNoShrinks: Result = {
    val sizes = scala.collection.mutable.ListBuffer.empty[Int]
    val gen = genFixed(sizes)(_ => Some(1))
    val seed = Seed.fromLong(0L)
    val tree = gen.filter(isEven).run(Size(10), seed)
    val (resultSeed, value) = tree.value
    Result.all(List(
      value ==== None
    , TTree.fromTree(1, 10, tree).children ==== List()
    , sizes.length ==== 101
    , resultSeed ==== (1 to 101).foldLeft(seed)((s, _) => nextSeed(s))
    ))
  }

  /** `filter` reads the shrinks only when the shrinker asks for them. */
  def testFilterDoesNotReadShrinksWhileGenerating: Result =
    Result.all((1L to 20L).toList.map { seed =>
      val gen = genFilterBase.shrink(_ => sys.error("the shrinks were read"))
      val (_, value) = gen.filter(isEven).run(Size(Size.max), Seed.fromLong(seed)).value
      (value.map(isEven) ==== Some(true))
        .log(s"seed: $seed")
    })

  /**
   * `ensure` makes the shrink 5 a discard, but the shrinks of 5 are not
   * discards. `filter` removes 5 with its shrinks, so the shrinks of 5 do not
   * become shrinks of 10.
   */
  def testFilterRemovesDiscardedShrinks: Result = {
    val gen = Gen.constant(10).shrink(Shrink.towards(0, _)).ensure(_ != 5)
    val tree = gen.filter(_ => true).run(Size(Size.max), Seed.fromLong(1L))
    TTree.fromTree(1, 20, tree).children.map { case TTree((_, value), _) => value } ==== List(Some(0), Some(8), Some(9))
  }

  /**
   * `tree` with each discarded node removed with its subtree. It works on the
   * whole lazy tree, so a caller can remove the discards first and then cut
   * the tree to a width, the same order as `filter`.
   */
  def removeDiscards[A](tree: Tree[(Seed, Option[A])]): Tree[(Seed, Option[A])] =
    Tree(tree.value, tree.children.map(removeDiscardsForest(_)))

  /**
   * `trees` without the discarded trees. The loop skips many discards in a row
   * without a stack frame for each of them, like `Tree.filterForest`.
   */
  def removeDiscardsForest[A](trees: LazyList[Tree[(Seed, Option[A])]]): LazyList[Tree[(Seed, Option[A])]] = {
    @tailrec
    def loop(current: LazyList[Tree[(Seed, Option[A])]]): LazyList[Tree[(Seed, Option[A])]] =
      current match {
        case LazyList.Nil() =>
          LazyList.nil
        case LazyList.Cons(h, t) =>
          val child = h()
          child.value match {
            case (_, Some(_)) =>
              LazyList.cons(removeDiscards(child), removeDiscardsForest(t()))
            case (_, None) =>
              loop(t())
          }
      }
    loop(trees)
  }

  /**
   * The path and the values of the first node where `actual` and `expected`
   * differ, or the first node where they have different numbers of children.
   * A path is the list of child positions from the root. It shows only
   * `show` of each value, so a failure report stays small. When the two values
   * differ but `show` gives the same text, the message says so, because then
   * they differ in a part that `show` does not print, such as the seed.
   */
  def firstTreeDifference[A](actual: TTree[A], expected: TTree[A], show: A => String): Option[String] = {
    def go(path: List[Int], a: TTree[A], e: TTree[A]): Option[String] =
      if (a.value != e.value) {
        val (shownActual, shownExpected) = (show(a.value), show(e.value))
        val hidden =
          if (shownActual == shownExpected)
            " (the values differ only in a part that is not shown, such as the seed)"
          else
            ""
        Some(s"path ${path.reverse.mkString("[", ", ", "]")}: actual $shownActual, expected $shownExpected$hidden")
      }
      else if (a.children.length != e.children.length)
        Some(
          s"path ${path.reverse.mkString("[", ", ", "]")}: actual ${a.children.length} children, expected ${e.children.length} children"
        )
      else
        a.children.zip(e.children).zipWithIndex.iterator.map { case ((ac, ec), i) => go(i :: path, ac, ec) }.collectFirst {
          case Some(difference) => difference
        }
    go(List(), actual, expected)
  }

  /**
   * `Gen.list` with a lower bound makes discarded shrinks with large subtrees.
   * With a predicate that always passes, `filter` must remove only those
   * discards. `testFilterRemovesDiscardedShrinks` checks that `filter` does not
   * search below a discard. The expected tree removes the discards before `TTree.fromTree` cuts it to 30 children, so a run of
   * discards before a valid shrink does not make the two trees differ. The
   * trees have up to 30^3 nodes, so a failure logs only the first difference,
   * not the trees.
   */
  def testFilterAlwaysPassingRemovesOnlyDiscards: Result =
    Result.all((1L to 10L).toList.map { seed =>
      val gen = Gen.list(Gen.int(Range.linear(0, 10)), Range.constant(9, 9))
      val unfiltered = gen.run(Size(Size.max), Seed.fromLong(seed))
      val filtered = gen.filter(_ => true).run(Size(Size.max), Seed.fromLong(seed))
      val difference = firstTreeDifference[(Seed, Option[List[Int]])](
        TTree.fromTree(3, 30, filtered)
      , TTree.fromTree(3, 30, removeDiscards(unfiltered))
      , { case (_, value) => value.toString }
      )
      Result.assert(difference.isEmpty)
        .log(s"seed: $seed, ${difference.getOrElse("")}")
    })

  /**
   * `MonadGenOps.filter` does not use its `Monad` instance, but it keeps it,
   * so that code compiled against an older Hedgehog still links. This call
   * compiles only while the signature has both instances.
   */
  def testFilterTakesMonadAndMonadGen: Result = {
    val gen = Gen.filter(genFilterBase)(isEven)(GenT.GenMonad, MonadGenT.GenMonadGenT)
    val (_, value) = gen.run(Size(Size.max), Seed.fromLong(1L)).value
    value.map(isEven) ==== Some(true)
  }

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

  /** The values for a seed must not change: first the length, then the elements in order. */
  def testListRootMatchesReplicateM: Property =
    for {
      seed <- genSeed.forAll
      size <- Gen.int(Range.linear(1, Size.max)).forAll
    } yield {
      val range = Range.linear(0, 10)
      val expected = Gen.integral_(range, _.toInt).flatMap(k => predef.replicateM[GenT, Int](k, genFilterBase))
      genFilterBase.list(range).run(Size(size), seed).value ==== expected.run(Size(size), seed).value
    }

  /**
   * The values of the direct shrinks that `Gen.list` must give for `xs`, when
   * the elements shrink towards 0 and there are at most 10 of them: each
   * element shrink, then each removal, and then each joint shrink.
   */
  def expectedListShrinks(xs: List[Int]): List[List[Int]] =
    xs.zipWithIndex.flatMap { case (x, i) => Shrink.towards(0, x).map(xs.updated(i, _)) } ++ Shrink.list(xs) ++ expectedJointShrinks(xs)

  /** All the elements take their shrink with the same number, while at least 2 of them have one. */
  def expectedJointShrinks(xs: List[Int]): List[List[Int]] = {
    val shrinks = xs.map(x => (x, Shrink.towards(0, x)))
    List.range(0, 32)
      .filter(i => shrinks.count { case (_, ys) => ys.length > i } >= 2)
      .map(i => shrinks.map { case (x, ys) => ys.lift(i).getOrElse(x) })
  }

  def directShrinks[A](tree: Tree[(Seed, Option[A])]): List[Tree[(Seed, Option[A])]] =
    tree.children.value.toList(Int.MaxValue)

  def valueOf[A](tree: Tree[(Seed, Option[A])]): Option[A] =
    tree.value match {
      case (_, value) => value
    }

  def testListDirectShrinks: Property =
    for {
      seed <- genSeed.forAll
    } yield {
      val tree = genFilterBase.list(Range.linear(0, 10)).run(Size(Size.max), seed)
      directShrinks(tree).map(valueOf(_)) ==== valueOf(tree).toList.flatMap(expectedListShrinks).map(Some(_))
    }

  /** The shrinker never reads below a discard, so only the shrinks that it can reach count. */
  def testListKeepsLowerBound: Property =
    for {
      seed <- genSeed.forAll
    } yield {
      val tree = Gen.int(Range.linear(0, 5)).list(Range.constant(3, 5)).run(Size(Size.max), seed)
      val reachable = TTree.fromTree(3, Int.MaxValue, removeDiscards(tree))
      Result.all(shrinkValues(reachable).map { case (_, value) =>
        Result.assert(value.exists(_.length >= 3)).log(s"shrink: $value")
      })
    }

  /**
   * A list from a removal has the same shrinks as a list that was generated
   * with these elements. Before the fix for issue #374, it had only more
   * removals, so its elements could not shrink any more.
   */
  def testListShrinksAtEachLevel: Property =
    for {
      seed <- genSeed.forAll
    } yield {
      def check(depth: Int, tree: Tree[(Seed, Option[List[Int]])]): List[Result] = {
        val children = directShrinks(tree)
        val result = children.map(valueOf(_)) ==== valueOf(tree).toList.flatMap(expectedListShrinks).map(Some(_))
        result.log(s"shrinks of ${valueOf(tree).toString}") ::
          (if (depth <= 0) List() else children.flatMap(check(depth - 1, _)))
      }
      /* The tree has many nodes, so a failure shows only the first one that is wrong. */
      check(3, Gen.int(Range.linear(0, 6)).list(Range.linear(0, 4)).run(Size(Size.max), seed))
        .find(!_.success)
        .getOrElse(Result.success)
    }

  /**
   * Each direct shrink of `tree` that is shorter than the root and is not
   * `smallest` must have a shrink of its own length, which is an element
   * shrink.
   */
  def checkElementShrinksAfterRemoval[A](tree: Tree[(Seed, Option[A])], length: A => Int, smallest: A => Boolean): Result = {
    val rootLength = valueOf(tree).map(length)
    Result.all(for {
      child <- directShrinks(tree)
      a <- valueOf(child).toList
      if rootLength.exists(length(a) < _) && !smallest(a)
    } yield
      Result.assert(directShrinks(child).flatMap(valueOf(_).toList).exists(length(_) == length(a)))
        .log(s"no element shrinks after a removal: ${a.toString}"))
  }

  def testStringShrinksAfterRemoval: Property =
    for {
      seed <- genSeed.forAll
    } yield {
      val tree = Gen.string(Gen.lower, Range.linear(0, 10)).run(Size(Size.max), seed)
      checkElementShrinksAfterRemoval[String](tree, _.length, _.forall(_ == 'a'))
    }

  def testBytesShrinksAfterRemoval: Property =
    for {
      seed <- genSeed.forAll
    } yield {
      val tree = Gen.bytes(Range.linear(0, 10)).map(_.toList).run(Size(Size.max), seed)
      checkElementShrinksAfterRemoval[List[Byte]](tree, _.length, _.forall(_ == 0))
    }

  /**
   * The examples of issue #374. Many element shrinks fail these predicates, so
   * the shrinker removes elements early. Before the fix, it then stopped at
   * lists with large elements, with a sum of up to 1155.
   */
  def testFilteredListShrinksAfterRemoval: Result =
    Result.all(
      for {
        divisor <- List(2, 3, 7)
        seed <- (1L to 20L).toList
      } yield {
        val report = Property.report(
          PropertyConfig.default
        , None
        , Seed.fromLong(seed)
        , genFilterBase.list(Range.linear(0, 30)).filter(_.sum % divisor == 0).log("l").map(l => Result.assert(l.length < 4))
        )
        val result = report.status match {
          case Failed(_, logs) =>
            logs.headOption ==== Some(ForAll("l", List(0, 0, 0, 0).toString))
          case GaveUp | OK =>
            Result.failure.log(s"Expected a failure, but the status is ${report.status.toString}")
        }
        result.log(s"divisor: ${divisor.toString}, seed: ${seed.toString}")
      }
    )

  /** Checks that the shrinking for `seed` ends at `expected`. */
  def checkCounterexample(gen: Gen[List[Int]], seed: Long, expected: List[Int])(passes: List[Int] => Boolean): Result = {
    val report = Property.report(
      PropertyConfig.default
    , None
    , Seed.fromLong(seed)
    , gen.log("l").map(l => Result.assert(passes(l)))
    )
    val result = report.status match {
      case Failed(_, logs) =>
        logs.headOption ==== Some(ForAll("l", expected.toString))
      case GaveUp | OK =>
        Result.failure.log(s"Expected a failure, but the status is ${report.status.toString}")
    }
    result.log(s"seed: ${seed.toString}")
  }

  /**
   * A long list of large elements has many element shrinks. When they came
   * before the removals, some of these seeds used all the 1000 shrinks of the
   * default limit and stopped at a long list.
   */
  def testLongFilteredListShrinks: Result = {
    val gen = Gen.int(Range.linear(0, Int.MaxValue))
      .list(Range.linear(1, 1000))
      .filter(l => l.map(_.toLong).sum % 2 == 0)
    Result.all((1L to 50L).toList.map(checkCounterexample(gen, _, List(0, 0, 0, 0))(_.length < 4)))
  }

  /**
   * 2 equal elements cannot shrink one at a time when they are the only
   * elements, so all the elements must also shrink together. This is the
   * example of the tutorial. The first list that fails for seed 8 is
   * `List(-2, -2)`.
   */
  def testListDuplicatesShrink: Result = {
    val gen = Gen.int(Range.linearFrom(0, -100, 100)).list(Range.linear(0, 100))
    Result.all((1L to 20L).toList.map(checkCounterexample(gen, _, List(0, 0))(l => l.distinct.length == l.length)))
  }

  /**
   * A long list removes elements first. That leaves too few spare elements for
   * the equal ones to shrink one at a time.
   */
  def testListEqualElementsShrinkTogether: Result = {
    val gen = Gen.int(Range.constant(0, 10)).list(Range.linear(0, 100))
    Result.all(
      for {
        count <- List(6, 12)
        seed <- (1L to 20L).toList
      } yield checkCounterexample(gen, seed, List.fill(count)(0))(_.groupBy(identity).forall { case (_, equal) => equal.length < count })
        .log(s"count: ${count.toString}")
    )
  }

  /** The first shrink of each element, 0, passes. So the shrinker needs the later joint shrinks too. */
  def testListEqualElementsShrinkToLimit: Result = {
    val gen = genFilterBase.list(Range.linear(0, 100))
    Result.all((1L to 20L).toList.map(checkCounterexample(gen, _, List(300, 300)) { l =>
      val large = l.filter(_ >= 300)
      large.distinct.length == large.length
    }))
  }
}
