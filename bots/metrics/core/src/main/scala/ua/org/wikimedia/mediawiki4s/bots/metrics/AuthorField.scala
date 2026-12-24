package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.util.Locale

import scala.util.matching.Regex

/** The account that a file's description page names as its author. */
object AuthorField:

  /** The account of the first user link or user template in the `author` parameter of the page's
    * first `{{Information}}`; `None` when there is no such parameter or it names no account.
    *
    * A link may lead to a subpage or to another wiki (`[[:de:Benutzer:…]]`). A user page
    * transcluded as a credit (`{{User:…/Credit}}`) names its user.
    */
  def account(wikitext: String): Option[String] =
    val text = Comment.replaceAllIn(wikitext, "")
    for
      start <- Information.findFirstMatchIn(text)
      author <- parameter(text.substring(start.end), Author)
      name <- Mention.findAllMatchIn(author).flatMap(mentioned).nextOption()
    yield name

  private val Author = "author"
  private val Comment = """(?s)<!--.*?(?:-->|\z)""".r
  private val Information = """(?i)\{\{\s*(?:template\s*:\s*)?information\s*(?=\||\}\}|\z)""".r

  /** The target of a link, or the name of a template and its first argument, if any. */
  private val Mention =
    """\[\[(?<link>[^\[\]|]+)|\{\{(?<template>[^\[\]{}|]+)(?:\|(?<argument>[^\[\]{}|]+))?""".r

  /** What a template's text is cut by. */
  private val Mark = """\{\{|\}\}|\[\[|\]\]|\|""".r
  private val Pipe = "|"
  private val End = "}}"
  private val Nesting = Map("{{" -> 1, "[[" -> 1, "}}" -> -1, "]]" -> -1)

  /** The last value of the parameter `name` in `text`, which follows a template's name. A pipe
    * before text without a name does not end the value.
    */
  private def parameter(text: String, name: String): Option[String] =
    val parts = arguments(text)
    val at = parts.lastIndexWhere(part => nameOf(part).exists(_.equalsIgnoreCase(name)))
    Option.when(at >= 0) {
      val value = parts(at).drop(parts(at).indexOf('=') + 1)
      (value +: parts.drop(at + 1).takeWhile(nameOf(_).isEmpty)).mkString(Pipe)
    }

  /** The arguments up to the template's end, or to the text's when the template is not closed. */
  private def arguments(text: String): Vector[String] =
    val marks = Mark.findAllMatchIn(text).toVector
    // How deep in links and templates each mark stands.
    val depths =
      marks.scanLeft(0)((depth, mark) => (depth + Nesting.getOrElse(mark.matched, 0)).max(0))
    val inside = marks.zip(depths).takeWhile((mark, depth) => depth > 0 || mark.matched != End)
    val end = marks.lift(inside.size).fold(text.length)(_.start)
    val pipes = inside.collect { case (mark, 0) if mark.matched == Pipe => mark.start }
    pipes.zip(pipes.drop(1) :+ end).map((pipe, next) => text.substring(pipe + 1, next))

  /** The name before an argument's `=`; `None` for an argument without one. */
  private def nameOf(argument: String): Option[String] =
    argument.indexOf('=') match
      case -1 => None
      case at => Some(argument.take(at).trim).filterNot(_.exists(NotInNames))

  private val NotInNames = "[]{}".toSet

  private def mentioned(mention: Regex.Match): Option[String] =
    Option(mention.group("link")).orElse(Option(mention.group("template"))).flatMap { target =>
      if UserTemplates(folded(target)) then
        Option(mention.group("argument"))
          .map(FirstArgument.replaceFirstIn(_, ""))
          .flatMap(AccountName.normal)
      else linked(target)
    }

  private val FirstArgument = """^\s*1\s*=""".r

  /** The account whose page a link leads to, here or on another wiki, or a template is. */
  private def linked(target: String): Option[String] =
    val parts = target.trim.stripPrefix(":").split(':').toVector
    val (before, page) = parts.span(part => !AccountName.isUserNamespace(part))
    if before.forall(part => Interwiki.matches(folded(part))) then
      AccountName.normal(page.drop(1).mkString(":").takeWhile(c => c != '/' && c != '#'))
    else None

  private def folded(name: String): String =
    name.replace('_', ' ').trim.toLowerCase(Locale.ROOT)

  /** The templates of Commons whose first argument is an account's name. */
  private val UserTemplates = Set("u", "ul", "user", "user2", "user at project")

  /** A language's code, a project's short prefix or its name. */
  private val Interwiki =
    ("[a-z]{1,3}(?:-[a-z]+)*|simple|commons|meta|species|wikidata|wikimedia|wikipedia|" +
      "wiktionary|wikt|wikisource|wikibooks|wikinews|wikiquote|wikiversity|wikivoyage|voy").r
