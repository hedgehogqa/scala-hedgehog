ThisBuild / organization := "qa.hedgehog"
ThisBuild / developers := List(
  Developer("charleso", "Charles O'Farrell", "charleso@gmail.com", url("https://github.com/charleso")),
)
ThisBuild / homepage := Some(url("https://hedgehogqa.github.io/scala-hedgehog/"))
ThisBuild / scmInfo := Some(
  ScmInfo(
    url("https://github.com/hedgehogqa/scala-hedgehog"),
    "scm:git@github.com:hedgehogqa/scala-hedgehog.git",
  ),
)

ThisBuild / scalaVersion := props.ProjectScalaVersion
ThisBuild / crossScalaVersions := props.CrossScalaVersions
ThisBuild / licenses := List("Apache-2.0" -> url("https://opensource.org/licenses/Apache-2.0"))

lazy val hedgehog = Project(
  id = "hedgehog",
  base = file("."),
)
  .settings(standardSettings)
  .settings(noPublish)
  .aggregate(
    coreJVM, coreJS, coreNative,
    runnerJVM, runnerJS, runnerNative,
    sbtTestJVM, sbtTestJS, sbtTestNative,
    testJVM, testJS, testNative,
    exampleJVM, exampleJS,
    minitestJVM, minitestJS,
    munitJVM, munitJS, munitNative,
    scalatestJVM, scalatestJS, scalatestNative
  )

lazy val core = crossProject(JVMPlatform, JSPlatform, NativePlatform)
  .in(file("core"))
  .settings(
    standardSettings ++ Seq(
      name := "hedgehog-core",
      /* Required only to compile the Scala 2 `SourcePos` macro. `Provided` keeps it off
       * downstream compile classpaths, and avoids leaking a `scalaVersion`-pinned
       * transitive dependency. Scala 3 needs nothing: `inline` is built into the language.
       */
      libraryDependencies ++= (
        if (scalaVersion.value.startsWith("3."))
          Seq.empty[ModuleID]
        else
          Seq("org.scala-lang" % "scala-reflect" % scalaVersion.value % Provided)
      ),
    ),
  )
lazy val coreJVM = core.jvm
lazy val coreJS = core.js
lazy val coreNative = core.native.settings(nativeSettings)

lazy val example = crossProject(JVMPlatform, JSPlatform)
  .in(file("example"))
  .settings(
    standardSettings ++ noPublish ++ Seq(
      name := "hedgehog-example",
    ),
  )
  .dependsOn(core, runner, sbtTest)
lazy val exampleJVM = example.jvm
lazy val exampleJS = example.js

lazy val runner = crossProject(JVMPlatform, JSPlatform, NativePlatform)
  .in(file("runner"))
  .settings(
    standardSettings ++ Seq(
      name := "hedgehog-runner",
    ) ++ Seq(
      libraryDependencies ++= Seq(
        ("org.portable-scala" %%% "portable-scala-reflect" % props.PortableScalaReflectVersion)
          .cross(CrossVersion.for3Use2_13),
      ),
    ),
  )
  .dependsOn(core)
lazy val runnerJVM = runner.jvm
lazy val runnerJS = runner.js
lazy val runnerNative = runner.native.settings(nativeSettings)

lazy val sbtTest = crossProject(JVMPlatform, JSPlatform, NativePlatform)
  .in(file("sbt-test"))
  .settings(
    standardSettings ++ Seq(
      name := "hedgehog-sbt",
      libraryDependencies +=
        ("org.portable-scala" %%% "portable-scala-reflect" % props.PortableScalaReflectVersion)
          .cross(CrossVersion.for3Use2_13),
    ),
  )
  .jvmSettings(
    libraryDependencies +=
      "org.scala-sbt" % "test-interface" % "1.0",
  )
  .jsSettings(
    libraryDependencies +=
      ("org.scala-js" %% "scalajs-test-interface" % "1.18.2")
        .cross(CrossVersion.for3Use2_13),
  )
  .nativeSettings(
    libraryDependencies += "org.scala-native" %%% "test-interface-sbt-defs" % nativeVersion
  )
  .dependsOn(core, runner)
