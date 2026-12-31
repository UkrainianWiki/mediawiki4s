package ua.org.wikimedia.caller

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.TitleCodec
import ua.org.wikimedia.mediawiki4s.wikitext.{
  FieldErrors,
  FieldNames,
  Fields,
  TemplateCall,
  WikiSyntax,
  Wikitext
}

/** The monument lists of scalawiki, which are rows of templates on some wikis and tables on others:
  * a class of 24 fields, some of which are no parameters, with the names from a settings file.
  */
class MonumentFieldsSpec extends AnyFlatSpec with Matchers:

  import MonumentFieldsSpec.*

  private val syntax = WikiSyntax.wikimedia(TitleCodec(Vector.empty))

  private def calls(text: String): Vector[TemplateCall] = Wikitext.parse(text, syntax).templates

  private def rows(text: String): Vector[Fields] =
    Wikitext.parse(text, syntax).tables.head.records.getOrElse(fail("no records"))

  private val idAndName = ListConfig("Row", Map("ID" -> "_ID", "name" -> "_name"))

  "A list of templates" should "give the id and the name" in {
    val monuments = calls("{{Row|_ID=id1|_name=name1}}\n{{Row|_ID=id2|_name=name2}}")
      .map(monument(_, idAndName))
    monuments shouldBe Vector(
      Right(Monument("page", "id1", "name1", listConfig = Some(idAndName))),
      Right(Monument("page", "id2", "name2", listConfig = Some(idAndName)))
    )
  }

  it should "give the other parameters, but for the empty ones" in {
    val monuments =
      calls("{{Row|_ID=id1|_name=name1|_f1=d11|_f2=d12}}\n{{Row|_ID=id2|_name=name2|_f1=d21|_f2=}}")
        .map(monument(_, idAndName).map(_.otherParams))
    monuments shouldBe
      Vector(Right(Map("_f1" -> "d11", "_f2" -> "d12")), Right(Map("_f1" -> "d21")))
  }

  it should "give 1 for an id that the page does not tell, and leave out comments" in {
    val monuments = calls("{{Row|_name=A}}{{Row|_ID=|_name=B}}{{Row|_ID=5<!-- new -->|_name=}}")
      .map(monument(_, idAndName).map(one => (one.id, one.name)))
    monuments shouldBe Vector(Right(("1", "A")), Right(("1", "B")), Right(("5", "")))
  }

  it should "give every field that the settings name" in {
    val config = ListConfig("Row", Named.map(field => field -> s"the $field").toMap)
    val text = Named.map(field => s"|the $field = a $field").mkString("{{Row", "\n", "}}")
    monument(calls(text).head, config) shouldBe Right(
      Monument(
        page = "page",
        id = "a ID",
        name = "a name",
        nameDetail = Some("a nameDetail"),
        year = Some("a year"),
        description = Some("a description"),
        city = Some("a city"),
        cityType = Some("a cityType"),
        place = Some("a place"),
        user = Some("a user"),
        area = Some("a area"),
        lat = Some("a lat"),
        lon = Some("a lon"),
        typ = Some("a type"),
        subType = Some("a subType"),
        photo = Some("a photo"),
        gallery = Some("a gallery"),
        resolution = Some("a resolution"),
        stateId = Some("a stateId"),
        listConfig = Some(config)
      )
    )
  }

  it should "not take a parameter for a field that only the program knows" in {
    val row = calls("{{Row|_ID=5|page=another|contest=7|otherParams=x}}").head
    monument(row, idAndName).map(one => (one.page, one.contest, one.otherParams)) shouldBe
      Right(("page", None, Map("page" -> "another", "contest" -> "7", "otherParams" -> "x")))
  }

  "A list in a table" should "give the name, and the number of the row for an id" in {
    val config = ListConfig("", Map("name" -> "_name"))
    val monuments = rows("{|\n! _name\n|-\n| name1\n|-\n| name2\n|}").zipWithIndex
      .map((row, n) => monument(row, config, (n + 1).toString).map(one => (one.id, one.name)))
    monuments shouldBe Vector(Right(("1", "name1")), Right(("2", "name2")))
  }

  it should "give the id, the name and the other columns" in {
    val text =
      """{|
        |! _ID !! _name !! _f1 !! _f2
        ||-
        || id1 || name1 || d11 || d12
        ||-
        || id2 || name2 || d21 || d22
        ||}""".stripMargin
    rows(text).map(monument(_, idAndName)) shouldBe Vector(
      Right(
        Monument(
          "page",
          "id1",
          "name1",
          otherParams = Map("_f1" -> "d11", "_f2" -> "d12"),
          listConfig = Some(idAndName)
        )
      ),
      Right(
        Monument(
          "page",
          "id2",
          "name2",
          otherParams = Map("_f1" -> "d21", "_f2" -> "d22"),
          listConfig = Some(idAndName)
        )
      )
    )
  }

object MonumentFieldsSpec:

  /** The names of scalawiki's settings, some of which are not those of the fields. */
  private val Named = Vector(
    "ID",
    "name",
    "nameDetail",
    "year",
    "description",
    "city",
    "cityType",
    "place",
    "user",
    "area",
    "lat",
    "lon",
    "photo",
    "gallery",
    "stateId",
    "type",
    "subType",
    "resolution"
  )

  private val Renamed = Map("ID" -> "id", "type" -> "typ")

  final case class ListConfig(templateName: String, namesMap: Map[String, String])

  final case class Monument(
      page: String = "",
      id: String,
      name: String,
      nameDetail: Option[String] = None,
      year: Option[String] = None,
      description: Option[String] = None,
      article: Option[String] = None,
      city: Option[String] = None,
      cityType: Option[String] = None,
      place: Option[String] = None,
      user: Option[String] = None,
      area: Option[String] = None,
      lat: Option[String] = None,
      lon: Option[String] = None,
      typ: Option[String] = None,
      subType: Option[String] = None,
      photo: Option[String] = None,
      gallery: Option[String] = None,
      resolution: Option[String] = None,
      stateId: Option[String] = None,
      contest: Option[Long] = None,
      source: Option[String] = None,
      otherParams: Map[String, String] = Map.empty,
      listConfig: Option[ListConfig] = None
  )

  /** What replaces both parsers of scalawiki. */
  def monument(row: Fields, config: ListConfig, id: String = "1"): Either[FieldErrors, Monument] =
    val names =
      FieldNames.of(config.namesMap.map((field, name) => Renamed.getOrElse(field, field) -> name))
    val empty = Monument(page = "page", id = id, name = "", listConfig = Some(config))
    for read <- row.over(empty, names)
    yield read.copy(otherParams = row.others(names))
