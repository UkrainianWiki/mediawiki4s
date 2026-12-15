package ua.org.wikimedia.mediawiki4s.session

import ua.org.wikimedia.mediawiki4s.modules.generated.AllUsersParams

/** A user right: MediaWiki's own rights as the wiki enumerates them (`list=allusers`' `aurights`,
  * generated from the snapshot: `UserRight.Edit`, `UserRight.Suppressrevision`, …), and any other,
  * an extension's or a wiki's own, as `UserRight.Other(name)` or `UserRight.of(name)`. Its `wire`
  * is the name the wiki uses, as [[UserInfo.rights]] holds it.
  */
type UserRight = AllUsersParams.Rights

/** The rights, their names and `of(name)`. */
val UserRight: AllUsersParams.Rights.type = AllUsersParams.Rights

/** A user group: MediaWiki's own groups as the wiki enumerates them (`aurights`' sibling `augroup`:
  * `UserGroup.Bot`, `UserGroup.Sysop`, …), and any other as `UserGroup.Other(name)` or
  * `UserGroup.of(name)`. Its `wire` is the name the wiki uses, as [[UserInfo.groups]] holds it.
  */
type UserGroup = AllUsersParams.Group

/** The groups, their names and `of(name)`. */
val UserGroup: AllUsersParams.Group.type = AllUsersParams.Group
