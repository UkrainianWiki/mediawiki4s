package ua.org.wikimedia.mediawiki4s.wikitext.expand.filter

import ua.org.wikimedia.mediawiki4s.wikitext.expand.Escaping

/** Writes the attributes of the tags that MediaWiki itself makes (`Html::expandAttributes`). */
private[wikitext] object HtmlAttributes:

  /** Without an empty `class`. */
  def written(attributes: Vector[Attribute]): String =
    attributes
      .filterNot(one => one.name == "class" && one.value.isBlank)
      .map(one => s""" ${one.name}="${valueOf(one)}"""")
      .mkString

  private def valueOf(one: Attribute): String =
    if IsSwitch(one.name) then ""
    else
      val value =
        if IsList(one.name) then one.value.split(' ').filter(_.nonEmpty).distinct.mkString(" ")
        else one.value
      InTag.in(Escaping.htmlWithApostrophe(value))

  private val InTag =
    Escaping.Replacements("\n" -> "&#10;", "\r" -> "&#13;", "\t" -> "&#9;", "\u0338" -> "&#x338;")

  /** Attributes whose value means nothing, of those that a page may have. */
  private val IsSwitch = Set("itemscope", "reversed")
  private val IsList = Set("class", "rel")
