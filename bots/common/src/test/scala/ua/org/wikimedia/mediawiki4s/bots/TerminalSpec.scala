package ua.org.wikimedia.mediawiki4s.bots

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class TerminalSpec extends AnyFlatSpec with Matchers:

  "Terminal" should "refuse to start without a console, as a usage error" in {
    val refused = intercept[UsageError](Terminal.of(null))
    refused.getMessage should include("console")
  }
