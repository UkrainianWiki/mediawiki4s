package ua.org.wikimedia.mediawiki4s.wikitext.html.cite

import scala.annotation.tailrec
import scala.collection.immutable.VectorMap

import ua.org.wikimedia.mediawiki4s.wikitext.expand.Tag
import ua.org.wikimedia.mediawiki4s.wikitext.html.cite.References.*

/** A footnote of a page.
  *
  * @param id
  *   its number among all footnotes of the page
  * @param number
  *   the one in its group, which the page shows; one that only a list defines has none
  * @param uses
  *   how many times the page refers to it
  * @param follow
  *   the name of the footnote that it goes on with, which is not there
  * @param warning
  *   the first thing wrong with it: no other is shown
  */
final private[html] case class Reference(
    id: Int,
    group: String,
    name: Option[String],
    number: Option[Int],
    uses: Int,
    text: Option[TagText],
    dir: Option[String],
    follow: Option[String],
    warning: Option[CiteError]
):

  def warned(errors: Iterable[CiteError]): Reference =
    copy(warning = warning.orElse(errors.headOption))

/** The footnotes that wait for their lists (`Cite\ReferenceStack`). `last` is the number that the
  * newest one has among all, `calls` what each `<ref>` did, the newest first.
  */
final private[html] case class References(
    groups: VectorMap[String, Group],
    last: Int,
    calls: List[Option[Call]]
):

  private def group(name: String): Group = groups.getOrElse(name, Group.Empty)

  def isKnown(group: String, name: String): Boolean =
    groups.get(group).exists(_.byKey.contains(name))

  /** The groups that have footnotes. */
  def names: Vector[String] =
    groups.iterator.collect { case (name, group) if group.byKey.nonEmpty => name }.toVector

  /** Notes a `<ref>` that is not used. */
  def withInvalid: References = copy(calls = None :: calls)

  /** Refers to a footnote, a new one or one that is known by its name. Gives it as it is now, with
    * the `errors` of its arguments, or nothing when no number is to stand in the page. `isSame`
    * tells whether two texts look the same.
    */
  def used(tag: Tag, arguments: RefArguments, text: Option[TagText])(
      isSame: (TagText, TagText) => Boolean
  ): (References, Option[Reference]) =
    arguments.follow match
      case Some(follow) => (followed(tag, arguments, text, follow), None)
      case None         =>
        val in = group(arguments.group)
        val known = arguments.usedName.flatMap(in.byKey.get)
        val action = if known.isDefined then Action.Again else Action.New
        val used = known match
          case Some(one) => again(one, arguments, text)(isSame)
          case None      => created(arguments, text).copy(uses = 1)
        val number = used.number.orElse(Some(in.last + 1))
        val whole = used.copy(number = number).warned(arguments.errors)
        val key = arguments.usedName.getOrElse(whole.id.toString)
        val next = copy(last = last.max(whole.id))
          .put(arguments.group, key, whole, if used.number.isEmpty then in.last + 1 else in.last)
        (next.called(Call(action, arguments.group, key, tag)), Some(whole))

  /** A named one that is used again, maybe with a text that it did not have. */
  private def again(one: Reference, arguments: RefArguments, text: Option[TagText])(
      isSame: (TagText, TagText) => Boolean
  ): Reference =
    val name = arguments.usedName.getOrElse("")
    val isOther = one.dir.exists(dir => arguments.dir.exists(_ != dir))
    val warned = one
      .copy(uses = one.uses + 1)
      .warned(Option.when(isOther)(CiteError.warning("ref_conflicting_dir", arguments.encodedName)))
    (one.text, text) match
      case (None, Some(_)) => warned.copy(text = text, dir = arguments.dir)
      // Only the first thing that is wrong is shown.
      case (Some(old), Some(own)) if warned.warning.isEmpty && !isSame(old, own) =>
        warned.warned(Some(duplicate(name)))
      case _ => warned

  private def created(arguments: RefArguments, text: Option[TagText]): Reference =
    Reference(
      last + 1,
      arguments.group,
      arguments.usedName,
      None,
      0,
      text,
      arguments.dir,
      None,
      None
    )

  /** Lets `text` go on after the footnote `follow`, or stand alone when there is none yet. */
  private def followed(
      tag: Tag,
      arguments: RefArguments,
      text: Option[TagText],
      follow: String
  ): References =
    val in = group(arguments.group)
    in.byKey.get(follow) match
      case None =>
        val alone = created(arguments, text).copy(uses = 1, follow = Some(follow))
        val key = alone.id.toString
        copy(last = alone.id)
          .put(arguments.group, key, alone, in.last)
          .called(Call(Action.New, arguments.group, key, tag))
      case Some(before) =>
        val longer = text.map(more => before.text.getOrElse(TagText.Empty) ++ TagText(" ") ++ more)
        put(arguments.group, follow, before.copy(text = longer.orElse(before.text)), in.last)

  /** Takes in a `<ref>` that stands in a `<references>`. One that the page does not refer to has
    * neither a name nor a group of its own, as in MediaWiki.
    */
  def defined(arguments: RefArguments, text: Option[TagText]): References =
    val in = group(arguments.group)
    val known = arguments.name.flatMap(in.byKey.get)
    val one = known.getOrElse(created(arguments, None).copy(group = "", name = None, dir = None))
    val key = arguments.name.getOrElse(one.id.toString)
    val isOther = one.text.exists(old => text.exists(_.text != old.text))
    val whole = one
      .copy(text = one.text.orElse(text))
      .warned(Option.when(isOther)(duplicate(key)))
      .warned(arguments.errors)
    copy(last = last.max(one.id)).put(arguments.group, key, whole, in.last)

  /** Takes back the last `count` tags, and gives those that can be read again, the oldest first. */
  def rolledBack(count: Int): (References, Vector[Tag]) =
    @tailrec def from(now: References, left: Int, undone: List[Tag]): (References, Vector[Tag]) =
      now.calls match
        case call :: rest if left > 0 =>
          val before = now.copy(calls = rest)
          call match
            case Some(one) => from(before.without(one), left - 1, one.tag :: undone)
            case None      => from(before, left - 1, undone)
        case _ => (now.copy(calls = Nil), undone.toVector)
    from(this, count, Nil)

  private def without(call: Call): References =
    val in = group(call.group)
    call.action match
      case Action.Again =>
        in.byKey
          .get(call.key)
          .fold(this)(one => put(call.group, call.key, one.copy(uses = one.uses - 1), in.last))
      case Action.New =>
        val left = in.byKey - call.key
        if left.isEmpty then copy(groups = groups - call.group, calls = Nil)
        else copy(groups = groups.updated(call.group, Group(left, in.last - 1)))

  /** Gives the footnotes of the group `name` in the order of its list, and forgets them. What was
    * done before can no longer be taken back.
    */
  def taken(name: String): (References, Vector[Reference]) =
    val all = group(name).byKey.values.toVector.sortBy(one => (one.number.getOrElse(0), one.id))
    (copy(groups = groups - name, calls = Nil), all)

  private def put(name: String, key: String, one: Reference, last: Int): References =
    copy(groups = groups.updated(name, Group(group(name).byKey.updated(key, one), last)))

  private def called(call: Call): References = copy(calls = Some(call) :: calls)

private[html] object References:

  val empty: References = References(VectorMap.empty, 0, Nil)

  /** The footnotes of a group by their names, one without a name by its number among all; `last` is
    * the number that the newest one has in the group.
    */
  final case class Group(byKey: Map[String, Reference], last: Int)

  object Group:
    val Empty: Group = Group(Map.empty, 0)

  /** What `tag` did to the footnote `key`. */
  final case class Call(action: Action, group: String, key: String, tag: Tag)

  enum Action:
    case New, Again

  private def duplicate(name: String): CiteError =
    CiteError.warning("references_duplicate_key", name)
