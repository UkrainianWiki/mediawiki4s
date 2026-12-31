package ua.org.wikimedia.mediawiki4s.wikitext

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** The package of the face for Java hides none that Scala code uses beside this one: were it called
  * `java`, neither of these would compile.
  */
class PackageNameSpec extends AnyFlatSpec with Matchers:

  "a file of the package wikitext" should "find Java's own classes" in {
    assertCompiles("""
      import java.time.Instant
      val names: java.util.List[String] = java.util.List.of("a")
      def now: Instant = Instant.now
    """)
  }

  "a file with everything of wikitext imported" should "find Java's own classes" in {
    assertCompiles("""
      object Program:
        import ua.org.wikimedia.mediawiki4s.wikitext.*
        import java.time.Instant
        val names: java.util.List[String] = java.util.List.of("a")
        def now: Instant = Instant.now
        def parsed(text: String, syntax: WikiSyntax): Document = Wikitext.parse(text, syntax)
    """)
  }
