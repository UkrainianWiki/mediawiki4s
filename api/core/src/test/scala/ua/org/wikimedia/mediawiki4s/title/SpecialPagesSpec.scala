package ua.org.wikimedia.mediawiki4s.title

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.testkit.{Reply, ScriptedBackend, Step, TestWiki}
import ua.org.wikimedia.mediawiki4s.title.SpecialPages.Page
import ua.org.wikimedia.mediawiki4s.{TestFixtures, Wiki, modules}

class SpecialPagesSpec extends AnyFlatSpec with Matchers:

  private val pages = SpecialPages(
    Vector(
      Page("Whatlinkshere", Vector("Посилання_сюди", "Ссылки_сюда", "WhatLinksHere")),
      Page("Import", Vector("Імпорт", "Import")),
      Page("Export", Vector("Import", "Експорт"))
    ),
    "uk"
  )

  private def named(text: String): Option[String] = pages.named(TitleText(text)).map(_.value)

  "A special page" should "be called as the wiki calls it" in {
    for written <- Vector("Whatlinkshere", "whatLINKShere", "Ссылки сюда", "Посилання_сюди") do
      named(s"$written/A b/c") shouldBe Some("Посилання сюди/A b/c")
    named("посилання сюди") shouldBe Some("Посилання сюди")
    named("Whatlinkshere/") shouldBe Some("Посилання сюди/")
    named("Nothing/A") shouldBe None
    named("") shouldBe None
  }

  it should "not take a name that belongs to another page" in {
    named("Export") shouldBe Some("Експорт")
    named("Import") shouldBe Some("Імпорт")
  }

  it should "have its own name when every other one is another page's" in {
    val taken = SpecialPages(Vector(Page("A", Vector("B")), Page("B", Vector("C"))), "en")
    taken.named(TitleText("A")) shouldBe Some(TitleText("A"))
  }

  // `getAliasList` keeps a first name for its page; of the others the last page has it.
  it should "give a name of two pages to the one that has it first in its list, else to the last" in {
    val both = SpecialPages(
      Vector(
        Page("One", Vector("First", "Shared", "Common")),
        Page("Two", Vector("Shared", "Common")),
        Page("Three", Vector("Third", "Shared", "Common"))
      ),
      "en"
    )
    both.named(TitleText("Shared")) shouldBe Some(TitleText("Shared"))
    both.named(TitleText("Two")) shouldBe Some(TitleText("Shared"))
    both.named(TitleText("Common")) shouldBe Some(TitleText("Third"))
  }

  it should "be found by an ASCII I on a Turkish wiki" in {
    for written <- Vector("import", "İmport", "Import") do
      pages.copy(language = "tr").named(TitleText(written)) shouldBe Some(TitleText("Імпорт"))
  }

  it should "begin with a capital of the wiki's language" in {
    val small = SpecialPages(Vector(Page("Import", Vector("içe_aktar"))), "tr")
    small.named(TitleText("Import")) shouldBe Some(TitleText("İçe aktar"))
  }

  "A page that the software names" should "have its own name when the wiki does not list it" in {
    pages.local("Import") shouldBe TitleText("Імпорт")
    pages.local("Upload") shouldBe TitleText("Upload")
  }

  "SiteInfo.specialPages" should "read what the wiki calls its special pages" in {
    val backend = ScriptedBackend.sync(
      Step.api("action" -> "query", "meta" -> "siteinfo", "siprop" -> "general|specialpagealiases")(
        Reply.json(TestFixtures.loadFixture("siteinfo", "special-pages"))
      )
    )
    Wiki(TestWiki.config, backend).call(modules.SiteInfo.specialPages()) shouldBe pages
    backend.assertExhausted()
  }
