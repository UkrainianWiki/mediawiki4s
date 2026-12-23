package ua.org.wikimedia.mediawiki4s.title

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.modules
import ua.org.wikimedia.mediawiki4s.testkit.*

class TitleCodecSpec extends AnyFlatSpec with Matchers:

  import Namespace.Case.{CaseSensitive, FirstLetter}

  private def ns(id: Int, name: String, canonical: Option[String], rule: Namespace.Case) =
    Namespace(id, name, canonical, rule)

  private val site = SiteInfo(
    SiteInfo.General(
      sitename = "Example Wiki",
      mainpage = "Main Page",
      base = "https://example.org/wiki/Main_Page",
      generator = "MediaWiki 1.43.0",
      caseRule = FirstLetter,
      lang = "uk",
      server = "https://example.org",
      articlepath = "/wiki/$1",
      scriptpath = "/w",
      wikiid = "examplewiki",
      maxuploadsize = None,
      minuploadchunksize = 1024L
    ),
    Vector(
      ns(-1, "Спеціальна", Some("Special"), FirstLetter),
      ns(0, "", None, FirstLetter),
      ns(1, "Talk", Some("Talk"), FirstLetter),
      ns(4, "Example Wiki", Some("Project"), FirstLetter),
      ns(6, "Файл", Some("File"), FirstLetter),
      ns(10, "Шаблон", Some("Template"), FirstLetter),
      ns(14, "Категорія", Some("Category"), FirstLetter),
      ns(100, "Lexeme", None, CaseSensitive)
    ),
    Vector(SiteInfo.NamespaceAlias(6, "Image"), SiteInfo.NamespaceAlias(4, "EW")),
    Vector(
      SiteInfo.Interwiki("w", "https://w.example.org/$1", false, None),
      SiteInfo.Interwiki("commons", "https://c.example.org/$1", false, None)
    ),
    Vector.empty
  )

  private val codec = TitleCodec(site)

  private val vectors: Seq[(String, Title, String)] = Seq(
    ("main_Page", Title(0, "Main Page"), "Main Page"),
    ("  talk :  main   page ", Title(1, "Main page"), "Talk:Main page"),
    ("файл:приклад.jpg", Title(6, "Приклад.jpg"), "Файл:Приклад.jpg"),
    ("FILE:example.jpg", Title(6, "Example.jpg"), "Файл:Example.jpg"),
    ("Image:Example.jpg", Title(6, "Example.jpg"), "Файл:Example.jpg"),
    ("ew:about", Title(4, "About"), "Example Wiki:About"),
    ("project:About", Title(4, "About"), "Example Wiki:About"),
    ("Lexeme:lowercase", Title(100, "lowercase"), "Lexeme:lowercase"),
    ("Шаблон:Foo#Section_1", Title(10, "Foo", Some("Section 1")), "Шаблон:Foo"),
    (":Категорія:Foo", Title(14, "Foo"), "Категорія:Foo"),
    ("w:foo bar", Title(0, "foo bar", None, Some("w")), "w:foo bar"),
    ("W:Foo", Title(0, "Foo", None, Some("w")), "w:Foo"),
    ("Foo:Bar", Title(0, "Foo:Bar"), "Foo:Bar"),
    ("Talk:File:X", Title(1, "File:X"), "Talk:File:X"),
    ("éclair", Title(0, "Éclair"), "Éclair"),
    ("ßtest", Title(0, "ßtest"), "ßtest"),
    ("Main Page", Title(0, "Main Page"), "Main Page"),
    ("A" * 255, Title(0, "A" * 255), "A" * 255)
  )

  "parse" should "normalise each vector" in {
    for (input, title, formatted) <- vectors do
      withClue(s"input '$input': ") {
        codec.parse(input) shouldBe Right(title)
        codec.normalize(input) shouldBe Right(formatted)
      }
  }

  it should "reject what is no title" in {
    codec.parse("") shouldBe Left(TitleError.Empty)
    codec.parse("   ") shouldBe Left(TitleError.Empty)
    codec.parse("Talk:") shouldBe Left(TitleError.Empty)
    codec.parse("#top") shouldBe Left(TitleError.Empty)
    codec.parse("Bad<Title") shouldBe Left(TitleError.IllegalCharacter('<'))
    codec.parse("A|B") shouldBe Left(TitleError.IllegalCharacter('|'))
    codec.parse("A" * 256) shouldBe Left(TitleError.TooLong(256))
  }

  it should "reject control characters and count bytes, not characters" in {
    codec.parse("A\u0001B") shouldBe Left(TitleError.IllegalCharacter('\u0001'))
    codec.parse("A\u007fB") shouldBe Left(TitleError.IllegalCharacter('\u007f'))
    codec.parse("A\tB") shouldBe Left(TitleError.IllegalCharacter('\t'))
    codec.parse("{x}") shouldBe Left(TitleError.IllegalCharacter('{'))
    codec.parse("Ф" * 128) shouldBe Left(TitleError.TooLong(256))
    codec.parse("Ф" * 127).isRight shouldBe true
  }

  it should "treat every space-like character of rule 1 as a space" in {
    val chars = Seq('_', '\u00a0', '\u1680', '\u180e') ++ ('\u2000' to '\u200a') ++
      Seq('\u2028', '\u2029', '\u202f', '\u205f', '\u3000')
    chars should have size 20
    for ch <- chars do
      withClue(f"U+${ch.toInt}%04X: ") {
        codec.parse(s"Main${ch}Page") shouldBe Right(Title(0, "Main Page"))
      }
  }

  it should "ignore case and underscores in a namespace name" in {
    codec.parse("example_wiki:About") shouldBe Right(Title(4, "About"))
    codec.parse("EXAMPLE WIKI : about") shouldBe Right(Title(4, "About"))
  }

  it should "keep an interwiki title with an empty text, and only examine the first prefix" in {
    codec.parse("w:") shouldBe Right(Title(0, "", None, Some("w")))
    codec.normalize("w:") shouldBe Right("w:")
    codec.parse("w:Talk:foo") shouldBe Right(Title(0, "Talk:foo", None, Some("w")))
    codec.parse("Foo:w:bar") shouldBe Right(Title(0, "Foo:w:bar"))
    codec.parse("Talk:w:bar") shouldBe Right(Title(1, "W:bar"))
    codec.parse("w:Bad<") shouldBe Left(TitleError.IllegalCharacter('<'))
  }

  it should "work on code points" in {
    val deseretSmall = new String(Character.toChars(0x10428))
    val deseretCapital = new String(Character.toChars(0x10400))
    codec.parse(deseretSmall + "x") shouldBe Right(Title(0, deseretCapital + "x"))
    codec.parse("\u0301a") shouldBe Right(Title(0, "\u0301a"))
  }

  it should "allow 512 bytes in the Special namespace and 255 elsewhere" in {
    codec.parse("Special:" + "a" * 300) shouldBe Right(Title(-1, "A" + "a" * 299))
    codec.parse("Special:" + "a" * 512).isRight shouldBe true
    codec.parse("Special:" + "a" * 513) shouldBe Left(TitleError.TooLong(513))
    codec.parse("Talk:" + "a" * 256) shouldBe Left(TitleError.TooLong(256))
  }

  it should "reject a text that starts with a colon, and stay idempotent" in {
    val colon = Left(TitleError.IllegalCharacter(':'))
    codec.parse("::Foo") shouldBe colon
    codec.parse("::::") shouldBe colon
    codec.parse("Talk::Foo") shouldBe colon
    codec.parse("w::Foo") shouldBe Right(Title(0, ":Foo", None, Some("w")))
    codec.normalize("w::Foo") shouldBe Right("w::Foo")
    codec.normalize("w::Foo").flatMap(codec.normalize) shouldBe Right("w::Foo")
    val extra = Seq("w:", "w:Talk:foo", "Foo:w:bar", "Talk:w:bar", "example_wiki:About", "Foo#x")
    for input <- vectors.map((input, _, _) => input) ++ extra do
      codec.normalize(input).foreach { once =>
        withClue(s"input '$input': ")(codec.normalize(once) shouldBe Right(once))
      }
  }

  it should "resolve a name collision by class: canonical, then alias, then local name" in {
    val clash = TitleCodec(
      site.copy(
        namespaces = site.namespaces :+ ns(102, "File", None, CaseSensitive)
          :+ ns(103, "Zed", None, CaseSensitive),
        namespaceAliases = site.namespaceAliases :+ SiteInfo.NamespaceAlias(4, "Zed")
      )
    )
    clash.namespaceId("file") shouldBe Some(6)
    clash.parse("File:x").map(_.ns) shouldBe Right(6)
    clash.namespaceId("zed") shouldBe Some(4)
  }

  "format" should "never emit the fragment" in {
    codec.format(Title(1, "Foo", Some("x"))) shouldBe "Talk:Foo"
  }

  "same" should "compare normalised titles and ignore the fragment" in {
    codec.same("main_Page", "Main Page#x") shouldBe true
    codec.same("File:A.jpg", "image:a.jpg") shouldBe true
    codec.same("Lexeme:a", "Lexeme:A") shouldBe false
    codec.same("Bad<Title", "Bad<Title") shouldBe false
  }

  "namespaceId" should "know local names, canonical names and aliases whatever their case" in {
    codec.namespaceId("файл") shouldBe Some(6)
    codec.namespaceId("FILE") shouldBe Some(6)
    codec.namespaceId("image") shouldBe Some(6)
    codec.namespaceId("example_wiki") shouldBe Some(4)
    codec.namespaceId("") shouldBe None
    codec.namespaceId("Nope") shouldBe None
    codec.namespace(100).map(_.caseRule) shouldBe Some(Namespace.Case.CaseSensitive)
  }

  "TitleCodec" should "be built from a recorded site" in {
    val recorded =
      modules.SiteInfo.read(ujson.read(Fixtures.load("/siteinfo", "site"))("query").obj)
    val c = TitleCodec(recorded)
    // Alias "Image" -> namespace 6, local name "Файл"; case-sensitive, so the lower case stays.
    c.normalize("image:example.jpg") shouldBe Right("Файл:example.jpg")
    // Canonical "Project" -> namespace 4 (local "Вікісловник"), case-sensitive: "about" stays.
    c.parse("project:about") shouldBe Right(Title(4, "about"))
    c.parse("вікісловник:about").map(_.ns) shouldBe Right(4)
    // "w" is an interwiki prefix of the recorded site; the text is kept as written.
    c.parse("w:Example") shouldBe Right(Title(0, "Example", None, Some("w")))
    c.parse("w:example").map(_.text) shouldBe Right("example")
  }

  "Title.fromPrefixed" should "cut the namespace prefix of an API title" in {
    Title.fromPrefixed(4, "Project:Example page") shouldBe Title(4, "Example page")
    Title.fromPrefixed(0, "Example: with a colon") shouldBe Title(0, "Example: with a colon")
    Title.fromPrefixed(6, "File:Example_image.png") shouldBe Title(6, "Example image.png")
    Title.fromPrefixed(4, "No_prefix") shouldBe Title(4, "No prefix")
  }

  "Namespace.CanonicalNames" should "name every core namespace but the main one" in {
    Namespace.CanonicalNames.keySet shouldBe ((-2 to 15).toSet - Namespace.Main)
  }

  "UserName.same" should "read an underscore as a space and fold nothing else" in {
    UserName.same("Example_User", "Example User") shouldBe true
    UserName.same("ExampleUser", "exampleUser") shouldBe false
    UserName.canonical("Example_User_2") shouldBe "Example User 2"
  }

  "TitleCodec" should "be buildable from namespaces alone" in {
    TitleCodec(
      Vector(
        Namespace(0, "", None, Namespace.Case.FirstLetter),
        Namespace(6, "File", Some("File"), Namespace.Case.FirstLetter)
      )
    ).normalize("file:example_image.png") shouldBe Right("File:Example image.png")
  }

  it should "upper-case the first letter in a namespace the parts do not list" in {
    TitleCodec(Vector.empty).parse("example") shouldBe Right(Title(0, "Example"))
  }
