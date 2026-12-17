package ua.org.wikimedia.mediawiki4s.cli.mwx

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class HintsSpec extends AnyFlatSpec with Matchers:

  private val table = Vector(
    Vector("permissiondenied", "protectedpage", "cascadeprotected") ->
      "hint: the account lacks a right or level this needs; mwx whoami shows what it has",
    Vector("assertuserfailed", "assertbotfailed", "assertnameduserfailed") ->
      "hint: the session is lost or belongs to another account; check the credentials",
    Vector("badtoken") ->
      "hint: the library repaired the token once; a repeat means the session changed",
    Vector("ratelimited", "maxlag", "readonly") ->
      "hint: the wiki refused for now and the library retried; --trace shows the waits",
    Vector("editconflict") -> "hint: the page changed since it was read",
    Vector("missingtitle", "nosuchrevid", "nosuchpageid") ->
      "hint: the page or revision does not exist, or is hidden from this account"
  )

  "Hints.forCode" should "give the table's hint for each of its codes" in {
    for
      (codes, hint) <- table
      code <- codes
    do Hints.forCode(code) shouldBe Some(hint)
  }

  it should "give no hint for a code the table lacks" in {
    Hints.forCode("nosuchthing") shouldBe None
    Hints.forCode("badvalue") shouldBe None
    Hints.forCode("") shouldBe None
  }
