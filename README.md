[![Release Status](https://github.com/hedgehogqa/scala-hedgehog/workflows/Release/badge.svg)](https://github.com/hedgehogqa/scala-hedgehog/actions?workflow=Release)


| Project | Maven Central | Maven Central (JS) | Maven Central (Native) |
|:-------:|:-------------:|:-------------:|:-------------:|
| hedgehog-core | [![Maven Central](https://maven-badges.sml.io/sonatype-central/qa.hedgehog/hedgehog-core_2.13/badge.svg)](https://central.sonatype.com/artifact/qa.hedgehog/hedgehog-core_2.13) | [![Maven Central](https://maven-badges.sml.io/sonatype-central/qa.hedgehog/hedgehog-core_sjs1_2.13/badge.svg)](https://central.sonatype.com/artifact/qa.hedgehog/hedgehog-core_sjs1_2.13) | [![Maven Central](https://maven-badges.sml.io/sonatype-central/qa.hedgehog/hedgehog-core_native0.5_2.13/badge.svg)](https://central.sonatype.com/artifact/qa.hedgehog/hedgehog-core_native0.5_2.13) |
| hedgehog-runner | [![Maven Central](https://maven-badges.sml.io/sonatype-central/qa.hedgehog/hedgehog-runner_2.13/badge.svg)](https://central.sonatype.com/artifact/qa.hedgehog/hedgehog-runner_2.13) | [![Maven Central](https://maven-badges.sml.io/sonatype-central/qa.hedgehog/hedgehog-runner_sjs1_2.13/badge.svg)](https://central.sonatype.com/artifact/qa.hedgehog/hedgehog-runner_sjs1_2.13) | [![Maven Central](https://maven-badges.sml.io/sonatype-central/qa.hedgehog/hedgehog-runner_native0.5_2.13/badge.svg)](https://central.sonatype.com/artifact/qa.hedgehog/hedgehog-runner_native0.5_2.13) |
| hedgehog-sbt | [![Maven Central](https://maven-badges.sml.io/sonatype-central/qa.hedgehog/hedgehog-sbt_2.13/badge.svg)](https://central.sonatype.com/artifact/qa.hedgehog/hedgehog-sbt_2.13) | [![Maven Central](https://maven-badges.sml.io/sonatype-central/qa.hedgehog/hedgehog-sbt_sjs1_2.13/badge.svg)](https://central.sonatype.com/artifact/qa.hedgehog/hedgehog-sbt_sjs1_2.13) | [![Maven Central](https://maven-badges.sml.io/sonatype-central/qa.hedgehog/hedgehog-sbt_native0.5_2.13/badge.svg)](https://central.sonatype.com/artifact/qa.hedgehog/hedgehog-sbt_native0.5_2.13) |
| hedgehog-minitest | [![Maven Central](https://maven-badges.sml.io/sonatype-central/qa.hedgehog/hedgehog-minitest_2.13/badge.svg)](https://central.sonatype.com/artifact/qa.hedgehog/hedgehog-minitest_2.13) | [![Maven Central](https://maven-badges.sml.io/sonatype-central/qa.hedgehog/hedgehog-minitest_sjs1_2.13/badge.svg)](https://central.sonatype.com/artifact/qa.hedgehog/hedgehog-minitest_sjs1_2.13) | - |
| hedgehog-munit | [![Maven Central](https://maven-badges.sml.io/sonatype-central/qa.hedgehog/hedgehog-munit_2.13/badge.svg)](https://central.sonatype.com/artifact/qa.hedgehog/hedgehog-munit_2.13) | [![Maven Central](https://maven-badges.sml.io/sonatype-central/qa.hedgehog/hedgehog-munit_sjs1_2.13/badge.svg)](https://central.sonatype.com/artifact/qa.hedgehog/hedgehog-munit_sjs1_2.13) | [![Maven Central](https://maven-badges.sml.io/sonatype-central/qa.hedgehog/hedgehog-munit_native0.5_2.13/badge.svg)](https://central.sonatype.com/artifact/qa.hedgehog/hedgehog-munit_native0.5_2.13) |
| hedgehog-scalatest | [![Maven Central](https://maven-badges.sml.io/sonatype-central/qa.hedgehog/hedgehog-scalatest_2.13/badge.svg)](https://central.sonatype.com/artifact/qa.hedgehog/hedgehog-scalatest_2.13) | [![Maven Central](https://maven-badges.sml.io/sonatype-central/qa.hedgehog/hedgehog-scalatest_sjs1_2.13/badge.svg)](https://central.sonatype.com/artifact/qa.hedgehog/hedgehog-scalatest_sjs1_2.13) | [![Maven Central](https://maven-badges.sml.io/sonatype-central/qa.hedgehog/hedgehog-scalatest_native0.5_2.13/badge.svg)](https://central.sonatype.com/artifact/qa.hedgehog/hedgehog-scalatest_native0.5_2.13) |

> Hedgehog will eat all your bugs.

<img src="https://github.com/hedgehogqa/haskell-hedgehog/raw/master/img/hedgehog-logo.png" width="307" align="right"/>

# Please visit [https://hedgehogqa.github.io/scala-hedgehog](https://hedgehogqa.github.io/scala-hedgehog)

[Hedgehog](http://hedgehog.qa/) is a modern property-based testing
system, in the spirit of QuickCheck (and ScalaCheck). Hedgehog uses integrated shrinking,
so shrinks obey the invariants of generated values by construction.
