package ua.org.wikimedia.mediawiki4s.api

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.concurrent.duration.*

class RetryPolicySpec extends AnyFlatSpec with Matchers:

  "backoff" should "double from initialDelay and stop at maxDelay" in {
    (1 to 7).map(RetryPolicy().backoff) shouldBe Seq(5, 10, 20, 40, 80, 120, 120).map(_.seconds)
    RetryPolicy().backoff(1000) shouldBe 120.seconds
  }

  "RetryPolicy" should "require at least one attempt" in {
    an[IllegalArgumentException] should be thrownBy RetryPolicy(maxAttempts = 0)
    RetryPolicy(maxAttempts = 1).maxAttempts shouldBe 1
  }