lazy val sbtTestJVM = sbtTest.jvm
lazy val sbtTestJS = sbtTest.js
lazy val sbtTestNative = sbtTest.native.settings(nativeSettings)

lazy val minitest = crossProject(JVMPlatform, JSPlatform)
  .in(file("minitest"))
  .settings(
    standardSettings ++ Seq(
      name := "hedgehog-minitest",
    ) ++ Seq(
      libraryDependencies ++= Seq(
        ("org.portable-scala" %%% "portable-scala-reflect" % props.PortableScalaReflectVersion)
          .cross(CrossVersion.for3Use2_13),
      ) ++ Seq("io.monix" %%% "minitest" % props.MinitestVersion),
    ) ++ Seq(
      testFrameworks += TestFramework("minitest.runner.Framework"),
    ),
  )
  .dependsOn(runner)
lazy val minitestJVM = minitest.jvm
lazy val minitestJS = minitest.js

lazy val munit = crossProject(JVMPlatform, JSPlatform, NativePlatform)
  .in(file("munit"))
  .settings(
    standardSettings ++ Seq(
      name := "hedgehog-munit",
      libraryDependencies ++= Seq("org.scalameta" %%% "munit" % props.MunitVersion)
    )
  )
  .dependsOn(runner)

lazy val munitJVM = munit.jvm
lazy val munitJS = munit.js
lazy val munitNative = munit.native.settings(nativeSettings)

lazy val scalatest = crossProject(JVMPlatform, JSPlatform, NativePlatform)
  .in(file("scalatest"))
  .settings(
    standardSettings ++ Seq(
      name := "hedgehog-scalatest",
      libraryDependencies ++= Seq(
        "org.scalatest" %%% "scalatest-core" % props.ScalatestVersion,
        "org.scalatest" %%% "scalatest-funspec" % props.ScalatestVersion % Test,
        "org.scalatest" %%% "scalatest-shouldmatchers" % props.ScalatestVersion % Test
      )
    )
  )
  .dependsOn(runner, core)

lazy val scalatestJVM = scalatest.jvm
lazy val scalatestJS = scalatest.js
lazy val scalatestNative =scalatest.native.settings(nativeSettings)

lazy val test = crossProject(JVMPlatform, JSPlatform, NativePlatform)
  .settings(
    standardSettings ++ noPublish ++ Seq(
      name := "hedgehog-test",
    ),
  )
  .dependsOn(core, runner, sbtTest)
lazy val testJVM = test.jvm
lazy val testJS = test.js
lazy val testNative = test.native.settings(nativeSettings)

lazy val docs = (project in file("generated-docs"))
  .enablePlugins(MdocPlugin, DocusaurPlugin, ScalaUnidocPlugin)
  .settings(
    scalaVersion := props.ProjectScalaVersion,
    scalacOptions ++= Seq("-language:experimental.macros"),
    name := "docs",
    addCompilerPlugin("org.typelevel" %% "kind-projector" % "0.13.4" cross CrossVersion.full),
    mdocVariables := Map(
      "VERSION" -> {
        import sys.process._
        val isCi = sys.env.get("CI").flatMap(ci => scala.util.Try(ci.toBoolean).toOption).getOrElse(false)
        val _ = if (isCi) "git fetch --tags".! else 0
        val tag = "git rev-list --tags --max-count=1".!!.trim
        s"git describe --tags $tag".!!.trim.stripPrefix("v")
      },
      "SUPPORTED_SCALA_VERSIONS" -> {
        val versions = props
          .CrossScalaVersions
          .map { scalaVersion =>
            scalaVersion.split("\\.") match {
              case Array("3", "0", _) => "3"
              case Array("3", mn, _) => s"3.$mn+"
              case _ => CrossVersion.binaryScalaVersion(scalaVersion)
            }
          }
          .map(v => s"`$v`")
        if (versions.length > 1)
          s"${versions.init.mkString(", ")} and ${versions.last}"
        else
          versions.mkString
      },
    ),
    gitHubPagesPublishRequestTimeout := 60.seconds,
    docusaurDir := (ThisBuild / baseDirectory).value / "website",
    docusaurBuildDir := docusaurDir.value / "build",
    ScalaUnidoc / unidoc / unidocProjectFilter := inProjects(coreJVM, runnerJVM, exampleJVM, minitestJVM, munitJVM, scalatestJVM),
    ScalaUnidoc / unidoc / target := docusaurDir.value / "static" / "api",
    cleanFiles += (ScalaUnidoc / unidoc / target).value,
    docusaurBuild := docusaurBuild.dependsOn(Compile / unidoc).value,
  )
  .settings(noPublish)
  .dependsOn(coreJVM, runnerJVM, exampleJVM, minitestJVM, munitJVM, scalatestJVM)

