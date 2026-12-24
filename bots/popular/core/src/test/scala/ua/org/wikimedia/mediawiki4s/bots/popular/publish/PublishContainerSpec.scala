package ua.org.wikimedia.mediawiki4s.bots.popular.publish

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.DefaultSyncBackend
import ua.org.wikimedia.mediawiki4s.bots.Site
import ua.org.wikimedia.mediawiki4s.bots.popular.Publish
import ua.org.wikimedia.mediawiki4s.cli.StopSignal
import ua.org.wikimedia.mediawiki4s.model.EditResult
import ua.org.wikimedia.mediawiki4s.{Container, ContainerWiki, PageText}

/** The list published on the disposable wiki through [[LivePublishing]], as the container's
  * administrator (its bot password): a new page made with `createonly`, a person's text around the
  * markers kept when the list is published again, and a page without the markers left as it was.
  * Every page has a title no earlier run has used; the pages are read back anonymously.
  */
class PublishContainerSpec extends AnyFlatSpec with Matchers:

  private val summary = "Most read articles (container run)"
  private val comment = "Most read articles (mediawiki4s popular bot)"

  private val firstList = "{| class=\"wikitable\"\n|-\n| First\n|}\n"
  private val secondList = "{| class=\"wikitable\"\n|-\n| Second\n|}\n"

  /** The container's wiki as the bot's site, built on its endpoint (loopback only). */
  private def site = Site("container", ContainerWiki.endpoint)

  /** `use` of a confirmed publication of the list on `page`, logged in with the container's bot
    * password once the endpoint has answered as the container's wiki, and logged out after.
    */
  private def published[A](page: String)(use: LivePublishing => A): A =
    val backend = DefaultSyncBackend()
    try
      ContainerWiki.requireExampleWiki(ContainerWiki.wiki(backend))
      val config = ContainerWiki.config
      val publication = LivePublishing.opened(
        Publish(Some(page), None, confirm = true),
        LivePublishing.Wikis(site, config, site, config),
        comment,
        backend,
        Some(ContainerWiki.credentials),
        StopSignal()
      )
      try use(publication)
      finally publication.close()
    finally backend.close()

  /** The page as an anonymous reader reads it now. */
  private def read(page: String): PageText =
    ContainerWiki.wiki().pages.text(page).getOrElse(fail(s"$page was not found"))

  "LivePublishing" should "create the list's page and keep a person's text around the list" taggedAs Container in {
    val page = ContainerWiki.uniqueTitle("Popular list")
    published(page)(_.saveList(page, firstList, summary)) shouldBe ListSaved.Saved
    // MediaWiki drops the whitespace a page's text ends with.
    read(page).content shouldBe ListPage.created(firstList).stripTrailing

    val person = ContainerWiki.wiki()
    ContainerWiki.requireExampleWiki(person)
    person.session.login(ContainerWiki.vandal)
    person.pages.edit(page, "a person's text around the list")(text =>
      s"A person's introduction.\n\n$text\n\nA person's closing words.\n"
    ) shouldBe a[EditResult.Saved]
    val around = read(page).content
    around should (startWith("A person's introduction.") and endWith("closing words."))

    published(page)(_.saveList(page, secondList, summary)) shouldBe ListSaved.Saved
    read(page).content shouldBe ListPage.replaced(around, secondList).toOption.get.stripTrailing
  }

  it should "refuse a page without the markers, leaving its revision as it was" taggedAs Container in {
    val page = ContainerWiki.uniqueTitle("Popular list without markers")
    ContainerWiki
      .loggedIn()
      .pages
      .save(page, "A page a person wrote, with no markers.", "s") shouldBe
      a[EditResult.Saved]
    val before = read(page)
    val refusal = ListPage.replaced(before.content, firstList).swap.toOption.get
    published(page)(_.saveList(page, firstList, summary)) shouldBe ListSaved.Refused(refusal)
    read(page).revId shouldBe before.revId
  }
