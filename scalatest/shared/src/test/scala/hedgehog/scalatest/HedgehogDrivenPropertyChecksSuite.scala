/*
 * Copyright 2001-2026 Artima, Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * Modified for hedgehog-scalatest: ported from scalatestplus-scalacheck to Hedgehog.
 */
package hedgehog.scalatest

import hedgehog.Gen
import hedgehog.core.{DiscardCount, PropertyConfig}
import org.scalatest.exceptions.TestFailedException
import org.scalatest.funspec.AnyFunSpec
import org.scalatest.matchers.should.Matchers

class HedgehogDrivenPropertyChecksSuite
    extends AnyFunSpec
    with Matchers
    with HedgehogDrivenPropertyChecks {


  private val famousLastWords =
    Gen.element1("the", "program", "compiles", "therefore", "it", "should", "work")

  it("generator-driven property that takes 1 args, which succeeds") {
    forAll(famousLastWords) { (a: String) =>
      assert(a.length === a.length)
    }
  }

  it("generator-driven property that takes 1 args, which fails") {
    intercept[TestFailedException] {
      forAll(famousLastWords) { (a: String) =>
        assert(a.length < 0)
      }
    }
  }

  it("should report an AssertionError as a failure with the shrunk value") {
    val error = intercept[TestFailedException] {
      forAll(Gen.int(hedgehog.Range.linear(0, 100))) { (n: Int) =>
        Predef.assert(n < 10)
      }
    }
    error.getMessage should include("Falsified after")
    error.getMessage should include("AssertionError")
  }

  it("should report a NotImplementedError as a failure") {
    val error = intercept[TestFailedException] {
      forAll(famousLastWords) { (_: String) => ??? }
    }
    error.getMessage should include("Falsified after")
    error.getMessage should include("NotImplementedError")
  }

  it("should correctly convert DiscardedTestExceptions to hedgehog discarded tests") {
    val error = intercept[TestFailedException] {
      forAll(famousLastWords) { _ => whenever(false) { succeed } }
    }
    error.getMessage should include("Gave up after")
  }

  it(
    "generator-driven property that takes 1 args, which succeeds, with testLimit set to 5"
  ) {
    implicit val hedgehogConfig: PropertyConfig = PropertyConfig.default.copy(testLimit = 5)
    var i = 0
    forAll(famousLastWords) { (_: String) =>
      i += 1
      assert(i != 6)
    }
  }

  it(
    "generator-driven property that takes 1 args, which fails, with testLimit set to 5"
  ) {
    implicit val hedgehogConfig: PropertyConfig = PropertyConfig.default.copy(testLimit = 5)
    intercept[TestFailedException] {
      var i = 0
      forAll(famousLastWords) { (_: String) =>
        i += 1
        assert(i != 5)
      }
    }
  }

  it(
    "generator-driven property that takes 1 args, which fails, with discardLimit set to 1"
  ) {
    implicit val hedgehogConfig: PropertyConfig =
      PropertyConfig.default.copy(discardLimit = DiscardCount(1))

    val error = intercept[TestFailedException] {
      forAll(famousLastWords.filter(_ => false)) { (_: String) =>
        succeed
      }
    }
    error.getMessage should include("Gave up after")
  }

  it("generator-driven property that takes 2 args, which succeeds") {
    forAll(famousLastWords, famousLastWords) { (a: String, b: String) =>
      assert(a.length + b.length === (a ++ b).length)
    }
  }

  it("generator-driven property that takes 2 args, which fails") {
    intercept[TestFailedException] {
      forAll(famousLastWords, famousLastWords) { (a: String, b: String) =>
        assert(a.length + b.length < 0)
      }
    }
  }

  it(
    "generator-driven property that takes 2 args, which fails, with testLimit set to 5"
  ) {

    implicit val hedgehogConfig: PropertyConfig = PropertyConfig.default.copy(testLimit = 5)

    intercept[TestFailedException] {
      var i = 0
      forAll(famousLastWords, famousLastWords) { (_: String, _: String) =>
        i += 1
        assert(i != 5)
      }
    }
  }

  it(
    "generator-driven property that takes 2 args, which fails, with discardLimit set to 1"
  ) {
    implicit val hedgehogConfig: PropertyConfig =
      PropertyConfig.default.copy(testLimit = 5, discardLimit = DiscardCount(1))

    val error = intercept[TestFailedException] {
      var i = 0
      forAll(famousLastWords.filter(_ => false), famousLastWords) { (_: String, _: String) =>
        i += 1
        succeed
      }
    }
    error.getMessage should include("Gave up after")
  }

  it("generator-driven property that takes 3 args, which succeeds") {
    forAll(famousLastWords, famousLastWords, famousLastWords) { (a: String, b: String, c: String) =>
      assert(a.length + b.length + c.length === (a ++ b ++ c).length)
    }
  }

  it("generator-driven property that takes 3 args, which fails") {
    intercept[TestFailedException] {
      forAll(famousLastWords, famousLastWords, famousLastWords) {
        (a: String, b: String, c: String) =>
          assert(a.length + b.length + c.length < 0)
      }
    }
  }

  it(
    "generator-driven property that takes 3 args, which succeeds, with testLimit set to 5"
  ) {
    implicit val hedgehogConfig: PropertyConfig = PropertyConfig.default.copy(testLimit = 5)

    var i = 0
    forAll(famousLastWords, famousLastWords, famousLastWords) { (_: String, _: String, _: String) =>
      i += 1
      assert(i != 6)
    }
  }

  it(
    "generator-driven property that takes 3 args, which fails, with testLimit set to 5"
  ) {
    implicit val hedgehogConfig: PropertyConfig = PropertyConfig.default.copy(testLimit = 5)

    intercept[TestFailedException] {
      var i = 0
      forAll(famousLastWords, famousLastWords, famousLastWords) {
        (_: String, _: String, _: String) =>
          i += 1
          assert(i != 5)
      }
    }
  }

  it(
    "generator-driven property that takes 3 args, which fails, with discardLimit set to 1"
  ) {
    implicit val hedgehogConfig: PropertyConfig =
      PropertyConfig.default.copy(discardLimit = DiscardCount(1))

    val error = intercept[TestFailedException] {
      var i = 0
      forAll(famousLastWords.filter(_ => false), famousLastWords, famousLastWords) {
        (_: String, _: String, _: String) =>
          i += 1
          succeed
      }
    }
    error.getMessage should include("Gave up after")
  }

  it("generator-driven property that takes 4 args, which succeeds") {

    forAll(famousLastWords, famousLastWords, famousLastWords, famousLastWords) {
      (a: String, b: String, c: String, d: String) =>
        assert(a.length + b.length + c.length + d.length === (a ++ b ++ c ++ d).length)
    }
  }

  it("generator-driven property that takes 4 args, which fails") {
    intercept[TestFailedException] {
      forAll(famousLastWords, famousLastWords, famousLastWords, famousLastWords) {
        (a: String, b: String, c: String, d: String) =>
          assert(a.length + b.length + c.length + d.length < 0)
      }
    }
  }

  it(
    "generator-driven property that takes 4 args, which succeeds, with testLimit set to 5"
  ) {
    implicit val hedgehogConfig: PropertyConfig = PropertyConfig.default.copy(testLimit = 5)

    var i = 0
    forAll(famousLastWords, famousLastWords, famousLastWords, famousLastWords) {
      (_: String, _: String, _: String, _: String) =>
        i += 1
        assert(i != 6)
    }
  }

  it(
    "generator-driven property that takes 4 args, which fails, with testLimit set to 5"
  ) {
    implicit val hedgehogConfig: PropertyConfig = PropertyConfig.default.copy(testLimit = 5)

    intercept[TestFailedException] {
      var i = 0
      forAll(famousLastWords, famousLastWords, famousLastWords, famousLastWords) {
        (_: String, _: String, _: String, _: String) =>
          i += 1
          assert(i != 5)
      }
    }
  }

  it(
    "generator-driven property that takes 4 args, which fails, with discardLimit set to 1"
  ) {
    implicit val hedgehogConfig: PropertyConfig =
      PropertyConfig.default.copy(discardLimit = DiscardCount(1))

    val error = intercept[TestFailedException] {
      var i = 0
      forAll(
        famousLastWords.filter(_ => false),
        famousLastWords,
        famousLastWords,
        famousLastWords
      ) { (_: String, _: String, _: String, _: String) =>
        i += 1
        succeed
      }
    }
    error.getMessage should include("Gave up after")
  }

  it("generator-driven property that takes 5 args, which succeeds") {
    forAll(famousLastWords, famousLastWords, famousLastWords, famousLastWords, famousLastWords) {
      (a: String, b: String, c: String, d: String, e: String) =>
        assert(
          a.length + b.length + c.length + d.length + e.length === (a ++ b ++ c ++ d ++ e).length
        )
    }
  }

  it("generator-driven property that takes 5 args, which fails") {
    intercept[TestFailedException] {
      forAll(famousLastWords, famousLastWords, famousLastWords, famousLastWords, famousLastWords) {
        (a: String, b: String, c: String, d: String, e: String) =>
          assert(a.length + b.length + c.length + d.length + e.length < 0)
      }
    }
  }

  it(
    "generator-driven property that takes 5 args, which succeeds, with testLimit set to 5"
  ) {
    implicit val hedgehogConfig: PropertyConfig = PropertyConfig.default.copy(testLimit = 5)

    var i = 0
    forAll(famousLastWords, famousLastWords, famousLastWords, famousLastWords, famousLastWords) {
      (_: String, _: String, _: String, _: String, _: String) =>
        i += 1
        assert(i != 6)
    }
  }

  it(
    "generator-driven property that takes 5 args, which fails, with testLimit set to 5"
  ) {
    implicit val hedgehogConfig: PropertyConfig = PropertyConfig.default.copy(testLimit = 5)

    intercept[TestFailedException] {
      var i = 0
      forAll(famousLastWords, famousLastWords, famousLastWords, famousLastWords, famousLastWords) {
        (_: String, _: String, _: String, _: String, _: String) =>
          i += 1
          assert(i != 5)
      }
    }
  }

  it(
    "generator-driven property that takes 5 args, which fails, with default discardLimit set to 1"
  ) {
    implicit val hedgehogConfig: PropertyConfig =
      PropertyConfig.default.copy(discardLimit = DiscardCount(1))

    val error = intercept[TestFailedException] {
      var i = 0
      forAll(
        famousLastWords.filter(_ => false),
        famousLastWords,
        famousLastWords,
        famousLastWords,
        famousLastWords
      ) { (_: String, _: String, _: String, _: String, _: String) =>
        i += 1
        succeed
      }
    }
    error.getMessage should include("Gave up after")
  }

  it("generator-driven property that takes 6 args, which succeeds") {
    forAll(
      famousLastWords,
      famousLastWords,
      famousLastWords,
      famousLastWords,
      famousLastWords,
      famousLastWords
    ) { (a: String, b: String, c: String, d: String, e: String, f: String) =>
      assert(
        a.length + b.length + c.length + d.length + e.length + f.length === (a ++ b ++ c ++ d ++ e ++ f).length
      )
    }
  }

  it("generator-driven property that takes 6 args, which fails") {
    intercept[TestFailedException] {
      forAll(
        famousLastWords,
        famousLastWords,
        famousLastWords,
        famousLastWords,
        famousLastWords,
        famousLastWords
      ) { (a: String, b: String, c: String, d: String, e: String, f: String) =>
        assert(a.length + b.length + c.length + d.length + e.length + f.length < 0)
      }
    }
  }

  it(
    "generator-driven property that takes 6 args, which succeeds, with testLimit set to 5"
  ) {
    implicit val hedgehogConfig: PropertyConfig = PropertyConfig.default.copy(testLimit = 5)

    var i = 0
    forAll(
      famousLastWords,
      famousLastWords,
      famousLastWords,
      famousLastWords,
      famousLastWords,
      famousLastWords
    ) { (_: String, _: String, _: String, _: String, _: String, _: String) =>
      i += 1
      assert(i != 6)
    }
  }

  it(
    "generator-driven property that takes 6 args, which fails, with testLimit set to 5"
  ) {
    implicit val hedgehogConfig: PropertyConfig = PropertyConfig.default.copy(testLimit = 5)

    intercept[TestFailedException] {
      var i = 0
      forAll(
        famousLastWords,
        famousLastWords,
        famousLastWords,
        famousLastWords,
        famousLastWords,
        famousLastWords
      ) { (_: String, _: String, _: String, _: String, _: String, _: String) =>
        i += 1
        assert(i != 5)
      }
    }
  }

  it(
    "generator-driven property that takes 6 args, which fails, with discardLimit set to 1"
  ) {
    implicit val hedgehogConfig: PropertyConfig =
      PropertyConfig.default.copy(discardLimit = DiscardCount(1))

    val error = intercept[TestFailedException] {
      var i = 0
      forAll(
        famousLastWords.filter(_ => false),
        famousLastWords,
        famousLastWords,
        famousLastWords,
        famousLastWords,
        famousLastWords
      ) { (_: String, _: String, _: String, _: String, _: String, _: String) =>
        i += 1
        succeed
      }
    }
    error.getMessage should include("Gave up after")
  }
}
