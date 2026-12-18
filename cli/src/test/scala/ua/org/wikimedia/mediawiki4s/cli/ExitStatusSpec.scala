package ua.org.wikimedia.mediawiki4s.cli

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class ExitStatusSpec extends AnyFlatSpec with Matchers:

  "ExitStatus" should "carry the documented process exit codes" in {
    ExitStatus.Ok.code shouldBe 0
    ExitStatus.Failed.code shouldBe 1
    ExitStatus.Usage.code shouldBe 2
    ExitStatus.Transport.code shouldBe 3
    ExitStatus.Interrupted.code shouldBe 130
    ExitStatus.Terminated.code shouldBe 143
  }
