package hedgehog

import hedgehog.core._
import hedgehog.predef.{Identity, LazyList}
import hedgehog.runner._

/** Only for the JVM, because the test counts the frames of a stack trace. */
object TreeStackTest extends Properties {

  def tests: List[Test] =
    List(
      example("sequence of trees without children needs few stack frames for each tree", testSequenceStackFrames)
    )

  /**
   * The number of stack frames when the shrinker reads the children of the
   * last of `n` trees in a `sequence`. The other trees have no children.
   */
  def sequenceFrames(n: Int): Int = {
    val frames = scala.collection.mutable.ListBuffer.empty[Int]
    val childless = Tree(0, Identity(LazyList.nil[Tree[Int]]))
    val last = Tree(0, Identity[LazyList[Tree[Int]]] {
      frames += new Throwable().getStackTrace.length
      LazyList.nil
    })
    val _ = predef.sequence(List.fill(n - 1)(childless) :+ last).children.value
    frames.sum
  }

  /**
   * A long `sequence` of generators without shrinks must not overflow the
   * stack when the shrinker looks for the first shrink. The largest length
   * depends on the platform, so the test counts the frames for each tree. It
   * is 2 now. It was 4 when `ap` always used `Tree.append`, and then 1,300
   * generators overflowed a stack of 1 MB.
   */
  def testSequenceStackFrames: Result = {
    val (short, long) = (sequenceFrames(10), sequenceFrames(40))
    Result.all(List(
      Result.assert(short > 0).log("the children of the last tree were not read")
    , Result.assert(long - short <= 30 * 2).log(s"10 trees: $short frames, 40 trees: $long frames")
    ))
  }
}
