package ua.org.wikimedia.mediawiki4s.replicas

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.tags.Slow

import java.time.Instant
import java.time.temporal.ChronoUnit

import ua.org.wikimedia.mediawiki4s.Integration
import ua.org.wikimedia.mediawiki4s.modules.CategoryMembersParams
import ua.org.wikimedia.mediawiki4s.title.Namespace

/** The API's half of [[ReplicaLiveSpec]] alone, which needs neither a tunnel nor an account. It
  * tells numbers, never a name or a title.
  */
@Slow
class WikiAnswersIntegrationSpec extends AnyFlatSpec with Matchers:
  import LiveQuestions.*

  private val asked = LiveQuestions()
  import asked.{commons, uk}

  "The API" should "name enough pages, files and accounts" taggedAs Integration in {
    asked.manyPages.size shouldBe Many
    asked.manyFiles.size shouldBe Many
    asked.manyAccounts.size shouldBe Many
    asked.accounts.size should be > 1
    info(s"${asked.users.size} users, ${asked.accounts.size} of them accounts")
  }

  it should "give the pages, by id and by title" taggedAs Integration in {
    val pages = uk.pages(asked.pages.map(_.pageId))
    pages.size shouldBe Few
    uk.pagesByTitle(asked.pages.map(prefixed)).size shouldBe Few
  }

  it should "give revisions, their tags and their users' edits" taggedAs Integration in {
    val ids = asked.pages.map(_.pageId)
    val from = asked.busiestDay(Instant.now().truncatedTo(ChronoUnit.DAYS))
    val until = from.plus(1, ChronoUnit.DAYS)
    uk.firstRevisions(ids).size shouldBe Few
    val revisions = uk.revisionsOf(ids, from, until)
    revisions should not be empty
    val latest = asked.latestEdits.values.map(_.revision).toVector
    val tags = uk.tagsOf(latest)
    // The text of a page's latest revision is never hidden.
    uk.hiddenTexts(latest) shouldBe empty
    val edits = uk.revisionsBy(asked.users, from, until)
    edits should not be empty
    val began = edits.values.filter(_.record.parentId.isEmpty).toVector
    began.count(edit => edit.delta != edit.record.bytes) shouldBe 0
    info(
      s"${revisions.size} revisions of the day, ${tags.size} of the latest have tags, " +
        s"${edits.size} edits of the users, ${began.size} of them began a page"
    )
  }

  it should "give the accounts" taggedAs Integration in {
    val accounts = uk.accounts(asked.accounts)
    accounts.size shouldBe asked.accounts.size
    info(
      s"${accounts.size} accounts, ${accounts.values.count(_.temporary)} temporary, " +
        s"${accounts.values.count(_.groups.nonEmpty)} with groups"
    )
  }

  it should "give a category's members and a template's pages" taggedAs Integration in {
    val members = uk.members(PageCategory, None)
    val files = commons.members(FileCategory, Some(CategoryMembersParams.Type.File))
    val pages = uk.embeddedIn(prefixed(RareTemplate))
    members.size should be > Many
    files.size should be > Many
    pages should not be empty
    info(s"${members.size} members, ${files.size} files, ${pages.size} pages with the template")
  }

  it should "give a project's pages with their ratings and items" taggedAs Integration in {
    val pages = asked.en.ofProject(Project).values.toVector
    pages.size should be > Many
    pages.count(_.importance.contains("Top")) should be > 0
    val articles = pages.filter(_.page.title.ns == Namespace.Main)
    articles.count(_.item.nonEmpty) should be > articles.size / 2
    info(s"${pages.size} pages, ${articles.size} of them articles")
  }

  it should "give the files' versions" taggedAs Integration in {
    val uploads = commons.uploads(asked.files)
    uploads.size shouldBe Few
    val versions = uploads.values.flatMap(_.versions).toVector
    versions.count(_ > 1) should be > 0
    info(
      s"${versions.sum} versions of ${uploads.size} files, ${versions.count(_ > 1)} with several"
    )
  }
