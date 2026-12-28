package ua.org.wikimedia.mediawiki4s.wikitext.html

import java.util.regex.Pattern

/** Lines across the page: `-----` at the start of a line. */
private[html] object Rules:

  private val Rule = Pattern.compile("(?dm)^-----*+")

  def read(text: String): String = Rule.matcher(text).replaceAll("<hr />")
