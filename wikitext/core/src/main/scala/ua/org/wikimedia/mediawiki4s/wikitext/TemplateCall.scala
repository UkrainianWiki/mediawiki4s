package ua.org.wikimedia.mediawiki4s.wikitext

import scala.collection.immutable.{SeqMap, VectorMap}

import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** A `{{…}}` of a page: a call of a template, and also of a parser function or a variable, which
  * only the wiki's words tell from one. Its name and values are the source's text without what
  * MediaWiki removes (comments, and the [[Node.Ignored]] of that reading of the page): templates
  * inside are left as written, and nothing is expanded. An extension's tag is kept with all that is
  * in it. The methods of [[Fields]] read its parameters into a named tuple or a class.
  */
final class TemplateCall private[wikitext] (
    document: Document,
    // The call with its links still text.
    private[wikitext] val plain: Node.Template
) extends Fields:

  /** The call as it is among the nodes of the document. */
  lazy val node: Node.Template = document.withLinks(plain)

  private[wikitext] lazy val called: CalledName = document.calledBy(plain)

  /** The name as written, without blanks around; of a function, its first argument too, which
    * follows the `:`.
    */
  def name: String = Blanks.trimmed(document.kept(plain.name))

  /** The page that is called. `None` for a function, for a name with a template or a parameter in
    * it or one that no page can have, for a page of another wiki (`{{w:x}}`), and for a subpage
    * name (`{{/x}}`, `{{../x}}`), which is read from the title of the page it stands on.
    */
  def title: Option[PageTitle] = called match
    case CalledName.Page(title) => Some(title)
    case _                      => None

  /** Whether this is a parser function or a variable. `{{#if:x}}` is one and `{{if:x}}` calls a
    * template: most functions need their `#`. Any name with `#` first is taken for a function, also
    * one that the wiki does not know and shows as text.
    */
  def isFunction: Boolean = called == CalledName.Function

  /** `false` for a name that no page can have, such as `{{a[b}}`: the wiki shows the call as text.
    * A template or a parameter in the name makes this `true`, since only the wiki can tell what it
    * gives, but not one that is inside a link or a tag of the name.
    */
  def isCallable: Boolean = called != CalledName.Impossible

  /** The value of the argument `name`; one without a name has its number, `"1"` for the first. */
  def value(name: String): Option[String] = position(name).map(valueAt)

  /** The values by name, in the order of the text. Of a name given twice the last value counts, and
    * it stands where the name was first given. An argument without a name is numbered among those
    * without one and keeps the blanks around its value; a named one loses those that PHP's `trim`
    * cuts, so a no-break space stays. Of a function these are the arguments after the first `|`.
    */
  lazy val values: SeqMap[String, String] =
    parameters.indices.foldLeft(VectorMap.empty[String, String]): (done, n) =>
      done.updated(parameters(n).name, valueAt(n))

  private[wikitext] def field(name: String): Option[FieldValue] =
    value(name).flatMap(FieldValue.present)

  private[wikitext] def has(name: String): Boolean = position(name).isDefined

  private[wikitext] def lacking: String = "no such parameter"

  private[wikitext] def fieldNames: Iterable[String] = values.keys

  /** Sets the parameter `name`, the last one when the name is given twice; [[Document.edited]] puts
    * the change in the page. Only the value changes: the blanks around it stay, and so do comments
    * at its ends, while a comment inside it goes with it. The blanks of a value without a name are
    * part of it, so a line's end after it goes too. For the value that is there already the page
    * stays as it is.
    *
    * A parameter that is missing is added at the end, with its name, laid out as the last named one
    * is. A value with a `=` for a parameter without a name is written with its number, and then
    * those without a name after it get theirs too.
    *
    * The page read again has this value for this name, and every other parameter and call as
    * before, also where another page transcludes it. Where that cannot be promised, the change is
    * refused with an [[EditRefusedException]] whose message tells the name and not the value:
    *   - a value or a name that would read differently: with a `|` or a `}}` outside links and
    *     calls, a bracket or a tag that is not closed, a comment, or, but for the value of a
    *     parameter without a name, blanks at its ends;
    *   - a value that ends a tag or a comment which is open before it, as a `<ref>` in a call
    *     inside a `<ref>`. An opening tag that only stands in a comment or a `<nowiki>` counts as
    *     open;
    *   - a value with a `<noinclude>`, `<onlyinclude>` or `<includeonly>`, whole or not, and one
    *     that would replace such a mark. Marks at the ends of the old value stay, as comments do;
    *   - in a call with such a mark in it, a new parameter and any value with markup;
    *   - a parameter without a name after this one that would lose its blanks with a name;
    *   - a call of a function or a variable, or of a name that no page can have;
    *   - an old value that holds another call of the same template; the form with [[Swallowed]] may
    *     drop it;
    *   - a value or a new name with a call, a parameter or a link, in a page that nests nearly as
    *     many as MediaWiki opens; those that do not close count there, and those in a comment or a
    *     tag that is not read. A new parameter without any is refused only where its `|` may be
    *     text.
    *
    * A call of a page read with [[Wikitext.parseTranscluded]] is a mistake of the program, for
    * which there is a plain `IllegalArgumentException`.
    */
  def set(name: String, value: String): Edit = set(name, value, Swallowed.Refuse)

  /** The same, told what to do with other calls of this template in the old value.
    *
    * A list's page may be broken before it is changed. In a row with `<ref name="x">` for
    * `<ref name="x" />` all that follows up to the next `</ref>`, more rows too, is the value of
    * the parameter, for MediaWiki as well, and a new value takes the rows away. So
    * [[Swallowed.Refuse]], which the form without it means, refuses that. A call counts at any
    * depth of the value and in any tag in it, `<nowiki>` and the attributes of an opening tag
    * included, also when it only begins in the tag or when the tag never ends, but not one in a
    * comment. Names are compared as [[Document.templates]] does, so a call without a [[title]] is
    * never refused for this.
    *
    * [[Swallowed.Drop]] takes the calls away with the value; a template that rightly stands in a
    * value of itself needs it. All else that is refused is refused then too.
    */
  def set(name: String, value: String, swallowed: Swallowed): Edit =
    requireViewed()
    ArgumentEdit(document, this, name, value, swallowed).edit

  /** Removes the parameter `name`; [[Document.edited]] puts the change in the page. All arguments
    * of that name go, since an earlier one would count again without the last, each from its `|` to
    * the next one or to the `}}`, with its blanks and the comments in it. Those without a name
    * after a removed one without a name are written with their numbers. A call that lacks the
    * parameter gives an edit that changes nothing, so beside a `set` of that name the parameter is
    * added.
    *
    * The page read again has no value for this name, and every other parameter and call as before,
    * also where another page transcludes it. Where that cannot be promised, the removal is refused
    * with an [[EditRefusedException]] whose message tells the name and not the value:
    *   - in a call with a `<noinclude>`, `<onlyinclude>` or `<includeonly>` in it;
    *   - an argument with a part of a tag, in a page with such a mark;
    *   - a parameter without a name after this one that would lose its blanks with a name;
    *   - an argument after a text that the `}}` would be read into, as in `{{t|b=}|a=1}}`, also
    *     when others follow it, and the first one after a name that is a variable's without
    *     arguments;
    *   - an argument that holds another call of the same template; the form with [[Swallowed]] may
    *     drop it;
    *   - a call of a function or a variable, or of a name that no page can have.
    *
    * A call of a page read with [[Wikitext.parseTranscluded]] is a mistake of the program, for
    * which there is a plain `IllegalArgumentException`.
    */
  def remove(name: String): Edit = remove(name, Swallowed.Refuse)

  /** The same, told what to do with other calls of this template in the arguments that go, as in
    * [[set]]: [[Swallowed.Refuse]] refuses the removal, and [[Swallowed.Drop]] takes them away too.
    */
  def remove(name: String, swallowed: Swallowed): Edit =
    requireViewed()
    ArgumentRemoval(document, this, name, swallowed).edit

  private def requireViewed(): Unit =
    if document.reading != Reading.Viewed then
      throw IllegalArgumentException(
        "a page that is read as it is transcluded cannot be changed: parse its text as it is viewed"
      )

  /** The arguments with their names, a number for one without a name. */
  private[wikitext] lazy val parameters: Vector[CallParameter] =
    val numbers = plain.arguments.iterator.scanLeft(1): (number, argument) =>
      if argument.name.isEmpty then number + 1 else number
    plain.arguments.iterator
      .zip(numbers)
      .map: (argument, number) =>
        val name =
          argument.name.fold(number.toString)(part => Blanks.trimmed(document.kept(part)))
        CallParameter(name, argument)
      .toVector

  private lazy val positions: Map[String, Int] =
    parameters.iterator.map(_.name).zipWithIndex.toMap

  /** Which of [[parameters]] counts for `name`: the last one. */
  private[wikitext] def position(name: String): Option[Int] = positions.get(name)

  private lazy val allPositions: Map[String, Vector[Int]] =
    parameters.indices.toVector.groupBy(parameters(_).name)

  /** Those of [[parameters]] that have this name, in order. */
  private[wikitext] def positionsOf(name: String): Vector[Int] =
    allPositions.getOrElse(name, Vector.empty)

  private[wikitext] def repeatsName: Boolean = positions.size < parameters.size

  /** Whether the page may have another call here, or none, where it is transcluded. */
  private[wikitext] lazy val isCut: Boolean = document.surroundings.isCut(plain.span)

  /** The value of the parameter at `n`. */
  private[wikitext] def valueAt(n: Int): String =
    val argument = parameters(n).argument
    val kept = document.kept(argument.value)
    if argument.name.isEmpty then kept else Blanks.trimmed(kept)

  private[wikitext] lazy val lastNamed: Option[NamedArgument] =
    plain.arguments.reverseIterator
      .collectFirst { case Argument(Some(name), value) => NamedArgument(name, value) }

/** An argument with the `name` that counts, its number when it is written without one. */
private[wikitext] final case class CallParameter(name: String, argument: Argument)
