package ua.org.wikimedia.mediawiki4s

import ua.org.wikimedia.mediawiki4s.title.{PageRef, PageTitle}
import java.util.concurrent.atomic.{AtomicBoolean, AtomicInteger, AtomicReference}
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.capabilities.Effect
import sttp.client4.{Backend, DefaultSyncBackend, GenericRequest, Response}
import sttp.client4.wrappers.DelegateBackend
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.model.EditResult
import ua.org.wikimedia.mediawiki4s.modules.{Edit, EditError, EditParams, Revisions}
import ua.org.wikimedia.mediawiki4s.query.PageResult

/** `wiki.pages` writes against the disposable wiki. `wiki` and `other` are two sessions of the same
  * account; each case writes to a page of its own that no earlier run has used.
  */
class EditContainerSpec extends AnyFlatSpec with Matchers:

  "save" should "create a page, replace it, and report an unchanged text" taggedAs Container in {
    val wiki = ContainerWiki.loggedIn()
    val title = ContainerWiki.uniqueTitle("Edit")
    wiki.pages.save(title, "line A", "s") should matchPattern {
      case EditResult.Saved(_, _, None, _, _, true) =>
    }
    wiki.pages.save(title, "line B", "s") should matchPattern {
      case EditResult.Saved(_, _, Some(_), _, _, false) =>
    }
    wiki.pages.save(title, "line B", "s") should matchPattern { case EditResult.Unchanged(_, _) => }
    wiki.pages.text(title).map(_.content) shouldBe Some("line B")
  }

  "save" should "keep a Cyrillic title, text and summary, the title's first letter capitalised" taggedAs Container in {
    val wiki = ContainerWiki.loggedIn()
    val run = System.nanoTime
    val text = "Текст українською: ґ, є, і, ї, апостроф ’ і «лапки»."
    val summary = "Підсумок: ґ є і ї"
    // Saved under a lower-case first letter, which the wiki capitalises (ґ to Ґ).
    wiki.pages.save(PageTitle(s"ґанок $run"), text, summary) should matchPattern {
      case EditResult.Saved(_, title, None, _, _, true) if title == PageTitle(s"Ґанок $run") =>
    }
    wiki.pages.text(PageTitle(s"Ґанок $run")).map(_.content) shouldBe Some(text)
    wiki.query
      .titles(Seq(PageTitle(s"Ґанок $run")))
      .prop(Revisions(Revisions.comment))
      .pages
      .all match
      case Vector(PageResult.Found(_, _, title, props, _)) =>
        title shouldBe PageTitle(s"Ґанок $run")
        props.revisions.map(_.comment) shouldBe Vector(Some(summary))
      case other => fail(s"not one found page: $other")
  }

  "edit" should "rewrite a page with a Cyrillic title" taggedAs Container in {
    val wiki = ContainerWiki.loggedIn()
    val title = ContainerWiki.uniqueTitle("Сторінка")
    wiki.pages.save(title, "рядок ґ", "створено")
    wiki.pages.edit(title, "ґ замінено на Ґ")(_.replace("ґ", "Ґ")) should matchPattern {
      case EditResult.Saved(_, _, Some(_), _, _, false) =>
    }
    wiki.pages.text(title).map(_.content) shouldBe Some("рядок Ґ")
  }

  "an edit based on an old revision" should "fail with EditError.Conflict, also against the same account" taggedAs Container in {
    val wiki = ContainerWiki.loggedIn()
    val other = ContainerWiki.loggedIn()
    val title = ContainerWiki.uniqueTitle("Edit")
    wiki.pages.save(title, "line A", "s")
    val base = wiki.pages.text(title).get
    other.pages.save(title, "line B", "s")
    an[EditError.Conflict] should be thrownBy
      wiki.call(
        Edit(EditParams(PageRef.page(title)).text("line C").baserevid(base.revId).nocreate())
      )
  }

  "edit" should "retry on a conflict and build on the other edit" taggedAs Container in {
    val wiki = ContainerWiki.loggedIn()
    val other = ContainerWiki.loggedIn()
    val title = ContainerWiki.uniqueTitle("Edit")
    wiki.pages.save(title, "line A", "s")
    val calls = AtomicInteger(0)
    val result = wiki.pages.edit(title, "s") { text =>
      calls.incrementAndGet()
      if calls.get == 1 then other.pages.save(title, "line B", "s")
      text.replace("line", "row")
    }
    result shouldBe a[EditResult.Saved]
    wiki.pages.text(title).map(_.content) shouldBe Some("row B")
    calls.get shouldBe 2
  }

  /** Runs `meanwhile` once, right after the first read of a page's revisions has been answered. */
  private final class AfterFirstRead(
      meanwhile: () => Unit,
      delegate: Backend[Identity] = DefaultSyncBackend()
  ) extends DelegateBackend[Identity, Any](delegate)
      with Backend[Identity]:
    private val done = new AtomicBoolean(false)
    def send[T](request: GenericRequest[T, Any & Effect[Identity]]): Response[T] =
      val response = delegate.send(request)
      if request.uri.toString.contains("prop=revisions") && done.compareAndSet(false, true) then
        meanwhile()
      response

  "save" should "be merged by the wiki when the page changed elsewhere since its read, in another paragraph" taggedAs Container in {
    val other = ContainerWiki.loggedIn()
    val title = ContainerWiki.uniqueTitle("Merge")
    val base = other.pages.save(title, "First paragraph.\n\nSecond paragraph.", "s") match
      case EditResult.Saved(_, _, _, rev, _, _) => rev
      case created                              => fail(s"not created: $created")
    val between = AtomicReference(Option.empty[EditResult])
    val wiki = ContainerWiki.loggedIn(
      AfterFirstRead { () =>
        between.set(
          Some(
            other.pages.save(title, "First paragraph.\n\nSecond paragraph, edited elsewhere.", "s")
          )
        )
      }
    )
    // `save` reads the page at `base`; the other session's edit lands right after that read.
    val result = wiki.pages.save(title, "First paragraph, saved.\n\nSecond paragraph.", "s")
    val intervening = between.get match
      case Some(EditResult.Saved(_, _, _, rev, _, _)) => rev
      case other                                      => fail(s"no intervening edit: $other")
    intervening should not be base
    // Not refused: the wiki merges the two edits, and reports the intervening revision as the old one.
    result should matchPattern {
      case EditResult.Saved(_, _, Some(old), _, _, false) if old == intervening =>
    }
    wiki.pages.text(title).map(_.content) shouldBe
      Some("First paragraph, saved.\n\nSecond paragraph, edited elsewhere.")
  }

  "addSection" should "append a section with its heading" taggedAs Container in {
    val wiki = ContainerWiki.loggedIn()
    val title = ContainerWiki.uniqueTitle("Edit")
    wiki.pages.save(title, "intro", "s")
    wiki.pages.addSection(title, "Heading", "body", "s")
    val content = wiki.pages.text(title).map(_.content).getOrElse("")
    content should include("== Heading ==")
    content should include("body")
  }
