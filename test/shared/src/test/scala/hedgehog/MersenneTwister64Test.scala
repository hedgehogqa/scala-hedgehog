package hedgehog

import hedgehog.random.MersenneTwister64
import hedgehog.runner._

import scala.util.{Failure, Try, Success}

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
    , property("fromBytes with a length that is a multiple of 8 is fromArray of the big-endian Longs", testFromBytesMultipleOf8)
    , property("issue #367: fromBytes uses every byte and pads the last Long with zero bytes at the end", testFromBytesUsesEveryByte)
    , example("issue #367: fromBytes with fewer than 8 bytes returns a generator", testFromBytesFewerThan8Bytes)
    , example("issue #367: the last byte changes the generator of fromBytes", testFromBytesLastByteMatters)
    , example("issue #367: fromBytes does not sign-extend a negative trailing byte", testFromBytesNegativeTrailingByte)
    , example("issue #367: fromBytes with 1 negative byte gives the key 0xFF00000000000000", testFromBytes1NegativeByte)
    , example("issue #367: fromBytes with 7 bytes pads the key with 1 zero byte at the end", testFromBytes7Bytes)
    , example("issue #367: fromBytes with 8 bytes gives 1 Long with no padding", testFromBytes8Bytes)
    , example("issue #367: fromBytes with 9 bytes gives 2 Longs and keeps a negative 9th byte", testFromBytes9Bytes)
    , example("issue #367: trailing zero bytes in the last Long do not change fromBytes", testFromBytesTrailingZeroInLastLong)
    , example("issue #367: a zero byte after a full Long changes fromBytes", testFromBytesTrailingZeroAfterFullLong)
    , example("issue #367: fromArray with an empty key throws IllegalArgumentException", testFromArrayEmptyKey)
    , example("issue #367: fromBytes with no bytes throws IllegalArgumentException", testFromBytesEmpty)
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

  private val genByte: Gen[Byte] =
    Gen.byte(Range.constant(Byte.MinValue, Byte.MaxValue))

  def testFromBytesMultipleOf8: Property =
    for {
      longCount <- Gen.int(Range.linear(1, 40)).log("longCount")
      bytes <- genByte.list(Range.singleton(longCount * 8)).log("bytes")
    } yield
      Result.assert(
        MersenneTwister64.fromBytes(bytes.toArray) === MersenneTwister64.fromArray(bigEndianLongs(bytes))
      )

  def testFromBytesUsesEveryByte: Property =
    for {
      bytes <- genByte.list(Range.linear(1, 100)).log("bytes")
        .cover(30, "length % 8 != 0", _.length % 8 != 0)
        .cover(10, "length < 8", _.length < 8)
    } yield
      Result.assert(
        MersenneTwister64.fromBytes(bytes.toArray) === MersenneTwister64.fromArray(bigEndianLongs(bytes))
      )

  def testFromBytesFewerThan8Bytes: Result =
    Result.assert(
      MersenneTwister64.fromBytes(Array[Byte](1, 2, 3)) === MersenneTwister64.fromArray(Array(0x0102030000000000L))
    )

  def testFromBytesLastByteMatters: Result = {
    val bytes = Array.fill[Byte](8)(1)
    Result.diffNamed(
      "fromBytes(bytes) and fromBytes(bytes :+ 2) should give different generators",
      MersenneTwister64.fromBytes(bytes),
      MersenneTwister64.fromBytes(bytes :+ 2.toByte)
    )((a, b) => !(a === b))
  }

  def testFromBytesNegativeTrailingByte: Result =
    Result.assert(
      MersenneTwister64.fromBytes(Array[Byte](0x01, 0xFF.toByte)) ===
        MersenneTwister64.fromArray(Array(0x01FF000000000000L))
    )

  def testFromBytes1NegativeByte: Result =
    fromBytesHasKey(Array[Byte](0xFF.toByte), Array(0xFF00000000000000L))

  def testFromBytes7Bytes: Result =
    fromBytesHasKey(Array[Byte](1, 2, 3, 4, 5, 6, 7), Array(0x0102030405060700L))

  def testFromBytes8Bytes: Result =
    fromBytesHasKey(Array[Byte](1, 2, 3, 4, 5, 6, 7, 8), Array(0x0102030405060708L))

  def testFromBytes9Bytes: Result =
    fromBytesHasKey(
      Array.fill[Byte](8)(1) :+ 0xFF.toByte,
      Array(0x0101010101010101L, 0xFF00000000000000L)
    )

  def testFromBytesTrailingZeroInLastLong: Result =
    Result.diffNamed(
      "fromBytes(Array(1)) and fromBytes(Array(1, 0)) should give the same generator",
      MersenneTwister64.fromBytes(Array[Byte](1)),
      MersenneTwister64.fromBytes(Array[Byte](1, 0))
    )(_ === _)

  def testFromBytesTrailingZeroAfterFullLong: Result = {
    val bytes = Array.fill[Byte](8)(1)
    Result.diffNamed(
      "fromBytes(bytes) and fromBytes(bytes :+ 0) should give different generators",
      MersenneTwister64.fromBytes(bytes),
      MersenneTwister64.fromBytes(bytes :+ 0.toByte)
    )((a, b) => !(a === b))
  }

  def testFromArrayEmptyKey: Result =
    throwsIllegalArgument("requirement failed: MersenneTwister64.fromArray needs a non-empty key")(
      MersenneTwister64.fromArray(Array.empty[Long])
    )

  def testFromBytesEmpty: Result =
    throwsIllegalArgument("requirement failed: MersenneTwister64.fromBytes needs at least 1 byte")(
      MersenneTwister64.fromBytes(Array.empty[Byte])
    )

  /** Packs `bytes` into big-endian `Long`s. It pads the last group with zero bytes at the end. */
  private def bigEndianLongs(bytes: List[Byte]): Array[Long] =
    bytes
      .grouped(8)
      .map(_.padTo(8, 0.toByte).foldLeft(0L)((acc, b) => (acc << 8) | (b & 0xFFL)))
      .toArray

  /** Succeeds only when `fromBytes(bytes)` is `fromArray(key)`. */
  private def fromBytesHasKey(bytes: Array[Byte], key: Array[Long]): Result =
    Result
      .assert(MersenneTwister64.fromBytes(bytes) === MersenneTwister64.fromArray(key))
      .log(s"bytes: ${bytes.mkString("[", ", ", "]")}, expected key: ${key.map(k => java.lang.Long.toHexString(k)).mkString("[", ", ", "]")}")

  /** Succeeds only when `f` throws `IllegalArgumentException` with `message`. */
  private def throwsIllegalArgument(message: String)(f: => Any): Result =
    Try(f) match {
      case Failure(e: IllegalArgumentException) =>
        e.getMessage ==== message
      case other @ (Success(_) | Failure(_)) =>
        Result.failure.log(s"Expected IllegalArgumentException($message) but got $other")
    }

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