lazy val compilationSettings = Seq(
  maxErrors := 10,
  Compile / scalacOptions ++=
    (if (scalaVersion.value.startsWith("3.")) {
      Seq(
        "-deprecation",
        "-unchecked",
        "-feature",
        "-Xfatal-warnings",
        "-Ykind-projector",
        "-language:" + List(
          "dynamics",
          "existentials",
          "higherKinds",
          "reflectiveCalls",
          "experimental.macros",
          "implicitConversions",
        ).mkString(",")
      )
    } else {
      Seq(
        "-deprecation",
        "-unchecked",
        "-feature",
        "-language:_",
        "-Ywarn-value-discard",
        "-Xlint",
        "-Xfatal-warnings",
      ) ++ (
        CrossVersion.partialVersion(scalaVersion.value) match {
          case Some((2, 13)) =>
            Seq.empty
          case _ =>
            Seq("-Yno-adapted-args", "-Ywarn-unused-import")
        }
        )
    }),
  Compile / console / scalacOptions := Seq("-language:_", "-feature"),
  Test / console / scalacOptions := Seq("-language:_", "-feature"),
  Compile / unmanagedSourceDirectories ++= {
    (Compile / unmanagedSourceDirectories).value.map { dir =>
      CrossVersion.partialVersion(scalaVersion.value) match {
        case Some((2, 13)) | Some((3, _)) =>
          file(dir.getParent + "/scala-2.13+")
        case _ =>
          file(dir.getParent + "/scala-2.13-")
      }
    }
  },
  libraryDependencies ++= (
    if (scalaVersion.value.startsWith("3."))
      Seq.empty[ModuleID]
    else
      Seq(
        compilerPlugin("org.typelevel" %% "kind-projector" % "0.13.4" cross CrossVersion.full),
      )
    ),
)

lazy val props = new {
  val ProjectScalaVersion = "2.13.18"
  val CrossScalaVersions = Seq("2.12.20", ProjectScalaVersion, "3.3.5")

  val PortableScalaReflectVersion = "1.1.3"

  val MinitestVersion = "2.9.6"

  val MunitVersion = "1.1.0"

  val ScalatestVersion = "3.2.20"
}

lazy val projectSettings: Seq[Setting[_]] = Seq(
  name := "hedgehog",
  run / fork := true,
  licenses := List("Apache-2.0" -> url("https://opensource.org/licenses/Apache-2.0")),
)

lazy val standardSettings: Seq[Setting[_]] = Seq(
  Defaults.coreDefaultSettings,
  projectSettings,
  compilationSettings,
).flatten

lazy val nativeSettings: SettingsDefinition = List(
  Test / fork := false
)

lazy val noPublish = Seq(
  publish := {},
  publishLocal := {},
  publishArtifact := false,
  publish / skip := true,
)
