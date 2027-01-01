package ua.org.wikimedia.mediawiki4s.modules

/** The users a list keeps, or those it leaves out, as the pair of parameters that exclude each
  * other names them (`rvuser` or `rvexcludeuser`, `rcuser` or `rcexcludeuser`). [[Only]] sends the
  * first, [[Except]] the second; the other parameter of the pair is not sent.
  *
  * `U` is what the pair takes: the union of a bare `UserName` and the cases of `UserTarget` that
  * both parameters allow, such as `UserName | UserTarget.Actor | UserTarget.Id`.
  */
enum UserFilter[+U]:

  /** Only what this user did. */
  case Only(user: U)

  /** All but what this user did. */
  case Except(user: U)

object UserFilter:

  /** A filter compares with a filter, of any kind of user. */
  given [A, B]: CanEqual[UserFilter[A], UserFilter[B]] = CanEqual.derived
