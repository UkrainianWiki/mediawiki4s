package ua.org.wikimedia.mediawiki4s.wikitext.html.maps

import java.util.Locale

import ua.org.wikimedia.mediawiki4s.wikitext.expand.PhpJson

/** What the library that checks the data of maps takes for an address (`UriValidator`). */
private[maps] object MapAddress:

  def isValid(value: PhpJson): Boolean = value match
    case PhpJson.Text(text) =>
      text match
        case OfPlace(host, port) =>
          !host.contains("..") && Option(port).forall(isPort)
        case ByName(scheme, rest) => isRest(scheme.toLowerCase(Locale.ROOT), rest)
        case _                    => false
    case _ => false

  /** `0` counts as no port. */
  private def isPort(written: String): Boolean =
    val port = written.toInt
    written == "0" || (port >= 1 && port <= LastPort)

  private def isRest(scheme: String, rest: String): Boolean = scheme match
    case "mailto" => Mail.matches(rest)
    case "news"   => Group.matches(rest)
    case "tel"    => Phone.matches(rest)
    case _        => true

  private val LastPort = 65535

  private val OfPlace =
    ("(?i)[a-z][a-z0-9+.-]*+://(?:[^:@/?#]++(?::[^@/?#]*+)?@)?" +
      "([a-z0-9._~-]++|\\[[a-f0-9:.]++\\])(?::([0-9]{1,5}))?" +
      "(?:/[a-z0-9._~!$&'()*+,;=:@/%-]*+)?(?:\\?[^#]*+)?(?:#[^\n]*+)?\n?").r
  private val ByName = "(?i)(mailto|data|urn|news|tel|file):([^\n]+)\n?".r
  private val Mail = "[a-zA-Z0-9._%+-]++@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}+\n?".r
  private val Group = "(?i)[a-z0-9]++(?:\\.[a-z0-9]++)*+\n?".r
  private val Phone = "\\+?[0-9.() -]++\n?".r
