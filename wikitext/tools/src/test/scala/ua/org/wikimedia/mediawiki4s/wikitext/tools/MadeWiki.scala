package ua.org.wikimedia.mediawiki4s.wikitext.tools

import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets.UTF_8

import ua.org.wikimedia.mediawiki4s.dumps.pages.MadeExport
import ua.org.wikimedia.mediawiki4s.dumps.{TableFile, TableReader}

/** A made-up Wikisource: its answer to `siteinfo`, its pages and the tables of its links. */
object MadeWiki:

  private def namespace(id: Int, name: String, content: Boolean): (String, ujson.Value) =
    id.toString -> ujson.Obj(
      "id" -> id,
      "case" -> "first-letter",
      "name" -> name,
      "canonical" -> name,
      "subpages" -> false,
      "content" -> content
    )

  private def word(name: String, aliases: String*): ujson.Value =
    ujson.Obj("name" -> name, "aliases" -> aliases, "case-sensitive" -> false)

  private val Namespaces = Vector(
    (0, "", true),
    (1, "Обговорення", false),
    (10, "Шаблон", false),
    (250, "Сторінка", true),
    (252, "Індекс", true),
    (828, "Модуль", false)
  )

  val siteInfo: ujson.Value = ujson.Obj(
    "query" -> ujson.Obj(
      "namespaces" -> ujson.Obj.from(Namespaces.map(namespace(_, _, _))),
      "namespacealiases" -> ujson.Arr(),
      "magicwords" -> ujson.Arr(
        word("if", "якщо", "if"),
        word("tag", "tag"),
        word("time", "time"),
        word("lc", "НР:", "LC:"),
        word("uc", "ВР:", "UC:"),
        word("pagename", "НАЗВА_СТОРІНКИ", "PAGENAME"),
        word("notoc", "__БЕЗ_ЗМІСТУ__", "__NOTOC__")
      ),
      "extensiontags" -> ujson.Arr("<ref>", "<poem>", "<nowiki>"),
      "functionhooks" -> ujson.Arr("if", "tag", "time", "lc", "uc", "pagename"),
      "variables" -> ujson.Arr("pagename"),
      "doubleunderscores" -> ujson.Arr("notoc"),
      "protocols" -> ujson.Arr("https://"),
      "proofreadnamespaces" -> ujson.Obj(
        "index" -> ujson.Obj("id" -> 252),
        "page" -> ujson.Obj("id" -> 250)
      )
    )
  )

  /** A page of the namespace that its title names. */
  def page(id: Long, title: String, text: String): String =
    val number = Namespaces
      .collectFirst { case (id, name, _) if name.nonEmpty && title.startsWith(s"$name:") => id }
      .getOrElse(0)
    MadeExport.page(id, title, text).replace("<ns>0</ns>", s"<ns>${number.toString}</ns>")

  def redirect(id: Long, title: String, to: String): String =
    page(id, title, s"#REDIRECT [[$to]]")
      .replaceFirst("    <revision>", s"""    <redirect title="$to" />\n    <revision>""")

  def module(id: Long, title: String, source: String): String =
    page(id, title, source).replace("<model>wikitext</model>", "<model>Scribunto</model>")

  /** A scanned page of a book. */
  def scan(id: Long, title: String, text: String): String =
    page(id, title, text).replace("<model>wikitext</model>", "<model>proofread-page</model>")

  /** A whole file with `pages`. */
  def file(pages: String*): Array[Byte] =
    val more = Namespaces
      .collect {
        case (id, name, _) if id > 1 =>
          s"""<namespace key="${id.toString}" case="first-letter">$name</namespace>"""
      }
      .mkString("", "\n", "</namespaces>")
    MadeExport.bzip2(
      (MadeExport.Head.replace("</namespaces>", more) + pages.mkString + MadeExport.End)
        .getBytes(UTF_8)
    )

  def linkTargets(rows: (Int, Int, String)*): TableReader = table(
    "linktarget",
    "`lt_id` bigint unsigned NOT NULL, `lt_namespace` int NOT NULL, `lt_title` varbinary(255) NOT NULL",
    rows.map((id, space, title) => s"(${id.toString},${space.toString},'$title')")
  )

  def templateLinks(rows: (Int, Int, Int)*): TableReader = table(
    "templatelinks",
    "`tl_from` int unsigned NOT NULL, `tl_target_id` bigint unsigned NOT NULL, `tl_from_namespace` int NOT NULL",
    rows.map((from, target, space) => s"(${from.toString},${target.toString},${space.toString})")
  )

  private def table(name: String, columns: String, rows: Seq[String]): TableReader =
    val created = columns.split(", (?=`)").mkString("  ", ",\n  ", "\n")
    val sql = s"CREATE TABLE `$name` (\n$created) ENGINE=InnoDB;\n" +
      s"INSERT INTO `$name` VALUES ${rows.mkString(",")};\n"
    TableFile(() => ByteArrayInputStream(sql.getBytes(UTF_8)))
