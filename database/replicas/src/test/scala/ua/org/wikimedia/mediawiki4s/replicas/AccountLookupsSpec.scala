package ua.org.wikimedia.mediawiki4s.replicas

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.id.UserId
import ua.org.wikimedia.mediawiki4s.record.AccountRecord
import ua.org.wikimedia.mediawiki4s.session.UserGroup
import ua.org.wikimedia.mediawiki4s.user.UserName

class AccountLookupsSpec extends AnyFlatSpec with Matchers:

  import FakeReplicas.text

  private val Selected =
    "SELECT `user_id`, `user_name`, `user_registration`, `user_editcount`, `user_is_temp`, " +
      "`ug_group` FROM user u LEFT JOIN user_groups g ON g.ug_user = u.user_id AND " +
      "(g.ug_expiry IS NULL OR g.ug_expiry > ?) WHERE "

  private def row(group: AnyRef): Vector[AnyRef] =
    Vector(
      Long.box(1001),
      text("ExampleUser"),
      text("20250102030405"),
      Long.box(12),
      Long.box(0)
    ) :+
      group

  private val name = UserName("ExampleUser")
  private val account = Account(
    UserId(1001),
    name,
    registered = Some(Instant.parse("2025-01-02T03:04:05Z")),
    editCount = Some(12),
    temporary = false,
    groups = Set(UserGroup.Sysop, UserGroup.of("example"))
  )

  "accounts" should "be found by their names, each with all its groups" in:
    val fake = FakeReplicas(row(text("sysop")), row(text("example")))

    fake.wiki.accounts(Seq(name, UserName("Missing_user"))) shouldBe Map(name -> account)
    fake.queries shouldBe Vector(Selected + "u.user_name IN (?, ?)")
    fake.jdbc.bound.head.drop(1) shouldBe Vector("ExampleUser", "Missing user")

  it should "be found by their ids" in:
    val fake = FakeReplicas(row(text("sysop")), row(text("example")))

    fake.wiki.accountsById(Seq(UserId(1001), UserId(1009))) shouldBe Map(UserId(1001) -> account)
    fake.queries shouldBe Vector(Selected + "u.user_id IN (?, ?)")
    fake.jdbc.bound.head.drop(1) shouldBe Vector(Long.box(1001), Long.box(1009))

  it should "leave out a group whose time is over now" in:
    val fake = FakeReplicas()
    val before = Times.write(Instant.now())
    fake.wiki.accounts(Seq(name)): Unit
    val after = Times.write(Instant.now())

    val now = fake.jdbc.bound.head.head.toString
    now should (be >= before and be <= after)

  it should "have no registration, edit count or group where the wiki has none" in:
    val fake = FakeReplicas(
      Vector(
        Long.box(1002),
        text("~2026-1"),
        FakeJdbc.Null,
        FakeJdbc.Null,
        Long.box(1),
        FakeJdbc.Null
      )
    )

    fake.wiki.accountsById(Seq(UserId(1002))) shouldBe Map(
      UserId(1002) ->
        Account(UserId(1002), UserName("~2026-1"), None, None, temporary = true, Set.empty)
    )

  it should "be asked 500 at a time over one connection, and not at all for none" in:
    val fake = FakeReplicas()
    fake.wiki.accounts(Seq.empty) shouldBe Map.empty
    fake.wiki.accountsById(Seq.empty) shouldBe Map.empty
    fake.hosts shouldBe Vector.empty

    fake.wiki.accounts((1 to 501).map(number => UserName(s"ExampleUser$number"))): Unit
    fake.wiki.accountsById((1L to 501L).map(UserId(_))): Unit
    fake.jdbc.bound.map(_.size - 1) shouldBe Vector(500, 1, 500, 1)
    fake.hosts.size shouldBe 2

  it should "name the column of a value that does not read, and not the value" in:
    val fake = FakeReplicas(row(text("sysop")).updated(2, text("secret")))

    val unread = the[ReplicaError] thrownBy fake.wiki.accounts(Seq(name))
    unread shouldBe ReplicaError.Unreadable("the accounts", "user_registration")
    unread.getMessage should not include "secret"

  "an account" should "have a record without a global id" in:
    account.toRecord shouldBe AccountRecord(
      name,
      localId = Some(UserId(1001)),
      globalId = None,
      registered = account.registered,
      editCount = Some(12)
    )
