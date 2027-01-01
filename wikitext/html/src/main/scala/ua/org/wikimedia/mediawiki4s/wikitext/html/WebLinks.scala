package ua.org.wikimedia.mediawiki4s.wikitext.html

import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.title.{LinkRules, Title}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.ExpansionSite
import ua.org.wikimedia.mediawiki4s.wikitext.expand.filter.{Attribute, HtmlAttributes}

/** Writes the links to the web of the page `page` and records where they lead to. */
final private[html] class WebLinks(page: Title, site: ExpansionSite, rules: LinkRules):

  private val found = mutable.LinkedHashSet.empty[String]

  /** The addresses that were counted, as they were given: a page repeats them. */
  private val counted = mutable.LinkedHashSet.empty[String]

  /** The addresses outside the wiki, each once. */
  def addresses: Vector[String] = found.toVector

  /** What `read` gives, whose addresses do not count among those of the page. */
  def apart[A](read: => A): A =
    val (before, asGiven) = (found.size, counted.size)
    val made = read
    found.drop(before).foreach(found.remove)
    counted.drop(asGiven).foreach(counted.remove)
    made

  /** The link of the class `kind` with `inside`, HTML, to `address`, a clean one. */
  def recorded(address: String, inside: String, kind: String): String =
    record(address)
    link(relOf(address) ++ classOf(kind) :+ Attribute("href", address), inside)

  /** Counts `address` among those that the page leads to. */
  def record(address: String): Unit =
    if counted.add(address) then
      val normal = WebAddress.normal(address)
      if !WebAddress.isOf(site.general.server, normal) then found += normal

  /** The link of a number, as of `RFC 1`, which is not among the page's links. */
  def ofNumber(address: String, inside: String, kind: String): String =
    link(classOf(kind) ++ relOf(address) :+ Attribute("href", address), inside)

  private def classOf(kind: String) = Vector(Attribute("class", s"external $kind"))

  /** What a link to `address` tells programs that follow links. */
  def relOf(address: String): Vector[Attribute] =
    val isFollowed = !rules.noFollow || rules.noFollowNamespaces(page.ns) ||
      WebAddress.isIn(address, rules.noFollowDomains)
    if isFollowed then Vector.empty else Vector(Attribute("rel", "nofollow"))

  private def link(attributes: Vector[Attribute], inside: String): String =
    s"<a${HtmlAttributes.written(attributes)}>$inside</a>"
