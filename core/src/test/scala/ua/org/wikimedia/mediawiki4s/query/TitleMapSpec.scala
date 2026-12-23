package ua.org.wikimedia.mediawiki4s.query

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class TitleMapSpec extends AnyFlatSpec with Matchers:

  private val m = TitleMap.fromQuery(
    ujson
      .read(
        """{"normalized":[{"fromencoded":false,"from":"main_Page","to":"Main Page"}],"redirects":[{"from":"Main Page","to":"Example Home","tofragment":"Top"}]}"""
      )
      .obj
  )

  "resolve" should "walk normalized, then redirects" in {
    m.resolve("main_Page") shouldBe "Example Home"
    m.resolve("Other") shouldBe "Other"
    m.redirects("Main Page") shouldBe TitleMap.Redirect("Example Home", Some("Top"), None)
  }

  it should "apply converted after normalized" in {
    val c = TitleMap.fromQuery(
      ujson
        .read(
          """{"converted":[{"from":"a","to":"b"}],"redirects":[{"from":"b","to":"c","tointerwiki":"fr"}]}"""
        )
        .obj
    )
    c.resolve("a") shouldBe "b"
    c.redirects("b") shouldBe TitleMap.Redirect("c", None, Some("fr"))
  }

  it should "keep the converted title when it is the title asked, normalized away and back" in {
    val back = TitleMap(Map("A" -> "B"), Map("B" -> "A"), Map.empty)
    back.path("A") shouldBe Vector("A", "B", "A")
    back.resolve("A") shouldBe "A"
  }

  it should "stop on a redirect loop" in {
    val loop = TitleMap.fromQuery(
      ujson
        .read("""{"redirects":[{"from":"A","to":"B"},{"from":"B","to":"A"}]}""")
        .obj
    )
    loop.resolve("A") shouldBe "B"
  }

  "path" should "give every title resolve passes through, the asked one first" in {
    m.path("main_Page") shouldBe Vector("main_Page", "Main Page", "Example Home")
    m.path("Other") shouldBe Vector("Other")
    val c = TitleMap.fromQuery(
      ujson
        .read(
          """{"normalized":[{"from":"a_1","to":"A 1"}],"converted":[{"from":"A 1","to":"B 1"}],"redirects":[{"from":"B 1","to":"C"},{"from":"C","to":"D","tointerwiki":"fr"}]}"""
        )
        .obj
    )
    c.path("a_1") shouldBe Vector("a_1", "A 1", "B 1", "C")
    c.path("a_1").last shouldBe c.resolve("a_1")
    val loop = TitleMap.fromQuery(
      ujson.read("""{"redirects":[{"from":"A","to":"B"},{"from":"B","to":"A"}]}""").obj
    )
    loop.path("A") shouldBe Vector("A", "B")
  }

  "fromQuery" should "treat absent sections as empty" in {
    TitleMap.fromQuery(ujson.Obj()) shouldBe TitleMap.empty
  }

  "++" should "join the sections" in {
    (TitleMap.empty ++ m) shouldBe m
    (m ++ TitleMap.empty) shouldBe m
  }

  private def redirects(entries: (String, TitleMap.Redirect)*) =
    TitleMap(Map.empty, Map.empty, entries.toMap)

  "resolve" should "not follow a redirect to another wiki" in {
    val t = redirects(
      "X" -> TitleMap.Redirect("Foo", None, Some("fr")),
      "Foo" -> TitleMap.Redirect("Bar", None, None)
    )
    t.resolve("X") shouldBe "X"
  }

  it should "stop before an interwiki hop of a local chain" in {
    val t = redirects(
      "a" -> TitleMap.Redirect("b", None, None),
      "b" -> TitleMap.Redirect("c", None, Some("fr"))
    )
    t.resolve("a") shouldBe "b"
  }

  it should "resolve a title that maps to itself to itself" in {
    redirects("a" -> TitleMap.Redirect("a", None, None)).resolve("a") shouldBe "a"
  }

  "++" should "let the later batch win when both name a key" in {
    val earlier = TitleMap(Map("a" -> "A1"), Map.empty, Map.empty)
    val later = TitleMap(Map("a" -> "A2"), Map.empty, Map.empty)
    (earlier ++ later).normalized shouldBe Map("a" -> "A2")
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
    encoded.resolve("Caf\u00e9_x") shouldBe "Caf\u00e9 x"
    encoded.normalized.keySet shouldBe Set("Caf\u00e9_x", "a%20b")
  }
