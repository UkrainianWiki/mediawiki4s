package ua.org.wikimedia.mediawiki4s.wikitext

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.{Namespace, NamespaceInfo, TitleCodec}

/** A monument list with a row of each odd kind that real ones have. All in it is made up. */
class MonumentListSpec extends AnyFlatSpec with Matchers:

  private val template = NamespaceInfo(
    Namespace.Template,
    "Шаблон",
    Some("Template"),
    NamespaceInfo.Case.FirstLetter,
    content = false,
    subpages = true
  )

  private val syntax = WikiSyntax.wikimedia(TitleCodec(Vector(template)))

  /** `text` without its margin. A `~` in it is a no-break space, a `^` shows where a line ends. */
  private def wikitext(text: String): String =
    text.stripMargin('#').replace('~', '\u00a0').replace("^", "")

  private val list = wikitext(
    """== Example Town ==
      #{{ВЛП-початок}}
      #{{ВЛП-рядок
      #| ID     = 00-000-0001
      #| назва  = Example House
      #| адреса = Example Street, 1
      #| фото   = Example 1.jpg
      #| бали   = 1
      #}}
      #<!-- {{ВЛП-рядок
      #| ID = 00-000-0002
      #| назва = Example Barn
      #| фото =
      #}} -->
      #{{ВЛП-рядок
      #| ID = 00-000-0003
      #| назва = Example Mill
      #| фото = Example 3.jpg
      #| адреса = Example Street, 3
      #| фото =
      #}}
      #{{ВЛП-рядок
      #| ID = 00-000-0004
      #| назва = Example Gate
      #| фото = <!-- a photo is wanted -->
      #|a stray text
      #}}
      #{{ВЛП-рядок
      #| ID = 00-000-0005
      #| назва = Example Well
      #| адреса~= Example Street, 5
      #| фото = ^
      #}}
      #{{ВЛП-рядок <!-- the same as 00-000-0001? -->
      #|ID=00-000-0006
      #|назва=Example Hall {{ref|a=b|фото=c}}, [[Example|hall]]<ref name="d">{{cite|title=E|p=6}}</ref>
      #|фото=
      #|бали=2}}
      #{{ВЛП-рядок
      #| ID = 00-000-0007
      #| назва = Example Bridge
      #}}
      #{{ВЛП-кінець}}
      #"""
  )

  private def rowsOf(source: String): Vector[TemplateCall] =
    Wikitext.parse(source, syntax).templates("ВЛП-рядок")

  private def valuesOf(source: String): Vector[Vector[(String, String)]] =
    rowsOf(source).map(_.values.toVector)

  /** The list with the change that `edit` gives for each row. */
  private def changed(edit: TemplateCall => Option[Edit]): String =
    val page = Wikitext.parse(list, syntax)
    page.edited(page.templates("ВЛП-рядок").flatMap(edit))

  private def lacksPhoto(row: TemplateCall): Boolean = row.value("фото").forall(_.isEmpty)

  "A monument list" should "give its rows and their values, but none that is commented out" in {
    valuesOf(list) shouldBe Vector(
      Vector(
        "ID" -> "00-000-0001",
        "назва" -> "Example House",
        "адреса" -> "Example Street, 1",
        "фото" -> "Example 1.jpg",
        "бали" -> "1"
      ),
      Vector(
        "ID" -> "00-000-0003",
        "назва" -> "Example Mill",
        "фото" -> "",
        "адреса" -> "Example Street, 3"
      ),
      Vector(
        "ID" -> "00-000-0004",
        "назва" -> "Example Gate",
        "фото" -> "",
        "1" -> "a stray text\n"
      ),
      Vector(
        "ID" -> "00-000-0005",
        "назва" -> "Example Well",
        "адреса\u00a0" -> "Example Street, 5",
        "фото" -> ""
      ),
      Vector(
        "ID" -> "00-000-0006",
        "назва" -> ("Example Hall {{ref|a=b|фото=c}}, [[Example|hall]]" +
          "<ref name=\"d\">{{cite|title=E|p=6}}</ref>"),
        "фото" -> "",
        "бали" -> "2"
      ),
      Vector("ID" -> "00-000-0007", "назва" -> "Example Bridge")
    )
  }

  it should "come back whole without a change" in {
    changed(_ => None) shouldBe list
  }

  it should "take a photo in each row that has none" in {
    val after = changed(row => Option.when(lacksPhoto(row))(row.set("фото", "New.jpg")))
    after shouldBe wikitext(
      """== Example Town ==
      #{{ВЛП-початок}}
      #{{ВЛП-рядок
      #| ID     = 00-000-0001
      #| назва  = Example House
      #| адреса = Example Street, 1
      #| фото   = Example 1.jpg
      #| бали   = 1
      #}}
      #<!-- {{ВЛП-рядок
      #| ID = 00-000-0002
      #| назва = Example Barn
      #| фото =
      #}} -->
      #{{ВЛП-рядок
      #| ID = 00-000-0003
      #| назва = Example Mill
      #| фото = Example 3.jpg
      #| адреса = Example Street, 3
      #| фото =New.jpg
      #}}
      #{{ВЛП-рядок
      #| ID = 00-000-0004
      #| назва = Example Gate
      #| фото = New.jpg<!-- a photo is wanted -->
      #|a stray text
      #}}
      #{{ВЛП-рядок
      #| ID = 00-000-0005
      #| назва = Example Well
      #| адреса~= Example Street, 5
      #| фото = New.jpg
      #}}
      #{{ВЛП-рядок <!-- the same as 00-000-0001? -->
      #|ID=00-000-0006
      #|назва=Example Hall {{ref|a=b|фото=c}}, [[Example|hall]]<ref name="d">{{cite|title=E|p=6}}</ref>
      #|фото=New.jpg
      #|бали=2}}
      #{{ВЛП-рядок
      #| ID = 00-000-0007
      #| назва = Example Bridge
      #| фото  = New.jpg
      #}}
      #{{ВЛП-кінець}}
      #"""
    )
    rowsOf(after).map(_.value("фото")) shouldBe
      Some("Example 1.jpg") +: Vector.fill(5)(Some("New.jpg"))
    others(after, "фото") shouldBe others(list, "фото")
  }

  it should "take a new parameter in every row, laid out as the row is" in {
    val after = changed(row => Some(row.set("огляд", "7")))
    after shouldBe wikitext(
      """== Example Town ==
      #{{ВЛП-початок}}
      #{{ВЛП-рядок
      #| ID     = 00-000-0001
      #| назва  = Example House
      #| адреса = Example Street, 1
      #| фото   = Example 1.jpg
      #| бали   = 1
      #| огляд  = 7
      #}}
      #<!-- {{ВЛП-рядок
      #| ID = 00-000-0002
      #| назва = Example Barn
      #| фото =
      #}} -->
      #{{ВЛП-рядок
      #| ID = 00-000-0003
      #| назва = Example Mill
      #| фото = Example 3.jpg
      #| адреса = Example Street, 3
      #| фото =
      #| огляд =7
      #}}
      #{{ВЛП-рядок
      #| ID = 00-000-0004
      #| назва = Example Gate
      #| фото = <!-- a photo is wanted -->
      #|a stray text
      #| огляд = 7
      #}}
      #{{ВЛП-рядок
      #| ID = 00-000-0005
      #| назва = Example Well
      #| адреса~= Example Street, 5
      #| фото = ^
      #| огляд = 7
      #}}
      #{{ВЛП-рядок <!-- the same as 00-000-0001? -->
      #|ID=00-000-0006
      #|назва=Example Hall {{ref|a=b|фото=c}}, [[Example|hall]]<ref name="d">{{cite|title=E|p=6}}</ref>
      #|фото=
      #|бали=2
      #|огляд=7}}
      #{{ВЛП-рядок
      #| ID = 00-000-0007
      #| назва = Example Bridge
      #| огляд = 7
      #}}
      #{{ВЛП-кінець}}
      #"""
    )
    rowsOf(after).map(_.value("огляд")) shouldBe Vector.fill(6)(Some("7"))
    others(after, "огляд") shouldBe valuesOf(list)
  }

  it should "lose a parameter from every row, each time that it is there" in {
    val after = changed(row => Some(row.remove("фото")))
    after shouldBe wikitext(
      """== Example Town ==
      #{{ВЛП-початок}}
      #{{ВЛП-рядок
      #| ID     = 00-000-0001
      #| назва  = Example House
      #| адреса = Example Street, 1
      #| бали   = 1
      #}}
      #<!-- {{ВЛП-рядок
      #| ID = 00-000-0002
      #| назва = Example Barn
      #| фото =
      #}} -->
      #{{ВЛП-рядок
      #| ID = 00-000-0003
      #| назва = Example Mill
      #| адреса = Example Street, 3
      #}}
      #{{ВЛП-рядок
      #| ID = 00-000-0004
      #| назва = Example Gate
      #|a stray text
      #}}
      #{{ВЛП-рядок
      #| ID = 00-000-0005
      #| назва = Example Well
      #| адреса~= Example Street, 5
      #}}
      #{{ВЛП-рядок <!-- the same as 00-000-0001? -->
      #|ID=00-000-0006
      #|назва=Example Hall {{ref|a=b|фото=c}}, [[Example|hall]]<ref name="d">{{cite|title=E|p=6}}</ref>
      #|бали=2}}
      #{{ВЛП-рядок
      #| ID = 00-000-0007
      #| назва = Example Bridge
      #}}
      #{{ВЛП-кінець}}
      #"""
    )
    valuesOf(after) shouldBe others(list, "фото")
  }

  /** The values of the rows of `source` but for those of `name`. */
  private def others(source: String, name: String): Vector[Vector[(String, String)]] =
    valuesOf(source).map(_.filterNot((other, _) => other == name))
