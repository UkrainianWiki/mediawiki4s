package ua.org.wikimedia.mediawiki4s.cli.mwx

import ua.org.wikimedia.mediawiki4s.apidocs.{AnswerKind, LinkCondition, UserType}
import ua.org.wikimedia.mediawiki4s.title.Namespace
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

/** What a link's condition does with a value a bare parameter takes: sends it (its prefix cut or
  * added as the condition says, with the canonical prefixes, which every wiki takes), or leaves the
  * row out when the value's namespace is not the one the condition needs, or the value is a user of
  * a form that the parameter does not take.
  */
private[mediawiki4s] object Conditions:

  enum Outcome:
    case Send(value: String)
    case LeftOut

  /** What stands beside the value in its object: a title's namespace (`ns`), and whether a user is
    * a temporary account (`temp`).
    */
  final case class Beside(ns: Option[Int], temp: Boolean)

  object Beside:
    val Nothing: Beside = Beside(None, temp = false)

  private val Colon = ":"
  private val Subpage = "/"

  def apply(
      condition: Option[LinkCondition],
      kind: AnswerKind,
      value: String,
      beside: Beside
  ): Outcome =
    import LinkCondition as C
    val ns = beside.ns
    condition match
      case Some(C.UserForms(takes))      => user(kind, value, beside.temp)(takes)
      case Some(C.ValidUserForms(takes)) =>
        user(kind, value, beside.temp)(form => takes(form) && isValid(form, value))
      case None if isUser(kind)                   => user(kind, value, beside.temp)(_ => true)
      case None                                   => Outcome.Send(value)
      case Some(C.FileNamespace)                  => within(Namespace.File, ns)(value)
      case Some(C.CategoryNamespace)              => within(Namespace.Category, ns)(value)
      case Some(C.FileNamespaceWithoutPrefix)     => within(Namespace.File, ns)(cut(value))
      case Some(C.CategoryNamespaceWithoutPrefix) => within(Namespace.Category, ns)(cut(value))
      case Some(C.WithoutPrefix)                  => Outcome.Send(cut(value))
      case Some(C.WithPrefix)                     =>
        kind match
          case AnswerKind.FileName     => Outcome.Send(prefixed(Namespace.File, value))
          case AnswerKind.CategoryName => Outcome.Send(prefixed(Namespace.Category, value))
          case _                       => Outcome.Send(value)
      // Refused before a row is read (StepTemplate): the docs do not pair the namespace with it.
      case Some(C.RequestNamespace) => Outcome.Send(value)

  /** The user whose page `title` is, for a parameter that takes users on `condition`: the name, or
    * the address, without the namespace, which stands before the first colon in any language. The
    * name alone is sent, since MediaWiki tells a temporary account (`UserDef`) and an address
    * (AbuseFilter's `afluser`) by the whole text. Another namespace's page and a subpage are left
    * out: `Example` is an article and not the user `Example`. So is a name that begins with the
    * namespace again (`User:User:Example`): MediaWiki would take it off and read another user.
    */
  def userOfPage(condition: Option[LinkCondition], title: String, ns: Option[Int]): Outcome =
    val isUserPage = ns.contains(Namespace.User.value) && title.contains(Colon) &&
      !title.contains(Subpage) && !prefixedAgain(title)
    if isUserPage then apply(condition, AnswerKind.Actor, cut(title), Beside.Nothing)
    else Outcome.LeftOut

  /** Whether the title without its prefix begins with `User:` or with the same prefix, as the wiki
    * reads one: in any case, its spaces and underscores as one.
    */
  private def prefixedAgain(title: String): Boolean =
    title.split(Colon, -1).toVector.map(Blanks.replaceAllIn(_, " ").trim) match
      case own +: again +: rest =>
        rest.nonEmpty && Vector(own, UserPrefix).exists(_.equalsIgnoreCase(again))
      case _ => false

  private val Blanks = "[ _]+".r
  private val UserPrefix = Namespace.CanonicalNames(Namespace.User)

  /** Whether a key of this kind holds a user. */
  def isUser(kind: AnswerKind): Boolean =
    kind == AnswerKind.UserName || kind == AnswerKind.Actor

  /** A user of a form that `takes` holds for; an empty text (a file whose uploader is not known)
    * and a range (a block's) are no user who did something.
    */
  private def user(kind: AnswerKind, value: String, temp: Boolean)(
      takes: UserType => Boolean
  ): Outcome =
    val form = if kind == AnswerKind.UserName then Some(UserType.Name) else formOf(value, temp)
    if value.nonEmpty && form.exists(takes) then Outcome.Send(value) else Outcome.LeftOut

  /** The form of whoever did something: by the row's `temp`, else by the text, so a temporary
    * account in a row without `temp` reads as a name. An address as old wikis wrote it
    * (`192.0.2.xxx`) is no account's name.
    */
  private def formOf(value: String, temp: Boolean): Option[UserType] =
    if temp then Some(UserType.Temp)
    else
      UserTarget.parse(value) match
        case UserTarget.Ip(_)                                  => Some(UserType.Ip)
        case UserTarget.Name(_) if UserTarget.Ip.isLike(value) => Some(UserType.Ip)
        case UserTarget.Name(_)                                => Some(UserType.Name)
        case UserTarget.Temp(_)                                => Some(UserType.Temp)
        case UserTarget.Interwiki(_)                           => Some(UserType.Interwiki)
        case UserTarget.Range(_) | UserTarget.Id(_)            => None

  /** Whether the wiki is sure to read `value` as the form it was told to be by [[formOf]]. */
  private def isValid(form: UserType, value: String): Boolean = form match
    case UserType.Ip                   => UserTarget.Ip.parse(value).isDefined
    case UserType.Name | UserType.Temp => UserName.isValidAnywhere(value)
    case _                             => true

  private def within(namespace: Namespace, ns: Option[Int])(value: => String): Outcome =
    if ns.contains(namespace.value) then Outcome.Send(value) else Outcome.LeftOut

  /** The title without its prefix: what follows its first colon. */
  private def cut(title: String): String =
    title.indexOf(Colon) match
      case -1 => title
      case at => title.substring(at + Colon.length)

  private def prefixed(namespace: Namespace, name: String): String =
    Namespace.CanonicalNames(namespace) + Colon + name
