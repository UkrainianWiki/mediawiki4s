package smoke

import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Node
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.RecordReader
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Wiki
import kotlin.jvm.optionals.getOrNull

@JvmRecord
data class Built(val name: String, val year: Int)

private val BUILT =
    RecordReader.of(Built::class.java).named("name", "Name").named("year", "Year")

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
    val linked = Wiki.english().parse("{{Card|1650}} [[a]]")
    val call = linked.templates()[0].node()
    val places = listOf(linked.links()[0], call).map { it.span().start() }
    val parts = listOf(call.name(), call.arguments()[0]).map { linked.text(it) }
    check(places == listOf(14, 0) && parts == listOf("Card", "1650")) { "$places $parts" }
    val table = Wiki.english().parse("{|\n! Name !! Year\n|-\n| [[a]] || 1650\n|}").tables()[0]
    val built = table.records().get().map { it.to(BUILT).orElseThrow() }
    check(built == listOf(Built("a", 1650))) { "$built" }
    println("Kotlin: $changed")
}
