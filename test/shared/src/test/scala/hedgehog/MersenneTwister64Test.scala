package hedgehog

import hedgehog.random.MersenneTwister64
import hedgehog.runner._

object MersenneTwister64Test extends Properties {

  def tests: List[Test] =
    List(
      property("generators with equal states have equal hashCodes", testEqualStatesHashEqually).withTests(500)
    , example("issue #308: differently-seeded generators do not share a hashCode", testDistinctSeedsHashDistinctly)
    , example("advancing a generator changes its hashCode", testAdvancedGeneratorHashesDistinctly)
    , example("issue #337: fromSeed(5489) gives the MT19937-64 reference outputs", testFromSeed5489MatchesReference)
    , example("issue #337: fromSeed(42) gives the MT19937-64 reference outputs", testFromSeed42MatchesReference)
    , example("issue #337: standard(5489) gives the MT19937-64 reference outputs", testStandardMatchesReference)
    , example("issue #337: fromArray gives the MT19937-64 init_by_array64 reference outputs", testFromArrayMatchesReference)
    )

  def testEqualStatesHashEqually: Property =
    for {
      seed <- Gen.long(Range.linearFrom(0L, Long.MinValue, Long.MaxValue)).log("seed")
      // 400 crosses the block-regeneration boundary at 312
      steps <- Gen.frequency1(
          70 -> Gen.int(Range.linear(0, 311)),
          30 -> Gen.int(Range.linear(312, 400)),
        ).log("steps")
        .cover(60, "0 <= steps < 312", steps => steps >= 0 && steps < 312)
        .cover(20, "312 <= steps <= 400", steps => steps >= 312 && steps <= 400)
    } yield {
      val g1 = advance(MersenneTwister64.fromSeed(seed), steps)
      val g2 = advance(MersenneTwister64.fromSeed(seed), steps)
      Result.all(List(
        Result.assert(g1 === g2).log(
          s"""generators built identically should be equal
             |    g1=$g1
             |    g2=$g2
             |""".stripMargin)
      , (g1.hashCode ==== g2.hashCode)
          .log(
            s"""g1.hashCode should be equal to g2.hashCode.
               |  ⎬ g1.hashCode=${g1.hashCode}
               |  ⎩ g2.hashCode=${g2.hashCode}
               |""".stripMargin)
      , (g1.## ==== g2.##)
          .log(
            s"""g1.## should be equal to g2.##.
               |  ⎬ g1.##=${g1.##}
               |  ⎩ g2.##=${g2.##}
               |""".stripMargin)
      ))
    }

  def testDistinctSeedsHashDistinctly: Result = {
    val seeds = List(0L, 1L, -1L, 42L, 9999L, Long.MinValue, Long.MaxValue)
    val hashes = seeds.map(seed => MersenneTwister64.fromSeed(seed).hashCode)
    hashes.distinct.length ==== seeds.length
  }

  def testAdvancedGeneratorHashesDistinctly: Result = {
    /* Past the initial regeneration, states within a block share the same state
     * array and differ only in mti, so this fails for any hash of mt0 alone.
     */
    val g1 = MersenneTwister64.fromSeed(42L).next
    val g2 = g1.next
    Result.diffNamed(
      "hashCode should change when only mti differs",
      g1.hashCode,
      g2.hashCode
    )(_ != _)
  }

  /* The expected values come from the MT19937-64 C reference (mt19937-64.c by
   * Takuji Nishimura and Makoto Matsumoto), printed as signed 64-bit integers.
   * Each map is "1-based output position -> output".
   */
  private val Seed5489Reference: Map[Int, Long] = Map(
      1 -> -3932459287431434586L
    , 2 -> 4620546740167642908L
    , 3 -> -5337173792191653896L
    // the first output after the second block regeneration
    , 313 -> 6776537281339823025L
    // 9981545732273789042 as an unsigned 64-bit integer
    , 10000 -> -8465198341435762574L
    )

  private val Seed42Reference: Map[Int, Long] = Map(
      1 -> -4516583221451431210L
    , 2 -> -6658695496206056792L
    , 1000 -> 3828873268105487008L
    )

  /* init_by_array64({0x12345, 0x23456, 0x34567, 0x45678}). The first output is
   * the first value in mt19937-64.out.txt from the reference.
   */
  private val ArrayReference: Map[Int, Long] = Map(
      1 -> 7266447313870364031L
    , 2 -> 4946485549665804864L
    , 1000 -> 994412663058993407L
    )

  def testFromSeed5489MatchesReference: Result =
    outputsAt(MersenneTwister64.fromSeed(5489L), Seed5489Reference.keySet) ==== Seed5489Reference

  def testFromSeed42MatchesReference: Result =
    outputsAt(MersenneTwister64.fromSeed(42L), Seed42Reference.keySet) ==== Seed42Reference

  def testStandardMatchesReference: Result =
    outputsAt(MersenneTwister64.standard(5489L), Seed5489Reference.keySet) ==== Seed5489Reference

  def testFromArrayMatchesReference: Result =
    outputsAt(
      MersenneTwister64.fromArray(Array(0x12345L, 0x23456L, 0x34567L, 0x45678L)),
      ArrayReference.keySet
    ) ==== ArrayReference

  /** Returns the outputs of `nextLong` at the given 1-based positions. */
  private def outputsAt(g: MersenneTwister64, positions: Set[Int]): Map[Int, Long] = {
    @annotation.tailrec
    def loop(g: MersenneTwister64, position: Int, acc: Map[Int, Long]): Map[Int, Long] =
      if (position > positions.max) acc
      else {
        val (next, x) = g.nextLong
        loop(next, position + 1, if (positions.contains(position)) acc + (position -> x) else acc)
      }
    loop(g, 1, Map.empty)
  }

  @annotation.tailrec
  private def advance(g: MersenneTwister64, steps: Int): MersenneTwister64 =
    if (steps <= 0) g else advance(g.next, steps - 1)

}
