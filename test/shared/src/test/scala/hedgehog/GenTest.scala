package hedgehog

import hedgehog.core._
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
    , property("filter on StateT gives the root value of the first try that passes", testStateTFilterRootIsFirstPassingTry)
    , property("filter on StateT starts each try from the start state", testStateTFilterStartsEachTryFromStartState)
    , example("filter discards when the generator discards", testFilterDiscardsWhenGenDiscards)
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

  /**
   * The shrink tree of `filter` is the tree of the first try that passes,
   * filtered with `shrinkFilter` (issue #80). Before the fix, the tree also
   * had shrinks of the tries that failed, and new values from retries during
   * shrinking.
   */
  def testFilterShrinksComeFromFirstPassingTry: Property =
    for {
      seed <- genSeed.forAll
      start <- genStartSize.forAll
    } yield {
      val expected = Tree.filterChildren(firstPassingTree(genFilterBase, isEven, start, seed))(shrinkFilter(isEven))
      TTree.fromTree(3, 10, genFilterBase.filter(isEven).run(Size(start), seed)) ====
        TTree.fromTree(3, 10, expected)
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
   * to 100. Before the fix for
   * issue #80, the shrinks could be new random values, and the shrinking
   * often stopped at a larger even number.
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

  /**
   * When the generator discards, `filter` discards too, does not run the
   * predicate and does not try again.
   */
  def testFilterDiscardsWhenGenDiscards: Result = {
    val runs = scala.collection.mutable.ListBuffer.empty[Int]
    val genRecordedDiscard: Gen[Int] =
      Gen.sized { size =>
        runs += size.value
        Gen.discard[Int]
      }
    val tree = genRecordedDiscard.filter(_ => sys.error("the predicate ran")).run(Size(1), Seed.fromLong(0L))
    val (_, value) = tree.value
    Result.all(List(
      value ==== None
    , TTree.fromTree(1, 10, tree).children ==== List()
    , runs.toList ==== List(1)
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

  /** `tree` with each discarded node removed with its subtree. */
  def removeDiscards[A](tree: TTree[(Seed, Option[A])]): TTree[(Seed, Option[A])] =
    TTree(tree.value, tree.children.flatMap { child =>
      child.value match {
        case (_, Some(_)) =>
          List(removeDiscards(child))
        case (_, None) =>
          List()
      }
    })

  /**
   * `Gen.list` with a lower bound makes discarded shrinks with large subtrees.
   * With a predicate that always passes, `filter` must remove only those
   * discards, and must not search below them.
   */
  def testFilterAlwaysPassingRemovesOnlyDiscards: Result =
    Result.all((1L to 10L).toList.map { seed =>
      val gen = Gen.list(Gen.int(Range.linear(0, 10)), Range.constant(9, 9))
      val unfiltered = gen.run(Size(Size.max), Seed.fromLong(seed))
      val filtered = gen.filter(_ => true).run(Size(Size.max), Seed.fromLong(seed))
      (TTree.fromTree(3, 30, filtered) ==== removeDiscards(TTree.fromTree(3, 30, unfiltered)))
        .log(s"seed: $seed")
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
}
