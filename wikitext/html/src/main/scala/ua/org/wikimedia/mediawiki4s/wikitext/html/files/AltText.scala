package ua.org.wikimedia.mediawiki4s.wikitext.html.files

import ua.org.wikimedia.mediawiki4s.wikitext.expand.tidy.PlainText

/** The text of HTML for an attribute (`Parser::stripAltText`). */
private[html] object AltText:

  /** The text of `html`, whose marks are put back, with one blank for each run of them. */
  def of(html: String): String =
    // A code without its `;` is none in wikitext, but would be one in HTML.
    val text = PlainText.of(Unfinished.replaceAllIn(html, "&amp;"))
    Blanks.replaceAllIn(text, " ").trim

  private val Blanks = "[ \\r\\n\\t]+".r

  /** A `&` before one of the names that HTML reads without a `;` too. */
  private val Unfinished =
    ("&(?=(?:A(?:Elig|MP|acute|circ|grave|ring|tilde|uml)|C(?:OPY|cedil)|E(?:TH|acute|circ|grave|uml)|" +
      "GT|I(?:acute|circ|grave|uml)|LT|Ntilde|O(?:acute|circ|grave|slash|tilde|uml)|QUOT|REG|THORN|" +
      "U(?:acute|circ|grave|uml)|Yacute|a(?:acute|c(?:irc|ute)|elig|grave|mp|ring|tilde|uml)|brvbar|" +
      "c(?:cedil|edil|urren)|cent(?!erdot;)|copy(?!sr;)|deg|divide(?!ontimes;)|" +
      "e(?:acute|circ|grave|th|uml)|frac(?:1(?:2|4)|34)|" +
      "gt(?!c(?:c|ir)|dot|lPar|quest|r(?:a(?:pprox|rr)|dot|eq(?:less|qless)|less|sim);)|" +
      "i(?:acute|circ|excl|grave|quest|uml)|laquo|" +
      "lt(?!c(?:c|ir)|dot|hree|imes|larr|quest|r(?:Par|i(?:e|f|));)|m(?:acr|i(?:cro|ddot))|" +
      "n(?:bsp|tilde)|not(?!in(?:E|dot|v(?:a|b|c)|)|ni(?:v(?:a|b|c)|);)|" +
      "o(?:acute|circ|grave|rd(?:f|m)|slash|tilde|uml)|p(?:lusmn|ound)|para(?!llel;)|quot|" +
      "r(?:aquo|eg)|s(?:ect|hy|up(?:1|2|3)|zlig)|thorn|times(?!b(?:ar|)|d;)|" +
      "u(?:acute|circ|grave|ml|uml)|y(?:acute|en|uml))(?:[^;]|$))").r
