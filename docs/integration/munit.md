---
title: 'Integration with MUnit'
sidebar_position: 2
sidebar_label: 'MUnit'
slug: '/integration-munit'
---
## MUnit

Scala Hedgehog provides an integration module for [munit](https://scalameta.org/munit/). This allows you to define property-based Hedgehog tests within a munit test suite. If you use this integration, you don't need the Scala Hedgehog sbt testing extension, because munit runs the tests:

```scala
val hedgehogVersion = "@VERSION@"
libraryDependencies += "qa.hedgehog" %% "hedgehog-munit" % hedgehogVersion % Test
```

For Scala.js, Scala Native 0.5, or a cross-project, use `%%%` to select the artifact for each platform:

```scala
libraryDependencies += "qa.hedgehog" %%% "hedgehog-munit" % hedgehogVersion % Test
```

:::info NOTE
sbt `1.5.0` and higher detect munit by default. If you're using a lower sbt version, add the following line to your `build.sbt` file:
```scala
testFrameworks += new TestFramework("munit.Framework")
```
:::

Here's an example of using `hedgehog-munit`:

```scala
import hedgehog.munit.HedgehogSuite
import hedgehog._

class ReverseSuite extends HedgehogSuite {
  property("reverse alphabetic strings") {
    for {
      xs <- Gen.alpha.list(Range.linear(0, 100)).forAll
    } yield assertEquals(xs.reverse.reverse, xs)
  }

  test("reverse hello") {
    withMunitAssertions { assertions =>
      assertions.assertEquals("hello".reverse, "olleh")
    }
  }
}
```

`HedgehogSuite` provides `munit`-like assertions, along with all the `hedgehog.Result` methods and members, that return results in the standard hedgehog report format while satisfying munit's exception-based test failures.

Inside `HedgehogSuite`, `assertEquals` and the other assertions return a `hedgehog.Result`, so they fail a test only in a `property`. In a plain munit `test`, munit discards the returned value, so use `withMunitAssertions` to get munit's own assertions, which throw on failure.

`property` takes an optional second argument, a `PropertyConfig => PropertyConfig` function, which changes the configuration of that property:

```scala
import hedgehog.core.SuccessCount

property("reverse alphabetic strings", _.copy(testLimit = SuccessCount(500))) {
  for {
    xs <- Gen.alpha.list(Range.linear(0, 100)).forAll
  } yield assertEquals(xs.reverse.reverse, xs)
}
```
