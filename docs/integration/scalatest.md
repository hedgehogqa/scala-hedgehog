---
title: 'Integration with ScalaTest'
sidebar_position: 3
sidebar_label: 'ScalaTest'
slug: '/integration-scalatest'
---
## ScalaTest

Scala Hedgehog provides an integration module for [ScalaTest](https://www.scalatest.org/). It lets you check Hedgehog properties in any ScalaTest style. If you use this integration, you don't need the Scala Hedgehog sbt testing extension, because ScalaTest runs the tests:

```scala
val hedgehogVersion = "@VERSION@"
libraryDependencies += "qa.hedgehog" %% "hedgehog-scalatest" % hedgehogVersion % Test
```

For Scala.js, Scala Native, or a cross-project, use `%%%` to select the artifact for each platform:

```scala
libraryDependencies += "qa.hedgehog" %%% "hedgehog-scalatest" % hedgehogVersion % Test
```

`hedgehog-scalatest` depends only on `scalatest-core`. Add the ScalaTest style and matchers modules that your tests use, for example:

```scala
libraryDependencies ++= Seq(
  "org.scalatest" %%% "scalatest-funsuite" % scalatestVersion % Test,
  "org.scalatest" %%% "scalatest-shouldmatchers" % scalatestVersion % Test,
)
```

The module has 2 traits:

* `hedgehog.scalatest.HedgehogSupport` checks a Hedgehog `Property` and turns the result into a ScalaTest `Assertion`.
* `hedgehog.scalatest.HedgehogDrivenPropertyChecks` gives ScalaTest-style `forAll` methods that take Hedgehog generators.

### `HedgehogSupport`

`check` runs a `Property`. When the property fails, `check` throws a `TestFailedException` with the Hedgehog report and the seed.

```scala
import hedgehog._
import hedgehog.scalatest.HedgehogSupport
import org.scalatest.funsuite.AnyFunSuite

class ReverseSuite extends AnyFunSuite with HedgehogSupport {
  test("reverse alphabetic strings") {
    check {
      for {
        xs <- Gen.alpha.list(Range.linear(0, 100)).forAll
      } yield xs.reverse.reverse ==== xs
    }
  }
}
```

`check` also accepts a `hedgehog.runner.Test`, for example one that `hedgehog.runner.property` or `hedgehog.runner.example` creates.

### `HedgehogDrivenPropertyChecks`

`forAll` takes 1 to 6 generators, or 1 to 6 `PropertyT` values, and a function that uses ScalaTest assertions or matchers. When the function throws, `forAll` reports a failure, and Hedgehog shrinks the generated values. `whenever` discards the generated values that do not meet a condition.

```scala
import hedgehog._
import hedgehog.scalatest.HedgehogDrivenPropertyChecks
import org.scalatest.funsuite.AnyFunSuite
import org.scalatest.matchers.should.Matchers

class AbsSuite extends AnyFunSuite with HedgehogDrivenPropertyChecks with Matchers {
  test("abs is not negative") {
    forAll(Gen.int(Range.linear(-1000, 1000))) { n =>
      n.abs should be >= 0
    }
  }

  test("division by a non-zero number") {
    val ints = Gen.int(Range.linear(-1000, 1000))
    forAll(ints, ints) { (n, d) =>
      whenever(d != 0) {
        (n / d) * d + (n % d) shouldBe n
      }
    }
  }
}
```

### Configuration

Both traits use the implicit `hedgehogConfig`, which is `PropertyConfig.default`. Override it to change the configuration for all the tests in a suite:

```scala
import hedgehog.core.{PropertyConfig, SuccessCount}

class ReverseSuite extends AnyFunSuite with HedgehogSupport {
  override implicit def hedgehogConfig: PropertyConfig =
    PropertyConfig.default.copy(testLimit = SuccessCount(500))
}
```

To change it for one test, declare a local implicit value with the same name, `hedgehogConfig`. On Scala 2, a local implicit value with another name is ambiguous with the inherited `hedgehogConfig` and does not compile.

```scala
test("reverse alphabetic strings") {
  implicit val hedgehogConfig: PropertyConfig =
    PropertyConfig.default.copy(testLimit = SuccessCount(500))
  check {
    for {
      xs <- Gen.alpha.list(Range.linear(0, 100)).forAll
    } yield xs.reverse.reverse ==== xs
  }
}
```
