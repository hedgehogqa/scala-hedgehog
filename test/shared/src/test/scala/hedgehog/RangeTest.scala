package hedgehog

import hedgehog.runner._

object RangeTest extends Properties {

  def tests: List[Test] =
    List(
      example("integral", testIntegral)
    , example("reversed full Int range scales its second bound", testReversedIntRange)
    , example("reversed full Long range scales its second bound", testReversedLongRange)
    , example("double", testFractional)
    , example("long", testLong)
    , property("double should not generate values outside of the range", testDoubleWithinRange).withTests(1000)
    , example("size", testSize)
    , property("size is always within the 1-100 range", testSizeWithinRange).withTests(1000)
    , example("golden of size 1 is size 1", testGoldenOfSizeOne)
    , example("golden makes every size from 2 to 100 smaller and never less than 1", testGoldenAllSizes)
    , example("golden scales a size by the golden ratio", testGoldenScales)
    )

  def testIntegral: Result = {
    val r1 = Range.linear(Int.MinValue, Int.MaxValue)
    val r2 = Range.linear(-1, Int.MaxValue)
    Result.all(List(
      r1.bounds(Size(1))._2 ==== -2104533976
    , r1.bounds(Size(25))._2 ==== -1073741825
    , r1.bounds(Size(75))._2 ==== 1073741823
    , r1.bounds(Size(99))._2 ==== 2104533974
    , r1.bounds(Size(100))._2 ==== 2147483647
    , r2.bounds(Size(1))._2 ==== 21474835
    , r2.bounds(Size(25))._2 ==== 536870911
    , r2.bounds(Size(75))._2 ==== 1610612735
    , r2.bounds(Size(99))._2 ==== 2126008810
    , r2.bounds(Size(100))._2 ==== 2147483647
    ))
  }

  def testLong: Result = {
    val r1 = Range.linear(Long.MinValue, Long.MaxValue)
    val r2 = Range.linear(1L, Long.MaxValue)
    Result.all(List(
      r1.bounds(Size(1))._2 ==== -9038904596117680292L
      , r1.bounds(Size(25))._2 ==== -4611686018427387905L
      , r1.bounds(Size(75))._2 ==== 4611686018427387903L
      , r1.bounds(Size(99))._2 ==== 9038904596117680290L
      , r1.bounds(Size(100))._2 ==== Long.MaxValue
      , r2.bounds(Size(1))._2 ==== 92233720368547759L
      , r2.bounds(Size(25))._2 ==== 2305843009213693952L
      , r2.bounds(Size(75))._2 ==== 6917529027641081855L
      , r2.bounds(Size(99))._2 ==== 9131138316486228048L
      , r2.bounds(Size(100))._2 ==== Long.MaxValue
    ))
  }

  def testFractional: Result = {
    val r1 = Range.linearFrac(Double.MinValue, Double.MaxValue)
    Result.all(List(
      r1.bounds(Size(1))._2 ==== -1.7617392721650694E308
    , r1.bounds(Size(25))._2 ==== -8.988465674311579E307
    , r1.bounds(Size(75))._2 ==== 8.988465674311579E307
    , r1.bounds(Size(99))._2 ==== 1.7617392721650694E308
    , r1.bounds(Size(100))._2 ==== 1.7976931348623157E308
    ))
  }

  def testDoubleWithinRange: Property =
    for {
      d <- Gen.double(Range.linearFracFrom(0, Double.MinValue, Double.MaxValue)).forAll
    } yield
      Result.all(List(
        Result.assert(!d.isInfinite).log("infinite")
      , Result.assert(d >= Double.MinValue).log("min_value")
      , Result.assert(d <= Double.MaxValue).log("max_value")
      ))

  def testSize: Result = {
    Result.all(List(
      Size(-1).value ==== 99 // using modulus, not remainder
    , Size(0).value ==== 100
    , Size(1).value ==== 1
    , Size(2).value ==== 2
    , Size(99).value ==== 99
    , Size(100).value ==== 100
    , Size(101).value ==== 1
    ))
  }

  def testGoldenOfSizeOne: Result =
    Size(1).golden.value ==== 1

  def testGoldenAllSizes: Result =
    Result.all((1 to 100).toList.map { n =>
      val golden = Size(n).golden.value
      val expected =
        if (n == 1)
          Result.assert(golden == 1).log(s"expected Size(1).golden to be 1, but it was $golden")
        else
          Result.assert(golden < n).log(s"expected Size($n).golden to be < $n, but it was $golden")
      Result.all(List(
        Result.assert(golden >= 1).log(s"expected Size($n).golden to be >= 1, but it was $golden")
      , expected
      ))
    })

  def testGoldenScales: Result = {
    def smallSizes(size: Size, count: Int): List[Int] =
      List.iterate(size, count)(_.golden).map(_.value)

    Result.all(List(
      Size(100).golden.value ==== 61
    , Size(50).golden.value ==== 30
    , Size(2).golden.value ==== 1
    , smallSizes(Size(100), 11) ==== List(100, 61, 37, 22, 13, 8, 4, 2, 1, 1, 1)
    ))
  }

  def testSizeWithinRange: Property = {
    for {
      n <- sizeValueGen.forAll
        .cover(1, "too small", _ < 1)
        .cover(1, "min", _ == 1)
        .cover(9, "normal", x => x > 1 && x < 100)
        .cover(1, "max", _ == 100)
        .cover(1, "too big", _ > 100)
    } yield {
      val obtained = Size(n).value
      Result.all(List(
        Result.assert(obtained >= 1).log(s"expected size value to be >= 1, but it was $obtained")
      , Result.assert(obtained <= 100).log(s"expected size value to be <= 100, but it was $obtained")
      ))
    }
  }

  def sizeValueGen: Gen[Int] =
    for {
      n <- Gen.int(Range.linearFrom(0, -5, 5))
      i <- Gen.choice1(
          Gen.constant(n)                                          // near min
        , Gen.constant(100 - n)                                    // near max
        , Gen.int(Range.linear(1, 100))                            // normal range
        , Gen.int(Range.linearFrom(1, Int.MinValue, Int.MaxValue)) // total range
        )
    } yield i

  def testReversedIntRange: Result = {
    val r = Range.linear(Int.MaxValue, Int.MinValue)
    Result.all(List(
      r.bounds(Size(1)) ==== ((Int.MaxValue, 2104533975))
    , r.bounds(Size(50)) ==== ((Int.MaxValue, 0))
    , r.bounds(Size(100)) ==== ((Int.MaxValue, Int.MinValue))
    ))
  }

  def testReversedLongRange: Result = {
    val r = Range.linear(Long.MaxValue, Long.MinValue)
    Result.all(List(
      r.bounds(Size(1)) ==== ((Long.MaxValue, 9038904596117680291L))
    , r.bounds(Size(50)) ==== ((Long.MaxValue, 0L))
    , r.bounds(Size(100)) ==== ((Long.MaxValue, Long.MinValue))
    ))
  }
}
