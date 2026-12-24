package ua.org.wikimedia.mediawiki4s.bots.popular.publish

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import java.nio.charset.StandardCharsets.UTF_8
import java.time.LocalDate

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.DefaultSyncBackend
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.bots.Site
import ua.org.wikimedia.mediawiki4s.bots.popular.cards.*
import ua.org.wikimedia.mediawiki4s.bots.popular.{Article, CardPublish, Publish, Ranked}
import ua.org.wikimedia.mediawiki4s.cli.StopSignal
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.model.EditResult
import ua.org.wikimedia.mediawiki4s.modules.ImageInfo
import ua.org.wikimedia.mediawiki4s.pageviews.Views
import ua.org.wikimedia.mediawiki4s.query.PageResult
import ua.org.wikimedia.mediawiki4s.session.Credentials
import ua.org.wikimedia.mediawiki4s.{Container, ContainerWiki, PageText, Wiki}

/** The list and a card published on the disposable wiki through [[LivePublishing]], as the
  * container's administrator (its bot password): a new page made with `createonly`, a person's text
  * around the markers kept when the list is published again, and a page without the markers left as
  * it was; an outlined card uploaded as a new file and replaced with `--replace-cards`. Every page
  * and file has a title no earlier run has used; they are read back anonymously.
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
  private def published[A](page: PageTitle)(use: LivePublishing => A): A =
    publishedAs(Publish(Some(page.value), None, confirm = true))(use)

  /** `use` of a confirmed publication as `publish` asks, logged in with the container's bot
    * password once the endpoint has answered as the container's wiki, and logged out after.
    */
  private def publishedAs[A](publish: Publish)(use: LivePublishing => A): A =
    val backend = DefaultSyncBackend()
    try
      ContainerWiki.requireExampleWiki(ContainerWiki.wiki(backend))
      val config = ContainerWiki.config
      // The container stands in for Commons too.
      val publication = LivePublishing.opened(
        publish,
        LivePublishing.Wikis(site, config, site, config),
        comment,
        backend,
        Some(ContainerWiki.credentials),
        StopSignal()
      )
      try use(publication)
      finally publication.close()
    finally backend.close()

  /** `use` of the container's wiki on a backend of its own, closed after. */
  private def onWiki[A](use: Wiki[Identity] => A): A =
    val backend = DefaultSyncBackend()
    try use(ContainerWiki.wiki(backend))
    finally backend.close()

  /** `use` of the container's wiki logged in with `credentials` once it has answered as the
    * container's wiki, logged out after.
    */
  private def loggedIn[A](credentials: Credentials)(use: Wiki[Identity] => A): A =
    onWiki { wiki =>
      ContainerWiki.requireExampleWiki(wiki)
      wiki.session.login(credentials)
      try use(wiki)
      finally wiki.session.logout
    }

  private val from = LocalDate.of(2026, 1, 1)
  private val to = LocalDate.of(2026, 12, 31)

  /** Look.Blue's square card of a list of `rows` articles, its texts drawn as outlines, with each
    * logo of the look a random PNG, as the bot uploads it.
    */
  private def outlinedCard(rows: Int): Array[Byte] =
    val fonts = TestFonts.require()
    val list = Vector.tabulate(rows)(i =>
      Ranked(
        Article(PageId(i + 1L), PageTitle(s"Article ${i + 1}")),
        Views(1000L - i, 2000L - i),
        None
      )
    )
    val logos = Look.Blue.logoFiles.map(file => file -> Logo(ContainerWiki.randomPng(), 64, 64))
    val rendered = Cards.render(
      list,
      list.map(_.article.title.value),
      CardText.forWiki("xx.wikipedia", from, to),
      logos.toMap,
      fonts,
      None,
      CardSvg.DefaultRows,
      TextForm.Outlines(CheckedGlyphs(FontGlyphs(fonts)))
    )
    val card = rendered.svgs
      .find(svg => svg.look == Look.Blue && svg.shape == Shape.Square)
      .getOrElse(fail("no square card of Look.Blue"))
    card.svg should (include("<path") and not include "<text")
    card.svg.getBytes(UTF_8)

  /** The SHA-1 of the file's latest version, as an anonymous reader reads it now. */
  private def fileSha1(name: String): Option[String] =
    onWiki(
      _.query
        .titles(Seq(PageTitle(s"File:$name")))
        .prop(ImageInfo(ImageInfo.sha1))
        .pages
        .all
        .collectFirst { case PageResult.Found(_, _, _, props, _) =>
          props.imageinfo.headOption.flatMap(_.sha1)
        }
        .flatten
    )

  /** The page as an anonymous reader reads it now. */
  private def read(page: PageTitle): PageText =
    onWiki(_.pages.text(page).getOrElse(fail(s"$page was not found")))

  "LivePublishing" should "create the list's page and keep a person's text around the list" taggedAs Container in {
    val page = ContainerWiki.uniqueTitle("Popular list")
    published(page)(_.saveList(page.value, firstList, summary)) shouldBe ListSaved.Saved
    // MediaWiki drops the whitespace a page's text ends with.
    read(page).content shouldBe ListPage.created(firstList).stripTrailing

    loggedIn(ContainerWiki.vandal)(
      _.pages.edit(page, "a person's text around the list")(text =>
        s"A person's introduction.\n\n$text\n\nA person's closing words.\n"
      )
    ) shouldBe a[EditResult.Saved]
    val around = read(page).content
    around should (startWith("A person's introduction.") and endWith("closing words."))

    published(page)(_.saveList(page.value, secondList, summary)) shouldBe ListSaved.Saved
    read(page).content shouldBe ListPage.replaced(around, secondList).toOption.get.stripTrailing
  }

  it should "refuse a page without the markers, leaving its revision as it was" taggedAs Container in {
    val page = ContainerWiki.uniqueTitle("Popular list without markers")
    loggedIn(ContainerWiki.credentials)(
      _.pages.save(page, "A page a person wrote, with no markers.", "s")
    ) shouldBe a[EditResult.Saved]
    val before = read(page)
    val refusal = ListPage.replaced(before.content, firstList).swap.toOption.get
    published(page)(_.saveList(page.value, firstList, summary)) shouldBe ListSaved.Refused(refusal)
    read(page).revId shouldBe before.revId
  }

  it should "upload an outlined card, then replace it with --replace-cards" taggedAs Container in {
    val name = s"${ContainerWiki.uniqueTitle("Popular card")}.svg"
    val file = CardFile(name, Look.Blue, Shape.Square, "A card of the container run.\n")
    val first = outlinedCard(rows = 3)
    val cards = CardPublish(None, "Cc-zero", Vector.empty, replace = false)
    publishedAs(Publish(None, Some(cards), confirm = true)) { publication =>
      publication.cardsExisting(Vector(name)) shouldBe empty
      publication.uploadCard(file, first, replace = false) shouldBe CardUploaded.Uploaded
    }
    fileSha1(name) shouldBe Some(ContainerWiki.sha1(first))

    // The `exists` warning with a file key, then the stashed file published over the one there.
    val second = outlinedCard(rows = 5)
    ContainerWiki.sha1(second) should not be ContainerWiki.sha1(first)
    val replacing = CardPublish(None, "Cc-zero", Vector.empty, replace = true)
    publishedAs(Publish(None, Some(replacing), confirm = true)) { publication =>
      publication.cardsExisting(Vector(name)) shouldBe Set(name)
      publication.uploadCard(file, second, replace = true) shouldBe CardUploaded.Uploaded
    }
    fileSha1(name) shouldBe Some(ContainerWiki.sha1(second))
  }
