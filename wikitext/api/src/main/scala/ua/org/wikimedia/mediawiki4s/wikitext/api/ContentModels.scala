package ua.org.wikimedia.mediawiki4s.wikitext.api

import ua.org.wikimedia.mediawiki4s.title.{Namespace, Title}

/** What the text of a page is by its title alone, when nothing else tells: MediaWiki's own rule and
  * those of Scribunto and TemplateStyles.
  */
private[api] object ContentModels:

  val Wikitext: String = "wikitext"

  /** @param documentation
    *   the message `scribunto-doc-page-name`, `Module:$1/doc`
    */
  def of(title: Title, documentation: String): String =
    val name = title.text.value
    val isSubpage = name.contains('/')
    if title.ns == Module then
      if name.endsWith(".json") then "json"
      else if isDocumentation(name, documentation) then Wikitext
      else "Scribunto"
    else if title.ns == Namespace.Template && isSubpage && name.endsWith(".css") then
      "sanitized-css"
    else if title.ns == Namespace.MediaWiki || (title.ns == Namespace.User && isSubpage) then
      OfCode.collectFirst { case (end, model) if name.endsWith(end) => model }.getOrElse(Wikitext)
    else Wikitext

  private def isDocumentation(name: String, message: String): Boolean =
    val place = message.indexOf("$1")
    val end = if place < 0 then "" else message.substring(place + "$1".length)
    end.nonEmpty && name.length > end.length && name.endsWith(end)

  private val Module = Namespace(828) // scalafix:ok NoMagicNumber

  private val OfCode =
    Vector(".css" -> "css", ".js" -> "javascript", ".json" -> "json", ".vue" -> "vue")
