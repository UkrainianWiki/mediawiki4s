package smoke

import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Node
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Wiki
import kotlin.jvm.optionals.getOrNull

/** A program in Kotlin on the published artifact, built with Maven. */
fun main() {
    val page = Wiki.english().parse("{{Card|year=1650}} {{card}} == x ==")
    val years = page.templates("Card").map { it.value("year").getOrNull() }
    check(years == listOf("1650", null)) { "values: $years" }
    val changed = page.edited(page.templates("Card").map { it.set("year", "1651") })
    check(changed == "{{Card|year=1651}} {{card|year=1651}} == x ==") { changed }
    val kinds = page.all().toList().map { node ->
        when (node) {
            is Node.Call -> "call"
            is Node.Text -> "text"
            else -> "other"
        }
    }
    check(kinds.count { it == "call" } == 2) { "$kinds" }
    println("Kotlin: $changed")
}
