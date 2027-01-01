package ua.org.wikimedia.mediawiki4s.title

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.modules
import ua.org.wikimedia.mediawiki4s.testkit.*

class TitleCodecSpec extends AnyFlatSpec with Matchers:

  import NamespaceInfo.Case.{CaseSensitive, FirstLetter}

  private def ns(id: Namespace, name: String, canonical: Option[String], rule: NamespaceInfo.Case) =
    NamespaceInfo(id, name, canonical, rule)

  private val site = SiteInfo(
    SiteInfo.General(
      sitename = "Example Wiki",
      mainpage = PageTitle("Main Page"),
      base = "https://example.org/wiki/Main_Page",
      generator = "MediaWiki 1.43.0",
      caseRule = FirstLetter,
      lang = "uk",
      server = "https://example.org",
      articlepath = "/wiki/$1",
      scriptpath = "/w",
      wikiid = "examplewiki",
      maxuploadsize = None,
      minuploadchunksize = 1024L,
      miserMode = false,
      timezone = "UTC"
    ),
    Vector(
      ns(Namespace.Special, "Спеціальна", Some("Special"), FirstLetter),
      ns(Namespace.Main, "", None, FirstLetter),
      ns(Namespace.Talk, "Talk", Some("Talk"), FirstLetter),
      ns(Namespace.Project, "Example Wiki", Some("Project"), FirstLetter),
      ns(Namespace.File, "Файл", Some("File"), FirstLetter),
      ns(Namespace.Template, "Шаблон", Some("Template"), FirstLetter),
      ns(Namespace.Category, "Категорія", Some("Category"), FirstLetter),
      ns(Namespace(100), "Lexeme", None, CaseSensitive)
    ),
    Vector(
      SiteInfo.NamespaceAlias(Namespace.File, "Image"),
      SiteInfo.NamespaceAlias(Namespace.Project, "EW")
    ),
    Vector(
      SiteInfo.Interwiki("w", "https://w.example.org/$1", false, None),
      SiteInfo.Interwiki("commons", "https://c.example.org/$1", false, None)
    ),
    Vector.empty
  )

  private val codec = TitleCodec(site)

  private val vectors: Seq[(String, Title, String)] = Seq(
    ("main_Page", Title(Namespace.Main, TitleText("Main Page")), "Main Page"),
    ("  talk :  main   page ", Title(Namespace.Talk, TitleText("Main page")), "Talk:Main page"),
    ("файл:приклад.jpg", Title(Namespace.File, TitleText("Приклад.jpg")), "Файл:Приклад.jpg"),
    ("FILE:example.jpg", Title(Namespace.File, TitleText("Example.jpg")), "Файл:Example.jpg"),
    ("Image:Example.jpg", Title(Namespace.File, TitleText("Example.jpg")), "Файл:Example.jpg"),
    ("ew:about", Title(Namespace.Project, TitleText("About")), "Example Wiki:About"),
    ("project:About", Title(Namespace.Project, TitleText("About")), "Example Wiki:About"),
    ("Lexeme:lowercase", Title(Namespace(100), TitleText("lowercase")), "Lexeme:lowercase"),
    (
      "Шаблон:Foo#Section_1",
      Title(Namespace.Template, TitleText("Foo"), Some("Section 1")),
      "Шаблон:Foo"
    ),
    (":Категорія:Foo", Title(Namespace.Category, TitleText("Foo")), "Категорія:Foo"),
    ("w:foo bar", Title(Namespace.Main, TitleText("foo bar"), None, Some("w")), "w:foo bar"),
    ("W:Foo", Title(Namespace.Main, TitleText("Foo"), None, Some("w")), "w:Foo"),
    ("Foo:Bar", Title(Namespace.Main, TitleText("Foo:Bar")), "Foo:Bar"),
    ("Talk:File:X", Title(Namespace.Talk, TitleText("File:X")), "Talk:File:X"),
    ("éclair", Title(Namespace.Main, TitleText("Éclair")), "Éclair"),
    ("ßtest", Title(Namespace.Main, TitleText("ßtest")), "ßtest"),
    ("Main Page", Title(Namespace.Main, TitleText("Main Page")), "Main Page"),
    ("A" * 255, Title(Namespace.Main, TitleText("A" * 255)), "A" * 255)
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
        codec.parse(s"Main${ch}Page") shouldBe Right(Title(Namespace.Main, TitleText("Main Page")))
      }
  }

  it should "ignore case and underscores in a namespace name" in {
    codec.parse("example_wiki:About") shouldBe Right(Title(Namespace.Project, TitleText("About")))
    codec.parse("EXAMPLE WIKI : about") shouldBe Right(Title(Namespace.Project, TitleText("About")))
  }

  it should "keep an interwiki title with an empty text, and only examine the first prefix" in {
    codec.parse("w:") shouldBe Right(Title(Namespace.Main, TitleText(""), None, Some("w")))
    codec.normalize("w:") shouldBe Right("w:")
    codec.parse("w:Talk:foo") shouldBe Right(
      Title(Namespace.Main, TitleText("Talk:foo"), None, Some("w"))
    )
    codec.parse("Foo:w:bar") shouldBe Right(Title(Namespace.Main, TitleText("Foo:w:bar")))
    codec.parse("Talk:w:bar") shouldBe Right(Title(Namespace.Talk, TitleText("W:bar")))
    codec.parse("w:Bad<") shouldBe Left(TitleError.IllegalCharacter('<'))
  }

  it should "work on code points" in {
    val deseretSmall = new String(Character.toChars(0x10428))
    val deseretCapital = new String(Character.toChars(0x10400))
    codec.parse(deseretSmall + "x") shouldBe Right(
      Title(Namespace.Main, TitleText(deseretCapital + "x"))
    )
    codec.parse("\u0301a") shouldBe Right(Title(Namespace.Main, TitleText("\u0301a")))
  }

  it should "allow 512 bytes in the Special namespace and 255 elsewhere" in {
    codec.parse("Special:" + "a" * 300) shouldBe Right(
      Title(Namespace.Special, TitleText("A" + "a" * 299))
    )
    codec.parse("Special:" + "a" * 512).isRight shouldBe true
    codec.parse("Special:" + "a" * 513) shouldBe Left(TitleError.TooLong(513))
    codec.parse("Talk:" + "a" * 256) shouldBe Left(TitleError.TooLong(256))
    codec.parse("Special:" + "a" * 600) shouldBe Left(TitleError.TooLong(600))
  }

  it should "give a wiki's own namespace its number, by its name and by an alias" in {
    val own = TitleCodec(
      site.copy(namespaceAliases =
        site.namespaceAliases :+ SiteInfo.NamespaceAlias(Namespace(100), "Lex")
      )
    )
    own.parse("Lexeme:X").map(_.ns) shouldBe Right(Namespace(100))
    own.parse("lex:X").map(_.ns) shouldBe Right(Namespace(100))
    own.namespace(Namespace(100)).map(_.id) shouldBe Some(Namespace(100))
    own.parse("Nowhere:X").map(_.ns) shouldBe Right(Namespace.Main)
  }

  it should "reject a text that starts with a colon, and stay idempotent" in {
    val colon = Left(TitleError.IllegalCharacter(':'))
    codec.parse("::Foo") shouldBe colon
    codec.parse("::::") shouldBe colon
    codec.parse("Talk::Foo") shouldBe colon
    codec.parse("w::Foo") shouldBe Right(Title(Namespace.Main, TitleText(":Foo"), None, Some("w")))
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
        namespaces = site.namespaces :+ ns(Namespace(102), "File", None, CaseSensitive)
          :+ ns(Namespace(103), "Zed", None, CaseSensitive),
        namespaceAliases =
          site.namespaceAliases :+ SiteInfo.NamespaceAlias(Namespace.Project, "Zed")
      )
    )
    clash.namespaceId("file") shouldBe Some(Namespace.File)
    clash.parse("File:x").map(_.ns) shouldBe Right(Namespace.File)
    clash.namespaceId("zed") shouldBe Some(Namespace.Project)
  }

  "format" should "never emit the fragment" in {
    codec.format(Title(Namespace.Talk, TitleText("Foo"), Some("x"))) shouldBe "Talk:Foo"
  }

  "same" should "compare normalised titles and ignore the fragment" in {
    codec.same("main_Page", "Main Page#x") shouldBe true
    codec.same("File:A.jpg", "image:a.jpg") shouldBe true
    codec.same("Lexeme:a", "Lexeme:A") shouldBe false
    codec.same("Bad<Title", "Bad<Title") shouldBe false
  }

  "namespaceId" should "know local names, canonical names and aliases whatever their case" in {
    codec.namespaceId("файл") shouldBe Some(Namespace.File)
    codec.namespaceId("FILE") shouldBe Some(Namespace.File)
    codec.namespaceId("image") shouldBe Some(Namespace.File)
    codec.namespaceId("example_wiki") shouldBe Some(Namespace.Project)
    codec.namespaceId("") shouldBe None
    codec.namespaceId("Nope") shouldBe None
    codec.namespace(Namespace(100)).map(_.caseRule) shouldBe Some(NamespaceInfo.Case.CaseSensitive)
  }

  "TitleCodec" should "be built from a recorded site" in {
    val recorded =
      modules.SiteInfo.read(ujson.read(Fixtures.load("/siteinfo", "site"))("query").obj)
    val c = TitleCodec(recorded)
    // Alias "Image" -> namespace 6, local name "Файл"; case-sensitive, so the lower case stays.
    c.normalize("image:example.jpg") shouldBe Right("Файл:example.jpg")
    // Canonical "Project" -> namespace 4 (local "Вікісловник"), case-sensitive: "about" stays.
    c.parse("project:about") shouldBe Right(Title(Namespace.Project, TitleText("about")))
    c.parse("вікісловник:about").map(_.ns) shouldBe Right(Namespace.Project)
    // "w" is an interwiki prefix of the recorded site; the text is kept as written.
    c.parse("w:Example") shouldBe Right(
      Title(Namespace.Main, TitleText("Example"), None, Some("w"))
    )
    c.parse("w:example").map(_.text.value) shouldBe Right("example")
  }

  "Title.fromPrefixed" should "cut the namespace prefix of an API title" in {
    Title.fromPrefixed(Namespace.Project, "Project:Example page") shouldBe Title(
      Namespace.Project,
      TitleText("Example page")
    )
    Title.fromPrefixed(Namespace.Main, "Example: with a colon") shouldBe Title(
      Namespace.Main,
      TitleText("Example: with a colon")
    )
    Title.fromPrefixed(Namespace.File, "File:Example_image.png") shouldBe Title(
      Namespace.File,
      TitleText("Example image.png")
    )
    Title.fromPrefixed(Namespace.Project, "No_prefix") shouldBe Title(
      Namespace.Project,
      TitleText("No prefix")
    )
  }

  "Namespace.CanonicalNames" should "name every core namespace but the main one" in {
    Namespace.CanonicalNames.keySet shouldBe ((-2 to 15).map(Namespace(_)).toSet - Namespace.Main)
  }

  "TitleCodec" should "be buildable from namespaces alone" in {
    TitleCodec(
      Vector(
        NamespaceInfo(Namespace.Main, "", None, NamespaceInfo.Case.FirstLetter),
        NamespaceInfo(Namespace.File, "File", Some("File"), NamespaceInfo.Case.FirstLetter)
      )
    ).normalize("file:example_image.png") shouldBe Right("File:Example image.png")
  }

  it should "upper-case the first letter in a namespace the parts do not list" in {
    TitleCodec(Vector.empty).parse("example") shouldBe Right(
      Title(Namespace.Main, TitleText("Example"))
    )
  }

  it should "raise the first letter as a wiki does, and not where a wiki does not" in {
    // As uk.wikipedia.org answered on 2026-12-29.
    val written = Seq(
      "აx" -> "აx",
      "ßx" -> "ßx",
      "ǆx" -> "ǅx",
      "ﬁx" -> "Fix",
      "ŉx" -> "ʼNx",
      "ᾳx" -> "ᾼx",
      "ix" -> "Ix",
      "ıx" -> "Ix",
      "їжак" -> "Їжак",
      "𐐨x" -> "𐐀x"
    )
    written.foreach((asked, title) => codec.normalize(asked) shouldBe Right(title))
  }

  it should "leave a letter whose capital is newer than MediaWiki's PHP, on every Java" in {
    // U+019B, U+0264, U+1C8A, U+A7DB, U+10D70: Java 25 has capitals of theirs, Java 21 has none.
    Seq(0x19b, 0x264, 0x1c8a, 0xa7db, 0x10d70).foreach: letter =>
      val title = Character.toString(letter) + "x"
      codec.normalize(title) shouldBe Right(title)
  }

  it should "measure a title before its first letter is raised, as MediaWiki does" in {
    // The capital has a byte more, or one less.
    val turkish = codec.forLanguage("tr")
    turkish.parse("i" + "a" * 254).map(_.text.value) shouldBe Right("İ" + "a" * 254)
    turkish.parse("ı" + "a" * 254) shouldBe Left(TitleError.TooLong(256))
  }

  it should "raise it as the wiki's language does" in {
    def of(language: String) = TitleCodec(site.copy(general = site.general.copy(lang = language)))
    // As tr.wikipedia.org and az.wikipedia.org answered on 2026-12-29.
    of("kaa").normalize("ıx") shouldBe Right("Íx")
    Seq("crh", "crh-cyrl", "crh-latn", "gag", "kiu", "lzz").foreach: language =>
      of(language).normalize("ix") shouldBe Right("İx")
    Seq("tr", "az").foreach: language =>
      of(language).normalize("ix") shouldBe Right("İx")
      of(language).normalize("ıx") shouldBe Right("Ix")
      of(language).userName("ix").map(_.value) shouldBe Some("İx")
    TitleCodec(Vector.empty).forLanguage("tr").normalize("ix") shouldBe Right("İx")
  }

  private val localised = TitleCodec(
    Vector(
      ns(Namespace.Main, "", None, FirstLetter),
      ns(Namespace.File, "Файл", Some("File"), FirstLetter),
      ns(Namespace.Category, "Категорія", Some("Category"), FirstLetter),
      ns(Namespace(100), "Портал", Some("Портал"), FirstLetter)
    ),
    Vector(SiteInfo.NamespaceAlias(Namespace.File, "Зображення"))
  )

  "title" should "write a namespace's text with the wiki's local prefix" in {
    localised.title(Namespace.File, TitleText("Приклад.jpg")) shouldBe
      Some(PageTitle("Файл:Приклад.jpg"))
    localised.title(Namespace(100), TitleText("Приклад")) shouldBe Some(PageTitle("Портал:Приклад"))
    localised.title(Namespace.Main, TitleText("A:B")) shouldBe Some(PageTitle("A:B"))
    localised.title(Namespace.Main, TitleText("A_B")) shouldBe Some(PageTitle("A B"))
  }

  it should "give no title for a namespace it does not list, but the main namespace has no prefix" in {
    localised.title(Namespace(2600), TitleText("Example")) shouldBe None
    TitleCodec(Vector.empty, Vector.empty).title(Namespace.Main, TitleText("Example")) shouldBe
      Some(PageTitle("Example"))
    TitleCodec(Vector.empty, Vector.empty).title(Namespace.File, TitleText("Example")) shouldBe None
  }

  "asFile and asCategory" should "read a local, canonical or alias prefix" in {
    localised.asFile(PageTitle("Зображення:Приклад.jpg")) shouldBe Some(File("Приклад.jpg"))
    localised.asFile(PageTitle("Файл:Приклад.jpg")) shouldBe Some(File("Приклад.jpg"))
    localised.asFile(PageTitle("File:Приклад.jpg")) shouldBe Some(File("Приклад.jpg"))
    localised.asFile(PageTitle("Портал:Приклад")) shouldBe None
    localised.asFile(PageTitle("Star Wars: X")) shouldBe None
    localised.asCategory(PageTitle("Категорія:Приклад")) shouldBe Some(Category("Приклад"))
    localised.asCategory(PageTitle("Файл:Приклад.jpg")) shouldBe None
  }

  "read" should "parse as parse does" in {
    localised.read("Файл:Приклад.jpg") shouldBe localised.parse("Файл:Приклад.jpg")
  }
