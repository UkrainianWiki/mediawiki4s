package ua.org.wikimedia.mediawiki4s.bots.popular

import java.io.{IOException, UncheckedIOException}
import java.nio.file.AccessDeniedException

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.ApiError
import ua.org.wikimedia.mediawiki4s.bots.MessagesNotRead
import ua.org.wikimedia.mediawiki4s.cli.UsageError
import ua.org.wikimedia.mediawiki4s.dumps.DumpError
import ua.org.wikimedia.mediawiki4s.pageviews.PageviewsError

class RunFailureSpec extends AnyFlatSpec with Matchers:

  "of" should "tell a usage error with its suggestions" in {
    RunFailure.of(UsageError("--wiki is wrong", Vector("xx.wiki"))) shouldBe
      RunFailure.Usage("--wiki is wrong, did you mean xx.wiki?")
  }

  it should "tell the dumps' and the page views' errors by their own message" in {
    RunFailure.of(DumpError.Http(503, "https://example.org/dump")) shouldBe
      RunFailure.Failed("HTTP 503 from https://example.org/dump")
    RunFailure.of(PageviewsError.Http(404, "https://example.org/views")) shouldBe
      RunFailure.Failed("HTTP 404 from https://example.org/views")
  }

  it should "name the file of the bot's texts that cannot be read" in {
    RunFailure.of(MessagesNotRead("uk.json", None)) shouldBe
      RunFailure.Failed("the bot's file of texts is missing or broken: i18n/uk.json")
  }

  it should "tell a file's failure without its message" in {
    RunFailure.of(IOException("/a/private/path")) shouldBe
      RunFailure.Failed("a file could not be read or written: IOException")
  }

  it should "name the file that the system refused, also from within a stream of files" in {
    val refused = AccessDeniedException("/public/dumps/public/file.bz2")
    val told = RunFailure.Failed(
      "a file could not be read or written: /public/dumps/public/file.bz2 (AccessDeniedException)"
    )
    RunFailure.of(refused) shouldBe told
    RunFailure.of(UncheckedIOException(refused)) shouldBe told
  }

  it should "tell anything else by its class and code only" in {
    val failure = RunFailure.of(ApiError("ratelimited", "Too many requests from /a/path"))
    failure shouldBe RunFailure.Stopped("stopped: ApiError(ratelimited)")
    failure.text shouldBe "stopped: ApiError(ratelimited)"
  }
