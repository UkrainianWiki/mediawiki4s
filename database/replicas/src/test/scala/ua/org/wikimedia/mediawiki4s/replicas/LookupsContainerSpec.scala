package ua.org.wikimedia.mediawiki4s.replicas

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.Container
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId, UserId}
import ua.org.wikimedia.mediawiki4s.session.UserGroup
import ua.org.wikimedia.mediawiki4s.title.{Namespace, Title, TitleText}
import ua.org.wikimedia.mediawiki4s.user.UserName

/** The lookups on the two servers of `scripts/replica-container.sh`, whose rows are in
  * `docker/replicas/rows.sql`.
  */
class LookupsContainerSpec extends AnyFlatSpec with Matchers with NeedsReplicaContainer:

  private def uk: WikiReplica = ReplicaContainer.replicas.wiki("uk.wikipedia")

  private val quoted =
    Page(
      PageId(104),
      Title(Namespace.Main, TitleText("Приклад з 'лапками' і \\ 50%")),
      redirect = false,
      40,
      RevisionId(7004)
    )

  "pages" should "be found by their ids, a redirect among them, and a missing one not" taggedAs
    Container in:
      val found = uk.pages(Seq(103L, 104L, 999L).map(PageId(_)))

      found.keySet shouldBe Set(PageId(103), PageId(104))
      found(PageId(104)) shouldBe quoted
      found(PageId(103)).redirect shouldBe true
      found(PageId(103)).title shouldBe Title(Namespace.Talk, TitleText("Приклад сторінки"))

  it should "be found by their titles, whatever is in one" taggedAs Container in:
    val talk = Title(Namespace.Talk, TitleText("Приклад_сторінки"), Some("Example"))
    // The pattern signs of a title are plain characters, and its case counts.
    val others = Vector("Приклад з 'лапками' і \\ 50x", "приклад сторінки", "%")
      .map(text => Title(Namespace.Main, TitleText(text)))

    val found = uk.pagesByTitle(Vector(quoted.title, talk) ++ others)

    found.keySet shouldBe Set(quoted.title, talk)
    found(quoted.title) shouldBe quoted
    found(talk).id shouldBe PageId(103)

  it should "be found in a list longer than one query takes" taggedAs Container in:
    uk.pages((1L to 1101L).map(PageId(_))).keySet shouldBe
      Set(101L, 102L, 103L, 104L).map(PageId(_))

  "accounts" should "have the groups whose time is not over" taggedAs Container in:
    val name = UserName("ExampleUser")
    val account = Account(
      UserId(1001),
      name,
      Some(Instant.parse("2025-01-02T03:04:05Z")),
      Some(12),
      temporary = false,
      Set(UserGroup.Sysop, UserGroup.of("example"))
    )

    uk.accounts(Seq(name, UserName("exampleUser"), UserName("Missing user"))) shouldBe
      Map(name -> account)
    uk.accountsById(Seq(UserId(1001))) shouldBe Map(UserId(1001) -> account)

  it should "be temporary, with neither groups nor an edit count" taggedAs
    Container in:
      uk.accountsById(Seq(UserId(1002))) shouldBe Map(
        UserId(1002) -> Account(
          UserId(1002),
          UserName("~2026-1"),
          Some(Instant.parse("2026-01-02T03:04:05Z")),
          None,
          temporary = true,
          Set.empty
        )
      )

  it should "not be found when a block hides them" taggedAs Container in:
    uk.accounts(Seq(UserName("ExampleHidden"))) shouldBe Map.empty
    uk.accountsById(Seq(UserId(1003))) shouldBe Map.empty

  "tags" should "be found by their revisions, but for those the wiki keeps private" taggedAs
    Container in:
      uk.tagsOf(Seq(7001L, 7002L, 7003L).map(RevisionId(_))) shouldBe Map(
        RevisionId(7001) -> Set("mw-reverted", "приклад"),
        RevisionId(7002) -> Set("mw-reverted")
      )
