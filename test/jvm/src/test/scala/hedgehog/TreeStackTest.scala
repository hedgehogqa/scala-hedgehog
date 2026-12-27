package hedgehog

import hedgehog.core._
import hedgehog.predef.{Identity, LazyList}
import hedgehog.runner._

/** Only for the JVM, because the test counts the frames of a stack trace. */
object TreeStackTest extends Properties {

  def tests: List[Test] =
    List(
      example("sequence of trees without children needs few stack frames for each tree", testSequenceStackFrames)
    , example("flatMap of trees without children needs few stack frames for each tree", testFlatMapStackFrames)
    )

  def childless: Tree[Int] =
    Tree(0, Identity(LazyList.nil[Tree[Int]]))

  /**
   * The number of stack frames when the shrinker reads the children of `last`.
   * `join` puts `last` in a tree with other trees that have no children.
   */
  def framesOf[A](join: Tree[Int] => Tree[A]): Int = {
    val frames = scala.collection.mutable.ListBuffer.empty[Int]
    val last = Tree(0, Identity[LazyList[Tree[Int]]] {
      frames += new Throwable().getStackTrace.length
      LazyList.nil
    })
    val _ = join(last).children.value
    frames.sum
  }

  def sequenceFrames(n: Int): Int =
    framesOf(last => predef.sequence(List.fill(n - 1)(childless) :+ last))

  def flatMapFrames(n: Int): Int =
    framesOf(last => (1 until n).foldLeft(last)((tree, _) => childless.flatMap(_ => tree)))

  /** The frames for 30 more trees must be at most `limit` for each tree. */
  def checkFrames(short: Int, long: Int, limit: Int): Result =
    Result.all(List(
      Result.assert(short > 0).log("the children of the last tree were not read")
    , Result.assert(long - short <= 30 * limit).log(s"10 trees: $short frames, 40 trees: $long frames")
    ))

  /**
   * A long `sequence` of generators without shrinks must not overflow the
   * stack when the shrinker looks for the first shrink. The largest length
   * depends on the platform, so the test counts the frames for each tree. It
   * is 2 now. It was 4 when `ap` always used `Tree.append`, and then 1,300
   * generators overflowed a stack of 1 MB.
   */
  def testSequenceStackFrames: Result =
    checkFrames(sequenceFrames(10), sequenceFrames(40), 2)

  /**
   * The same for a chain of `flatMap` calls. The number for each tree is 3 now.
   * It was 5 when `bind` always used `Tree.append`.
   */
  def testFlatMapStackFrames: Result =
    checkFrames(flatMapFrames(10), flatMapFrames(40), 3)
}
