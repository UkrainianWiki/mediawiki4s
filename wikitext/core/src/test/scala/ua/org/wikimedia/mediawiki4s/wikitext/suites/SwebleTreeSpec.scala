package ua.org.wikimedia.mediawiki4s.wikitext.suites

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import SwebleTree.*

class SwebleTreeSpec extends AnyFlatSpec with Matchers:

  private def child(name: String, value: SwebleTree): Child = Child(Some(name), value)
  private def list(kind: String, values: SwebleTree*): Tree =
    Tree(kind, values.toVector.map(Child(None, _)))

  private val printed =
    """WtParsedWikitextPage(
      |	{P} entityMap = {
      |		[0] = WtTemplate(
      |				name = WtName[ [0] = "a" ]
      |			)
      |	}
      |	{P} warnings = C[
      |		Warning: x.wikitext:2:14: "a ( [ : it is so.,
      |		Warning: y.
      |	]
      |	[0] = WtSection(
      |		{P} level = 2
      |		{P} rtd = RTD[ "==" <o> "==" ]
      |		heading = WtHeading[],
      |		body = -
      |	),
      |	[1] = "b \"c\", [0] = WtX( \u0456\n",
      |	[2] = WtText(
      |		{A} warnings = C[ Warning (none): "d ( ]
      |		{P} content = "e"
      |	)
      |)
      |""".stripMargin

  private val tree: Tree = Tree(
    "WtParsedWikitextPage",
    Vector(
      Child(
        None,
        Tree(
          "WtSection",
          Vector(
            child("level", Word("2")),
            child("rtd", list("RTD", Text("=="), Word("<o>"), Text("=="))),
            child("heading", list("WtHeading")),
            child("body", Word("-"))
          )
        )
      ),
      Child(None, Text("b \"c\", [0] = WtX( і\n")),
      Child(None, Tree("WtText", Vector(child("content", Text("e")))))
    )
  )

  behavior of "SwebleTree"

  it should "read a printed tree without its warnings and its entity map" in {
    SwebleTree.read(printed) shouldBe tree
  }

  it should "give a node's children by name, those in its list, and every node in it" in {
    val section = tree.all.apply(1)
    section.child("level") shouldBe Some(Word("2"))
    section.child("title") shouldBe None
    tree.listed.size shouldBe 3
    tree.all.map(_.kind) shouldBe
      Vector("WtParsedWikitextPage", "WtSection", "RTD", "WtHeading", "WtText")
  }

  it should "refuse a tree that is cut, and text that is no tree" in {
    an[IllegalArgumentException] should be thrownBy SwebleTree.read(printed.dropRight(3))
    an[IllegalArgumentException] should be thrownBy SwebleTree.read("WtA[ [0] = \"b ]")
  }
