package ua.org.wikimedia.mediawiki4s.cli.mwx

import ua.org.wikimedia.mediawiki4s.apidocs.{AnswerKind, LinkCondition}
import ua.org.wikimedia.mediawiki4s.title.Namespace

/** What a link's condition does with a value a bare parameter takes: sends it (its prefix cut or
  * added as the condition says, with the canonical prefixes, which every wiki takes), or leaves the
  * row out when the value's namespace (`ns`, the row's) is not the one the condition needs.
  */
private[mediawiki4s] object Conditions:

  enum Outcome:
    case Send(value: String)
    case LeftOut

  private val Colon = ":"

  def apply(
      condition: Option[LinkCondition],
      kind: AnswerKind,
      value: String,
      ns: Option[Int]
  ): Outcome =
    import LinkCondition as C
    condition match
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

  private def within(namespace: Namespace, ns: Option[Int])(value: => String): Outcome =
    if ns.contains(namespace.value) then Outcome.Send(value) else Outcome.LeftOut

  /** The title without its prefix: what follows its first colon. */
  private def cut(title: String): String =
    title.indexOf(Colon) match
      case -1 => title
      case at => title.substring(at + Colon.length)

  private def prefixed(namespace: Namespace, name: String): String =
    Namespace.CanonicalNames(namespace) + Colon + name
