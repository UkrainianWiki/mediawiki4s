package ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto

import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.title.{Namespace, Title}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.ScriptFrame.Template
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Php, Ready, ScriptFrame, ScriptPage}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto.PhpArray.Key
import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.LuaString
import ua.org.wikimedia.mediawiki4s.wikitext.lua.vm.{Holder, Live, Meter}

import Frames.*

/** The frames that the running module knows, by their names in `mw.lua`, and what it can ask of
  * them (`LuaEngine`). Every refusal goes to `fail`, for the module to catch.
  */
private[lua] final class Frames(page: ScriptPage, meter: Meter, fail: String => Nothing)
    extends Holder:

  // scalafix:off DisableSyntax.var
  private var known = mutable.HashMap.empty[String, ScriptFrame]

  /** What was expanded for the running module, so that it gets the same text again. */
  private var expanded = mutable.LinkedHashMap.empty[Asked, String]

  /** How long the texts of all these are, for the modules around the running one too. */
  private var characters = 0L
  // scalafix:on DisableSyntax.var

  private[lua] def addTo(live: Live): Unit = live.add(characters)

  private def hold(count: Long): Unit =
    characters += count
    meter.take(count)

  /** Runs `run` with `frame` as the one of the module that is called. */
  def within[A](frame: ScriptFrame)(run: => A): A =
    val (knownBefore, expandedBefore, charactersBefore) = (known, expanded, characters)
    known = mutable.HashMap("current" -> frame)
    frame.parent.foreach(parent => known("parent") = parent)
    expanded = mutable.LinkedHashMap.empty
    try run
    finally
      known = knownBefore
      expanded = expandedBefore
      characters = charactersBefore

  def isKnown(id: String): Boolean = known.contains(id)

  def titleOf(id: String): String = frame(id).title.value

  def argument(id: String, name: String): Option[String] = frame(id).argument(name)

  def arguments(id: String): Vector[(Key, String)] =
    frame(id).arguments.map((name, value) => PhpArray.key(name) -> value)

  private def frame(id: String): ScriptFrame =
    if id == "empty" then page.empty else known.getOrElse(id, fail("invalid frame ID"))

  /** The name of a new frame. */
  def child(id: String, title: Option[String], arguments: Vector[(Key, String)]): String =
    if known.size > MostFrames then fail("newChild: too many frames")
    val parent = frame(id)
    val page = title.map(titled(_, Namespace.Main, "newChild: invalid title"))
    val name = s"frame${known.size}"
    hold(lengthOf(arguments))
    known(name) = parent.child(page, arguments.map(ready))
    name

  private def titled(text: String, namespace: Namespace, refusal: String): Title =
    page.titles.read(text, namespace).getOrElse(fail(refusal))

  private def ready(key: Key, value: String): Ready =
    Ready(key.toString, value, isNamed = key.isInstanceOf[String])

  def template(id: String, name: String, arguments: Vector[(Key, String)]): String =
    val asking = frame(id)
    val title = titled(name, Namespace.Template, s"expandTemplate: invalid title \"$name\"")
    val asked = Asked.Page(id, page.titles.format(title), arguments)
    def refuse(why: String) = fail(s"expandTemplate: $why")
    expanded.getOrElse(
      asked,
      asking.template(title, arguments.map(ready)) match
        case Template.Expanded(text) => keep(asked, text)
        case Template.TooDeep        => refuse("template depth limit exceeded")
        case Template.Missing        => refuse(s"template \"$name\" does not exist")
        case Template.Loop           => refuse("template loop detected")
    )

  def preprocess(id: String, text: LuaString): String =
    val asking = frame(id)
    // MediaWiki does so, which counts when it is a limit that an argument passes
    asking.arguments: Unit
    val asked = Asked.Text(id, text)
    expanded.getOrElse(
      asked, {
        val lines = Utf8.repaired(text).replace("\r\n", "\n").replace('\r', '\n')
        keep(asked, asking.preprocess(lines))
      }
    )

  private def keep(asked: Asked, text: String): String =
    if expanded.size > MostKept then
      val (oldest, result) = expanded.head
      characters -= oldest.length + result.length
      expanded.remove(oldest): Unit
    hold(asked.length + text.length)
    expanded(asked) = text
    text

  /** What the parser function `written` gives, which may have its first argument after a `:`. */
  def function(id: String, written: String, arguments: Vector[(Key, String)]): String =
    val asking = frame(id)
    val listed = arguments.collect { case (_: Long, value) => value }
    val named = arguments
      .collect { case (name: String, value) => Ready(name, value, isNamed = true) }
      .sortBy(ready => LuaString.of(ready.name).raw)
    val colon = written.indexOf(':')
    val (name, all) =
      if colon < 0 then (written, listed)
      else (written.substring(0, colon), Php.trimmed(written.substring(colon + 1)) +: listed)
    val first = all.headOption.getOrElse(fail(WithoutArgument))
    val others = all
      .drop(1)
      .zipWithIndex
      .map((value, index) => Ready((index + 1).toString, value, isNamed = false))
    asking
      .function(name, first, others ++ named)
      .getOrElse(fail(s"callParserFunction: function \"$name\" was not found"))

private object Frames:

  /** What a module has had expanded. */
  private enum Asked:
    /** How long its texts are. */
    def length: Long = this match
      case Page(_, title, arguments) => title.length + lengthOf(arguments)
      case Text(_, text)             => text.length.toLong

    case Page(frame: String, title: String, arguments: Vector[(Key, String)])
    case Text(frame: String, text: LuaString)

  private def lengthOf(arguments: Vector[(Key, String)]): Long =
    arguments.iterator.map((key, value) => key.toString.length.toLong + value.length).sum

  private val MostFrames = 100
  private val MostKept = 100

  private val WithoutArgument =
    "callParserFunction: At least one unnamed parameter (the parameter that comes after the " +
      "colon in wikitext) must be provided"
