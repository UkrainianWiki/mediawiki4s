package ua.org.wikimedia.mediawiki4s.wikitext

import scala.collection.immutable.SeqMap

/** A template's call: its name as the page writes it, without blanks around it, and its parameters
  * by their names, in the order of the page. A parameter without a name has its number, from `1`.
  * The values are wikitext, without blanks around them. Comments are in none of these. Of a name
  * given twice the last value counts, as on the wiki.
  */
final case class Template(templateName: String, params: SeqMap[String, String]):

  /** Whether this is a call of the template `name`, by the wiki's rule for names
    * ([[TemplateName.canonical]]).
    */
  def isNamed(name: String): Boolean =
    TemplateName.canonical(templateName) == TemplateName.canonical(name)

  /** The value of a parameter; `None` when the call does not have it. */
  def getParamOpt(name: String): Option[String] = params.get(name)
