package ua.org.wikimedia.mediawiki4s.replicas

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.id.UserId
import ua.org.wikimedia.mediawiki4s.session.UserGroup
import ua.org.wikimedia.mediawiki4s.user.UserName

/** The lookups of accounts. */
private[replicas] object AccountLookups:

  private val About = "the accounts"

  /** What an account is read from, in the order of a row. */
  private enum Column(val name: String):
    case Id extends Column("user_id")
    case Name extends Column("user_name")
    case Registration extends Column("user_registration")
    case EditCount extends Column("user_editcount")
    case Temporary extends Column("user_is_temp")
    case Group extends Column("ug_group")

  private val Columns = Column.values.toVector.map(_.name)

  def byName(wiki: WikiReplica, names: Seq[UserName]): Map[UserName, Account] =
    accounts(wiki, names)(part => Sql.in("u.user_name", part.map(_.value)))
      .map(account => account.name -> account)
      .toMap

  def byId(wiki: WikiReplica, ids: Seq[UserId]): Map[UserId, Account] =
    accounts(wiki, ids)(part => Sql.in("u.user_id", part.map(_.value)))
      .map(account => account.id -> account)
      .toMap

  /** The accounts of `values`, for each part of which `where` gives the condition to ask by. The
    * server gives a row for each group of an account.
    */
  private def accounts[A](wiki: WikiReplica, values: Seq[A])(
      where: Vector[A] => Sql
  ): Iterable[Account] =
    val select = Sql("SELECT ") ++ Sql.columns(Columns) ++
      Sql(" FROM user u LEFT JOIN user_groups g ON g.ug_user = u.user_id AND ") ++
      Sql("(g.ug_expiry IS NULL OR g.ug_expiry > ") ++ Sql.value(Times.write(Instant.now())) ++
      Sql(") WHERE ")
    wiki
      .listed(values, About, Columns)(part => Vector(select ++ where(part)))(ofRow)
      .groupMapReduce(_.id)(identity)((one, other) => one.copy(groups = one.groups ++ other.groups))
      .values

  /** The account of a row, with the one group that the row has, if any. */
  private def ofRow(row: LookupRow): Account =
    Account(
      UserId(row.long(Column.Id.ordinal)),
      UserName(row.text(Column.Name.ordinal)),
      row.optional(Column.Registration.ordinal)(_.time(_)),
      row.optional(Column.EditCount.ordinal)(_.long(_)),
      row.flag(Column.Temporary.ordinal),
      row.optional(Column.Group.ordinal)(_.text(_)).map(UserGroup.of).toSet
    )
