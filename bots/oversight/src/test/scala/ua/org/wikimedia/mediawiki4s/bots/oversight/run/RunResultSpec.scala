package ua.org.wikimedia.mediawiki4s.bots.oversight.run

import ua.org.wikimedia.mediawiki4s.bots.oversight.site.{AccountPages, TitleRef, WikiSiteReader}
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.compiletime.testing.typeCheckErrors
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle, TitleText}
import ua.org.wikimedia.mediawiki4s.user.UserName

class RunResultSpec extends AnyFlatSpec with Matchers:

  "ExitCode.of" should "decide the console's exit code from the result alone" in {
    ExitCode.of(RunResult.Clean) shouldBe ExitCode.Success
    ExitCode.of(RunResult.Unfinished(Vector.empty, planSaved = false)) shouldBe
      ExitCode.SomethingLeft
    ExitCode.of(RunResult.NoWiki) shouldBe ExitCode.SomethingLeft
    ExitCode.of(RunResult.Stopped("HttpError(500)")) shouldBe ExitCode.SomethingLeft
    ExitCode.of(RunResult.Refused(UsageProblem.NoStrings)) shouldBe ExitCode.Usage
    ExitCode.values.map(_.code).toVector shouldBe Vector(0, 1, 2)
  }

  "ConsoleOperator.resultLine" should "group what is left by state" in {
    val left = Vector(
      Leftover("b", "rerun"),
      Leftover("global lock", "declined"),
      Leftover("a", "rerun"),
      Leftover("c", "not searched")
    )
    ConsoleOperator.resultLine(RunResult.Unfinished(left, planSaved = true)) shouldBe
      Some("something is left: declined global lock; not searched c; rerun b, a")
  }

  it should "print nothing more for a run that only failed to save its plan" in {
    ConsoleOperator.resultLine(RunResult.Unfinished(Vector.empty, planSaved = false)) shouldBe None
  }

  it should "print a refusal by its fixed message" in {
    ConsoleOperator.resultLine(RunResult.Refused(UsageProblem.TextMatches("summary"))) shouldBe
      Some("the summary matches a sensitive string: give another text")
    ConsoleOperator.resultLine(RunResult.Stopped("DecodeError")) shouldBe
      Some("stopped: DecodeError")
  }

  "AccountPages" should "name the user page and its talk page under the canonical prefixes" in {
    AccountPages(UserName("ExampleVandal")).titles shouldBe Vector(
      TitleRef(Namespace.User, PageTitle("User:ExampleVandal")),
      TitleRef(Namespace.UserTalk, PageTitle("User talk:ExampleVandal"))
    )
  }

  it should "know the pages under a local namespace name and with underscores" in {
    val pages = AccountPages(UserName("Example Vandal"))
    pages.contains(Namespace.User, PageTitle("Користувач:Example_Vandal")) shouldBe true
    pages.contains(Namespace.UserTalk, PageTitle("User talk:Example Vandal")) shouldBe true
    pages.contains(Namespace.User, PageTitle("User:Example Vandal/sandbox")) shouldBe false
    pages.contains(Namespace.Main, PageTitle("Example Vandal")) shouldBe false
  }

  "A page's namespace" should "be typed in the bot's model and its title read without its prefix" in {
    WikiSiteReader.unprefixed(Namespace.User, PageTitle("User:X")) shouldBe TitleText("X")
    typeCheckErrors("TitleRef(2, \"User:X\")") should not be empty
    typeCheckErrors("WikiSiteReader.unprefixed(2, \"User:X\")") should not be empty
  }
