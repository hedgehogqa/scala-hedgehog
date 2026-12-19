---
title: 'Integration with Minitest'
sidebar_position: 1
sidebar_label: 'Minitest'
slug: '/integration-minitest'
---
## Minitest

Scala Hedgehog provides an integration module for [minitest](https://github.com/monix/minitest). This allows you to define property-based and example-based Hedgehog tests within a minitest test suite. If you use this integration, you don't need the Scala Hedgehog sbt testing extension, because minitest runs the tests:

```scala
val hedgehogVersion = "@VERSION@"
libraryDependencies += "qa.hedgehog" %% "hedgehog-minitest" % hedgehogVersion % Test
```

For Scala.js or a cross-project, use `%%%` to select the artifact for each platform. `hedgehog-minitest` supports the JVM and Scala.js, but not Scala Native.

```scala
libraryDependencies += "qa.hedgehog" %%% "hedgehog-minitest" % hedgehogVersion % Test
```

sbt does not detect minitest by default, so add the minitest test framework to your `build.sbt` file:

```scala
testFrameworks += new TestFramework("minitest.runner.Framework")
```

Here's an example of using `hedgehog-minitest`:

```scala
import minitest.SimpleTestSuite
import hedgehog.minitest.HedgehogSupport
import hedgehog._

object ReverseTest extends SimpleTestSuite with HedgehogSupport {
  property("reverse alphabetic strings") {
    for {
      xs <- Gen.alpha.list(Range.linear(0, 100)).forAll
    } yield xs.reverse.reverse ==== xs
  }
  example("reverse hello") {
    "hello".reverse ==== "olleh"
  }
}
```

`property` and `example` take an optional second argument, a `PropertyConfig => PropertyConfig` function, which changes the configuration of that test:

```scala
import hedgehog.core.SuccessCount

property("reverse alphabetic strings", _.copy(testLimit = SuccessCount(500))) {
  for {
    xs <- Gen.alpha.list(Range.linear(0, 100)).forAll
  } yield xs.reverse.reverse ==== xs
}
```
