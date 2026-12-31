package ua.org.wikimedia.mediawiki4s.wikitext.javaapi

/** What five wikis that do not exist say of themselves, as MediaWiki's API answers in both of its
  * formats.
  */
object MadeUpSites:

  /** An answer of `action=query&meta=siteinfo`: `modern` with `formatversion=2`, `old` with 1. */
  final case class Site(name: String, modern: ujson.Obj):

    lazy val old: ujson.Obj =
      val answer = ujson.copy(modern).obj
      val query = answer("query").obj
      query("namespaces").obj.values.foreach(renameToStar(_, "name"))
      query("namespacealiases").arr.foreach(renameToStar(_, "alias"))
      ujson.Obj.from(asOld(ujson.Obj.from(answer)).obj)

    override def toString: String = name

  private def renameToStar(value: ujson.Value, key: String): Unit =
    value.obj.remove(key).foreach(it => value.obj("*") = it)

  /** Without what is false, and `""` for what is true. */
  private def asOld(value: ujson.Value): ujson.Value = value match
    case ujson.Obj(fields) =>
      ujson.Obj.from(fields.toVector.collect {
        case (key, ujson.True)                    => key -> ujson.Str("")
        case (key, other) if other != ujson.False => key -> asOld(other)
      })
    case ujson.Arr(values) => ujson.Arr.from(values.map(asOld))
    case other             => other

  private final case class Named(id: Int, name: String, canonical: Option[String])

  private def namespace(named: Named, caseRule: String): (String, ujson.Value) =
    val fields = Vector[(String, ujson.Value)](
      "id" -> named.id,
      "case" -> caseRule,
      "name" -> named.name,
      "subpages" -> (named.id > 0),
      "content" -> (named.id == 0)
    ) ++ named.canonical.map(it => "canonical" -> ujson.Str(it))
    named.id.toString -> ujson.Obj.from(fields)

  private def magic(name: String, caseSensitive: Boolean, aliases: String*): ujson.Value =
    ujson.Obj("name" -> name, "aliases" -> aliases, "case-sensitive" -> caseSensitive)

  private def site(
      language: String,
      caseRule: String,
      namespaces: Vector[Named],
      aliases: Vector[(Int, String)],
      words: ujson.Value*
  ): Site =
    Site(
      language,
      ujson.Obj(
        "batchcomplete" -> true,
        "query" -> ujson.Obj(
          "general" -> ujson.Obj(
            "mainpage" -> "Example",
            "base" -> "https://example.org/wiki/Example",
            "sitename" -> "Example",
            "generator" -> "MediaWiki 1.47.0",
            "case" -> caseRule,
            "lang" -> language,
            "server" -> "https://example.org",
            "articlepath" -> "/wiki/$1",
            "scriptpath" -> "/w",
            "wikiid" -> "example",
            "minuploadchunksize" -> 1024,
            "rtl" -> (language == "he")
          ),
          "namespaces" -> ujson.Obj.from(namespaces.map(namespace(_, caseRule))),
          "namespacealiases" ->
            ujson.Arr.from(aliases.map((id, alias) => ujson.Obj("id" -> id, "alias" -> alias))),
          "magicwords" -> ujson.Arr.from(words),
          "functionhooks" -> ujson.Arr("if", "lc", "ns", "examplehook"),
          "variables" -> ujson.Arr("pagename", "!"),
          "extensiontags" -> ujson.Arr("<pre>", "<nowiki>", "<ref>", "<Example>"),
          "protocols" -> ujson.Arr("https://", "mailto:", "//")
        )
      )
    )

  private def named(user: String, file: String, template: String, category: String) =
    Vector(
      Named(-1, "Special", Some("Special")),
      Named(0, "", None),
      Named(2, user, Some("User")),
      Named(6, file, Some("File")),
      Named(10, template, Some("Template")),
      Named(14, category, Some("Category")),
      // A namespace of the wiki's own, without a canonical name.
      Named(100, "Ex ample", None)
    )

  private val English = Vector(
    magic("if", caseSensitive = false, "if"),
    magic("lc", caseSensitive = false, "LC:"),
    magic("ns", caseSensitive = false, "NS:"),
    magic("pagename", caseSensitive = true, "PAGENAME"),
    magic("!", caseSensitive = true, "!"),
    magic("redirect", caseSensitive = false, "#REDIRECT")
  )

  val all: Vector[Site] = Vector(
    site(
      "en",
      "first-letter",
      named("User", "File", "Template", "Category"),
      Vector(6 -> "Image"),
      English*
    ),
    site(
      "uk",
      "first-letter",
      named("Користувач", "Файл", "Шаблон", "Категорія"),
      Vector(6 -> "Зображення", 2 -> "Користувачка", 10 -> "Ш"),
      magic("if", caseSensitive = false, "якщо", "if"),
      magic("lc", caseSensitive = false, "НР:", "LC:"),
      magic("pagename", caseSensitive = true, "НАЗВА_СТОРІНКИ", "PAGENAME"),
      magic("redirect", caseSensitive = false, "#ПЕРЕНАПРАВЛЕННЯ", "#REDIRECT")
    ),
    site(
      "tr",
      "first-letter",
      named("Kullanıcı", "Dosya", "Şablon", "Kategori"),
      Vector.empty,
      English*
    ),
    site(
      "he",
      "case-sensitive",
      named("משתמש", "קובץ", "תבנית", "קטגוריה"),
      Vector(2 -> "משתמשת", 6 -> "תמונה"),
      magic("if", caseSensitive = false, "תנאי", "if"),
      magic("redirect", caseSensitive = false, "#הפניה", "#REDIRECT")
    ),
    site(
      "de",
      "first-letter",
      named("Benutzer", "Datei", "Vorlage", "Kategorie"),
      Vector(2 -> "Benutzerin", 6 -> "Bild"),
      magic("lc", caseSensitive = false, "KLEIN:", "LC："),
      magic("redirect", caseSensitive = false, "#WEITERLEITUNG", "#REDIRECT")
    )
  )
