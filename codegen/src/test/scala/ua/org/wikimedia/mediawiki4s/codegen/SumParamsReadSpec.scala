package ua.org.wikimedia.mediawiki4s.codegen

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class SumParamsReadSpec extends AnyFlatSpec with Matchers:

  private def lines(rows: String*): String = rows.map(_.replace(" | ", "\t")).mkString("\n")

  private def refused(rows: String*): String =
    (the[IllegalArgumentException] thrownBy SumParams.parse(lines(rows*))).getMessage

  "SumParams" should "read each kind of line" in {
    val read = SumParams.parse(
      lines(
        "# a comment",
        "edit | page | group | PageRef title,pageid | -",
        "patrol | target | case | Revision revid | -",
        "setpagelanguage | page | php | only title,pageid ApiSetPageLanguage.php:66 | " +
          "the help says nothing",
        "watch | - | left-out | max title,titles<generator | a deprecated member"
      )
    )
    read.lines shouldBe Vector(
      SumLine.Group(
        "edit",
        "page",
        SumType.Shared(SharedSum.PageRef),
        Vector("title", "pageid"),
        None,
        None,
        2
      ),
      SumLine
        .Case(
          "patrol",
          "target",
          "Revision",
          Vector(CaseMember.Field("revid", false, None)),
          None,
          3
        ),
      SumLine.Php(
        "setpagelanguage",
        GroupCheck.Only,
        Vector("title", "pageid"),
        None,
        "ApiSetPageLanguage.php:66",
        "the help says nothing",
        4
      ),
      SumLine.LeftOut(
        "watch",
        GroupCheck.Max,
        Vector("title", "titles"),
        Some("generator"),
        "a deprecated member",
        5
      )
    )
  }

  it should "read an alone group with its check and its reason" in {
    SumParams
      .parse(
        lines("revisiondelete | items | group | own type,ids,target only | sent together")
      )
      .lines shouldBe Vector(
      SumLine.Group(
        "revisiondelete",
        "items",
        SumType.Own,
        Vector("type", "ids", "target"),
        Some(GroupCheck.Only),
        Some("sent together"),
        1
      )
    )
  }

  it should "read a case's members" in {
    val read = SumParams.parse(
      lines(
        "block | target | case | Again reblock! | -",
        "edit | page | case | Page PageRef(page,pageid) | -",
        "revisiondelete | items | case | Archived type=archive ids:Instant/yyyyMMddHHmmss target | -",
        "revisiondelete | items | case | Revisions type=revision ids:RevisionId target? | -"
      )
    )
    read.lines.collect { case c: SumLine.Case => c.sends } shouldBe Vector(
      Vector(CaseMember.Flag("reblock")),
      Vector(CaseMember.Nested(SharedSum.PageRef, Vector("page", "pageid"))),
      Vector(
        CaseMember.Fixed("type", "archive"),
        CaseMember.Field("ids", false, Some(FieldKind("Instant", Some("yyyyMMddHHmmss")))),
        CaseMember.Field("target", false, None)
      ),
      Vector(
        CaseMember.Fixed("type", "revision"),
        CaseMember.Field("ids", false, Some(FieldKind("RevisionId", None))),
        CaseMember.Field("target", true, None)
      )
    )
  }

  it should "read a case's note from its reason field, and refuse one that would end its comment" in {
    val read = SumParams.parse(
      lines(
        "block | target | case | Again reblock! | The block made again.",
        "block | target | case | Anew newblock! | -"
      )
    )
    read.lines.collect { case c: SumLine.Case => c.note } shouldBe
      Vector(Some("The block made again."), None)
    refused("block | target | case | Again reblock! | a */ b") should startWith("line 1: ")
  }

  it should "refuse a line with a reason missing where one is needed" in {
    refused("watch | - | left-out | max title,titles | -") should startWith("line 1: ")
    refused("a | - | php | only b,c A.php:1 | -") should startWith("line 1: ")
    refused("revisiondelete | items | group | own type,ids only | -") should startWith("line 1: ")
  }

  it should "refuse an unknown shared sum, kind or encoding, naming the line" in {
    refused("edit | page | group | PageReference title,pageid | -") should
      (startWith("line 1: ") and include("PageReference"))
    refused("a | b | case | C ids:Timestamp | -") should
      (startWith("line 1: ") and include("Timestamp"))
    refused("a | b | case | C ids:Instant/iso | -") should
      (startWith("line 1: ") and include("iso"))
    refused("a | b | case | C ids:RevisionId/yyyyMMddHHmmss | -") should startWith("line 1: ")
  }

  it should "refuse a case name, a line kind or a member it cannot read" in {
    refused("a | b | case | lower c | -") should startWith("line 1: ")
    refused("a | b | sum | C c | -") should startWith("line 1: ")
    refused("a | b | case | C Bad=Member= | -") should startWith("line 1: ")
    refused("a | - | group | own b,c | -") should startWith("line 1: ")
  }

  it should "refuse unsorted lines" in {
    refused("b | c | case | C c | -", "a | c | case | C c | -") should
      (startWith("line 2: ") and include("not sorted"))
  }
