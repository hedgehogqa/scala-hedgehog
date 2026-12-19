---
id: 'getting-started'
title: 'Getting Started'
sidebar_position: 1
sidebar_label: 'Getting Started'
slug: '/getting-started'
---

## Getting Started

Documentation assumes that the build tool used is [sbt](https://www.scala-sbt.org/).

Hedgehog is also supported for Gradle by the
[Gradle multi-backend Scala plugin](https://github.com/dubinsky/scalajs-gradle). 

### SBT Binary Dependency

In your `build.sbt`, add the following `libraryDependencies`.

```scala
val hedgehogVersion = "@VERSION@"

libraryDependencies ++= Seq(
  "qa.hedgehog" %% "hedgehog-core" % hedgehogVersion,
  "qa.hedgehog" %% "hedgehog-runner" % hedgehogVersion,
  "qa.hedgehog" %% "hedgehog-sbt" % hedgehogVersion
).map(_ % Test)

```

For Scala.js, Scala Native, or a cross-project, use `%%%` to select the artifact for each platform:

```scala
libraryDependencies ++= Seq(
  "qa.hedgehog" %%% "hedgehog-core" % hedgehogVersion,
  "qa.hedgehog" %%% "hedgehog-runner" % hedgehogVersion,
  "qa.hedgehog" %%% "hedgehog-sbt" % hedgehogVersion
).map(_ % Test)
```

> Supported Scala Versions: @SUPPORTED_SCALA_VERSIONS@

### SBT Source Dependency

This project can be added as an SBT [subproject](https://www.scala-sbt.org/1.x/docs/Multi-Project.html).

```scala
// This can also be a branch name, like 'master'`, if you want to live on the edge
val hedgehogVersion = "${COMMIT}"
val hedgehogUri = uri("https://github.com/hedgehogqa/scala-hedgehog.git#" + hedgehogVersion)

lazy val root =
  (project in file("."))
    .dependsOn(ProjectRef(hedgehogUri, "coreJVM"))
    .dependsOn(ProjectRef(hedgehogUri, "runnerJVM"))
    .dependsOn(ProjectRef(hedgehogUri, "sbtTestJVM"))
```

The modules are cross-projects, so each platform has its own project ID. For Scala.js, use `coreJS`, `runnerJS` and `sbtTestJS`. For Scala Native, use `coreNative`, `runnerNative` and `sbtTestNative`.

NOTE: Depending on your scala version(s) SBT might [not resolve](https://github.com/sbt/sbt/issues/2901).

### SBT Testing

Scala Hedgehog comes with a _very_ primitive runner interface, and supports the
[SBT testing extension](https://www.scala-sbt.org/1.x/docs/Testing.html#Using+Extensions).

:::info NOTE
If you're using sbt version `1.9.0` or **lower**, you need to add the following line to your `build.sbt` file:
```scala
testFrameworks += TestFramework("hedgehog.sbt.Framework")
```
:::

:::info NOTE
For sbt version `1.9.1` or **higher**, this step is not necessary, as [Hedgehog is supported by default](https://github.com/sbt/sbt/pull/7287).
:::

### IntelliJ

The IntelliJ scala plugin only has
[hard-coded support for the most popular test frameworks](https://github.com/JetBrains/intellij-scala/tree/idea183.x/scala/runners/src/org/jetbrains/plugins/scala/testingSupport).
While Hedgehog is obviously not included in that list, an may never  be, by extending the runner
`Properties` tests can be run as an application (as `Properties` includes a handy `main` function).
NOTE: This requires the test to be an `object` and _not_ a `class`.

## Example

See the [examples](https://github.com/hedgehogqa/scala-hedgehog/tree/master/example/shared/src/main/scala/hedgehog/examples/) module for working versions.

```scala
import hedgehog._
import hedgehog.runner._

object PropertyTest extends Properties {

  def tests: List[Test] =
    List(
      property("reverse", testReverse)
    )

  def testReverse: Property =
    for {
      xs <- Gen.alpha.list(Range.linear(0, 100)).forAll
    } yield xs.reverse.reverse ==== xs
}
```

## Guides

[Guides](../guides/guides.md)

