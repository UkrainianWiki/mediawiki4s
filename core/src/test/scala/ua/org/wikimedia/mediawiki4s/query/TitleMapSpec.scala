package ua.org.wikimedia.mediawiki4s.query

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.title.PageTitle

class TitleMapSpec extends AnyFlatSpec with Matchers:

  private val m = TitleMap.fromQuery(
    ujson
      .read(
        """{"normalized":[{"fromencoded":false,"from":"main_Page","to":"Main Page"}],"redirects":[{"from":"Main Page","to":"Example Home","tofragment":"Top"}]}"""
      )
      .obj
  )

  "resolve" should "take and give typed titles" in {
    m.resolve(PageTitle("main_Page")) shouldBe PageTitle("Example Home")
    m.path(PageTitle("Main Page")) shouldBe Vector(
      PageTitle("Main Page"),
      PageTitle("Example Home")
    )
  }

  it should "walk normalized, then redirects" in {
    m.resolve(PageTitle("main_Page")) shouldBe PageTitle("Example Home")
    m.resolve(PageTitle("Other")) shouldBe PageTitle("Other")
    m.redirects(PageTitle("Main Page")) shouldBe TitleMap.Redirect(
      PageTitle("Example Home"),
      Some("Top"),
      None
    )
  }

  it should "apply converted after normalized" in {
    val c = TitleMap.fromQuery(
      ujson
        .read(
          """{"converted":[{"from":"a","to":"b"}],"redirects":[{"from":"b","to":"c","tointerwiki":"fr"}]}"""
        )
        .obj
    )
    c.resolve(PageTitle("a")) shouldBe PageTitle("b")
    c.redirects(PageTitle("b")) shouldBe TitleMap.Redirect(PageTitle("c"), None, Some("fr"))
  }

  it should "keep the converted title when it is the title asked, normalized away and back" in {
    val back = TitleMap(
      Map(PageTitle("A") -> PageTitle("B")),
      Map(PageTitle("B") -> PageTitle("A")),
      Map.empty
    )
    back.path(PageTitle("A")) shouldBe Vector(PageTitle("A"), PageTitle("B"), PageTitle("A"))
    back.resolve(PageTitle("A")) shouldBe PageTitle("A")
  }

  it should "stop on a redirect loop" in {
    val loop = TitleMap.fromQuery(
      ujson
        .read("""{"redirects":[{"from":"A","to":"B"},{"from":"B","to":"A"}]}""")
        .obj
    )
    loop.resolve(PageTitle("A")) shouldBe PageTitle("B")
  }

  "path" should "give every title resolve passes through, the asked one first" in {
    m.path(PageTitle("main_Page")) shouldBe Vector(
      PageTitle("main_Page"),
      PageTitle("Main Page"),
      PageTitle("Example Home")
    )
    m.path(PageTitle("Other")) shouldBe Vector(PageTitle("Other"))
    val c = TitleMap.fromQuery(
      ujson
        .read(
          """{"normalized":[{"from":"a_1","to":"A 1"}],"converted":[{"from":"A 1","to":"B 1"}],"redirects":[{"from":"B 1","to":"C"},{"from":"C","to":"D","tointerwiki":"fr"}]}"""
        )
        .obj
    )
    c.path(PageTitle("a_1")) shouldBe Vector(
      PageTitle("a_1"),
      PageTitle("A 1"),
      PageTitle("B 1"),
      PageTitle("C")
    )
    c.path(PageTitle("a_1")).last shouldBe c.resolve(PageTitle("a_1"))
    val loop = TitleMap.fromQuery(
      ujson.read("""{"redirects":[{"from":"A","to":"B"},{"from":"B","to":"A"}]}""").obj
    )
    loop.path(PageTitle("A")) shouldBe Vector(PageTitle("A"), PageTitle("B"))
  }

  "fromQuery" should "treat absent sections as empty" in {
    TitleMap.fromQuery(ujson.Obj()) shouldBe TitleMap.empty
  }

  "++" should "join the sections" in {
    (TitleMap.empty ++ m) shouldBe m
    (m ++ TitleMap.empty) shouldBe m
  }

  private def redirects(entries: (PageTitle, TitleMap.Redirect)*) =
    TitleMap(Map.empty, Map.empty, entries.toMap)

  "resolve" should "not follow a redirect to another wiki" in {
    val t = redirects(
      PageTitle("X") -> TitleMap.Redirect(PageTitle("Foo"), None, Some("fr")),
      PageTitle("Foo") -> TitleMap.Redirect(PageTitle("Bar"), None, None)
    )
    t.resolve(PageTitle("X")) shouldBe PageTitle("X")
  }

  it should "stop before an interwiki hop of a local chain" in {
    val t = redirects(
      PageTitle("a") -> TitleMap.Redirect(PageTitle("b"), None, None),
      PageTitle("b") -> TitleMap.Redirect(PageTitle("c"), None, Some("fr"))
    )
    t.resolve(PageTitle("a")) shouldBe PageTitle("b")
  }

  it should "resolve a title that maps to itself to itself" in {
    redirects(PageTitle("a") -> TitleMap.Redirect(PageTitle("a"), None, None))
      .resolve(PageTitle("a")) shouldBe PageTitle("a")
  }

  "++" should "let the later batch win when both name a key" in {
    val earlier = TitleMap(Map(PageTitle("a") -> PageTitle("A1")), Map.empty, Map.empty)
    val later = TitleMap(Map(PageTitle("a") -> PageTitle("A2")), Map.empty, Map.empty)
    (earlier ++ later).normalized shouldBe Map(PageTitle("a") -> PageTitle("A2"))
  }

  "fromQuery" should "decode a percent-encoded from when the entry says fromencoded" in {
    val encoded = TitleMap.fromQuery(
      ujson.Obj(
        "normalized" -> ujson.Arr(
          ujson.Obj("fromencoded" -> true, "from" -> "Caf%C3%A9_x", "to" -> "Caf\u00e9 x"),
          ujson.Obj("fromencoded" -> false, "from" -> "a%20b", "to" -> "A%20b")
        )
      )
    )
    encoded.resolve(PageTitle("Caf\u00e9_x")) shouldBe PageTitle("Caf\u00e9 x")
    encoded.normalized.keySet shouldBe Set(PageTitle("Caf\u00e9_x"), PageTitle("a%20b"))
  }
