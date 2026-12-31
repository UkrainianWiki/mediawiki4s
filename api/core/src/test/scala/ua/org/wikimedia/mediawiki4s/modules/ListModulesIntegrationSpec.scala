package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.title.{PageRef, PageTitle}
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.tags.Slow
import ua.org.wikimedia.mediawiki4s.{Integration, Wiki}
import ua.org.wikimedia.mediawiki4s.model.UserLookup
import ua.org.wikimedia.mediawiki4s.query.PageResult
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.user.UserName

@Slow
class ListModulesIntegrationSpec extends AnyFlatSpec with Matchers:

  private val wiki = Wiki("test.wikipedia.org")

  "AllUsers" should "list users of a live wiki" taggedAs Integration in {
    val users = wiki.pager(AllUsers(Users.identity, AllUsersParams().limit(3))).take(3)
    users should have size 3
    users.foreach(_.userid.value should be > 0L)
  }

  "Users" should "report an unknown name as missing" taggedAs Integration in {
    wiki.pager(Users.byNames(Seq(UserName("NoSuchUserXyz12345")))).all shouldBe
      Vector(UserLookup.MissingName(UserName("NoSuchUserXyz12345")))
  }

  "Links" should "give the links of the main page" taggedAs Integration in {
    val pages = wiki.query.titles(Seq(PageTitle("Main Page"))).prop(Links()).pages.take(1)
    pages should have size 1
    pages.head match
      case PageResult.Found(_, _, _, props, _) => props.links should not be empty
      case other                               => fail(s"not found: $other")
  }

  "AllPages" should "list pages of a live wiki" taggedAs Integration in {
    val pages = wiki.pager(AllPages(AllPagesParams().limit(3))).take(3)
    pages should have size 3
    pages.foreach(_.pageId.value should be > 0L)
  }

  "Backlinks" should "list the pages that link to the main page" taggedAs Integration in {
    val pages =
      wiki.pager(Backlinks(BacklinksParams(PageRef.page(PageTitle("Main Page"))).limit(2))).take(2)
    pages should have size 2
    pages.foreach(_.pageId.value should be > 0L)
  }

  "UserInfo" should "report an anonymous session" taggedAs Integration in {
    wiki.call(UserInfo()).user.account shouldBe None
  }

  "LogEvents" should "list log entries of a live wiki" taggedAs Integration in {
    wiki.pager(LogEvents(LogEvents.ids, LogEventsParams().limit(2))).take(2) should have size 2
  }

  "RecentChanges" should "list recent changes of a live wiki" taggedAs Integration in {
    wiki.pager(RecentChanges(RecentChanges.default, RecentChangesParams().limit(2))).take(2) should
      have size 2
  }

  "Search" should "find pages on a live wiki" taggedAs Integration in {
    val hits = wiki.pager(Search(Search.page, SearchParams("wiki").limit(2).sort("last_edit_desc")))
    hits.take(2) should not be empty
  }
