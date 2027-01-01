package ua.org.wikimedia.mediawiki4s.codegen

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import TestModules.{action, param}
import TestModules.Sums.{model, table}

class ScalaSumSpec extends AnyFlatSpec with Matchers:

  private val sample = SumParams.parse(table)

  private def sums(snapshot: SnapshotModule): Vector[ScalaSum] =
    Sums.resolve(model(snapshot), sample)

  private def only(snapshot: SnapshotModule): ScalaSum = sums(snapshot) match
    case Vector(sum) => sum
    case other       => fail(s"expected one sum, got ${other.size}")

  private def names(params: Vector[ApiParam]): Vector[String] = params.map(_.name)

  private def caseNames(sum: ScalaSum): Vector[String] = sum.cases.map(_.name)

  /** The resolution of `snapshot` with the table `lines`, refused: its message. */
  private def refused(snapshot: SnapshotModule, groups: Vector[RecordedGroup], lines: String*) =
    val withGroups =
      model(snapshot).copy(groups = Some(ModuleGroups(snapshot.path, groups, Vector.empty)))
    (the[GenerationError] thrownBy Sums.resolve(
      withGroups,
      SumParams.parse(lines.mkString("\n"))
    )).getMessage

  "Sums" should "cover an only group with a PageRef" in {
    val sum = only(TestModules.Sums.page)
    (sum.setter, sum.check, sum.alone, sum.sum) shouldBe
      ("page", GroupCheck.Only, false, SumType.Shared(SharedSum.PageRef))
    caseNames(sum) shouldBe Vector("Title", "Id")
    sum.covers shouldBe Vector(RecordedGroup(GroupCheck.Only, Vector("pageid", "title"), None))
    sum.uncased shouldBe empty
  }

  it should "fold a max and a conflict into one own sum" in {
    val sum = only(TestModules.Sums.block)
    (sum.check, sum.sum, sum.covers.map(_.check)) shouldBe
      (GroupCheck.Only, SumType.Own, Vector(GroupCheck.Only, GroupCheck.Max, GroupCheck.Conflict))
    caseNames(sum) shouldBe Vector("Again", "Anew", "ById", "User")
    sum.cases.head.sends.map {
      case ScalaSend.Field(p, field, optional, kind) => s"${p.name} $field $optional $kind"
      case ScalaSend.Flag(p)                         => s"${p.name}!"
      case other                                     => other.toString
    } shouldBe Vector("user user false None", "reblock!")
  }

  it should "take an alone group with its check" in {
    val sum = only(TestModules.Sums.delete)
    (sum.check, sum.alone, sum.covers) shouldBe (GroupCheck.Only, true, Vector.empty)
    val archived = sum.cases.find(_.name == "Archived").map(_.sends).getOrElse(fail("no Archived"))
    archived.collect { case ScalaSend.Fixed(p, value) => s"${p.name}=$value" } shouldBe
      Vector("type=archive")
    archived.collect { case ScalaSend.Field(p, _, _, kind) => p.name -> kind } shouldBe Vector(
      "ids" -> Some(FieldKind("Instant", Some("yyyyMMddHHmmss"))),
      "target" -> None
    )
  }

  it should "leave out a CompareSide case whose member is missing" in {
    sums(TestModules.Sums.compare).map(s => s.setter -> caseNames(s)) shouldBe Vector(
      "from" -> Vector("Title", "Id", "Rev"),
      "to" -> Vector("Title", "Id", "Rev", "Relative")
    )
  }

  it should "keep a deprecated member with no case as uncased" in {
    names(only(TestModules.Sums.block).uncased) shouldBe Vector("userid")
  }

  it should "make a group of deprecated members deprecated" in {
    only(TestModules.Sums.old).deprecated shouldBe true
    only(TestModules.Sums.page).deprecated shouldBe false
  }

  it should "cover a php line's group as a recorded one" in {
    only(TestModules.Sums.language).covers shouldBe
      Vector(RecordedGroup(GroupCheck.Only, Vector("pageid", "title"), None))
  }

  it should "read a case of a nested PageRef and one of a flag alone" in {
    only(TestModules.Sums.notification).cases.map(_.sends) shouldBe Vector(
      Vector(ScalaSend.Flag(model(TestModules.Sums.notification).parameters.head)),
      Vector(
        ScalaSend.Nested(SharedSum.PageRef, model(TestModules.Sums.notification).parameters.tail)
      )
    )
  }

  it should "give a DiffTo its id as a field and its words as fixed values" in {
    only(TestModules.Sums.revisions).cases.map(c =>
      c.name -> c.sends.map {
        case ScalaSend.Field(_, field, _, kind) => s"$field:${kind.map(_.typeName).getOrElse("")}"
        case ScalaSend.Fixed(_, value)          => value
        case other                              => other.toString
      }
    ) shouldBe Vector(
      "Revision" -> Vector("id:RevisionId"),
      "Prev" -> Vector("prev"),
      "Next" -> Vector("next"),
      "Cur" -> Vector("cur")
    )
  }

  private val pair = action("errors", param(0, "title"), param(1, "pageid", "integer"))
  private val onlyPair = Vector(RecordedGroup(GroupCheck.Only, Vector("pageid", "title"), None))

  it should "make a UserFilter of equal unions" in {
    val sum = only(TestModules.Sums.users)
    (sum.setter, sum.check, sum.sum) shouldBe
      ("users", GroupCheck.Max, SumType.Shared(SharedSum.UserFilter))
    sum.cases.map(c => c.name -> c.sends.flatMap(_.sent).map(_.name)) shouldBe
      Vector("Only" -> Vector("user"), "Except" -> Vector("excludeuser"))
  }

  it should "refuse a UserFilter whose members' unions differ" in {
    val names = TestModules.Sums.users.copy(parameters =
      TestModules.Sums.users.parameters.map(p =>
        if p.name == "excludeuser" then p.copy(subtypes = Vector("name")) else p
      )
    )
    refused(
      names,
      Vector(RecordedGroup(GroupCheck.Max, Vector("excludeuser", "user"), None)),
      "sampleusers\tusers\tgroup\tUserFilter user,excludeuser\t-"
    ) should (include("sampleusers") and include("line 1") and include("excludeuser"))
  }

  it should "make a PageSelection of titles, page ids and revision ids" in {
    val sum = only(TestModules.Sums.query)
    (sum.setter, sum.check, sum.sum) shouldBe
      ("pages", GroupCheck.Max, SumType.Shared(SharedSum.PageSelection))
    sum.cases.map(c => c.name -> c.sends.flatMap(_.sent).map(_.name)) shouldBe Vector(
      "Titles" -> Vector("titles"),
      "Ids" -> Vector("pageids"),
      "Revisions" -> Vector("revids")
    )
  }

  it should "refuse a PageSelection that lacks one of its members" in {
    refused(
      TestModules.Sums.query,
      Vector(RecordedGroup(GroupCheck.Max, Vector("pageids", "titles"), None)),
      "samplequery\tpages\tgroup\tPageSelection titles,pageids\t-"
    ) should (include("samplequery") and include("line 1") and include("revision id"))
  }

  it should "refuse an unknown parameter, naming the module and the line" in {
    refused(pair, onlyPair, "errors\tpage\tgroup\town title,nosuch\t-", "#", "#") should
      (include("errors") and include("line 1") and include("nosuch"))
  }

  it should "refuse a group that is neither recorded, alone nor a php line" in {
    refused(
      pair,
      Vector.empty,
      "errors\tpage\tcase\tT title\t-",
      "errors\tpage\tgroup\town title,pageid\t-"
    ) should
      (include("errors") and include("line 2"))
  }

  it should "refuse a parameter in two sums" in {
    refused(
      pair,
      onlyPair,
      "errors\ta\tcase\tT title\t-",
      "errors\ta\tgroup\town title,pageid\t-",
      "errors\tb\tcase\tT title\t-",
      "errors\tb\tgroup\town title,pageid\t-"
    ) should (include("errors") and include("line 4") and include("title"))
  }

  it should "refuse a kind on a member that is not a plain string" in {
    refused(
      pair,
      onlyPair,
      "errors\tpage\tcase\tT pageid:RevisionId\t-",
      "errors\tpage\tgroup\town title,pageid\t-"
    ) should (include("errors") and include("line 1") and include("pageid"))
  }

  it should "refuse a kind on a member that title-params.tsv names" in {
    val titled = action("samplepage", param(0, "title"), param(1, "pageid", "integer"))
    refused(
      titled,
      onlyPair,
      "samplepage\tpage\tcase\tT title:PageId\t-",
      "samplepage\tpage\tgroup\town title,pageid\t-"
    ) should (include("samplepage") and include("line 1"))
  }

  it should "refuse a shared sum whose members do not fit" in {
    refused(
      TestModules.Sums.compare,
      Vector(RecordedGroup(GroupCheck.Max, Vector("fromtitle", "totitle"), None)),
      "samplecompare\tpage\tgroup\tPageRef fromtitle,totitle\t-"
    ) should (include("samplecompare") and include("line 1") and include("two title"))
    refused(
      pair,
      onlyPair,
      "errors\tpage\tgroup\tPageRef title,pageid\t-"
    ) should (include("errors") and include("line 1") and include("title"))
  }

  it should "refuse a case name that shadows a field's type or its enum" in {
    refused(
      TestModules.Sums.page,
      onlyPair,
      "samplepage\tpage\tcase\tPageTitle title\t-",
      "samplepage\tpage\tgroup\town title,pageid\t-"
    ) should (include("samplepage") and include("line 1") and include("PageTitle"))
    refused(
      TestModules.Sums.page,
      onlyPair,
      "samplepage\tpage\tcase\tPage title\t-",
      "samplepage\tpage\tgroup\town title,pageid\t-"
    ) should (include("samplepage") and include("line 1") and include("Page"))
  }

  private val blockGroups = TestModules.Sums.groups("sampleblock")
  private val blockGroup = "sampleblock\ttarget\tgroup\town id,user,userid,reblock,newblock\t-"

  it should "refuse a case that sends two members of an only group it covers" in {
    refused(
      TestModules.Sums.block,
      blockGroups,
      "sampleblock\ttarget\tcase\tBoth user userid\t-",
      blockGroup
    ) should (include("sampleblock") and include("line 1") and include("Both") and
      include("only") and include("user,userid"))
  }

  it should "refuse a case that may send two members of a max group, by its optional field" in {
    refused(
      TestModules.Sums.block,
      blockGroups,
      "sampleblock\ttarget\tcase\tAgain user reblock! newblock?\t-",
      blockGroup
    ) should (include("line 1") and include("Again") and include("max") and
      include("newblock,reblock"))
  }

  it should "refuse a case that sends a conflict's trigger with one of its members" in {
    refused(
      TestModules.Sums.block,
      blockGroups,
      "sampleblock\ttarget\tcase\tById id reblock!\t-",
      blockGroup
    ) should (include("line 1") and include("ById") and include("conflict") and include("id"))
  }

  it should "refuse a fixed value outside its member's enumeration" in {
    refused(
      TestModules.Sums.delete,
      Vector.empty,
      "sampledelete\titems\tcase\tT type=oldimage ids\t-",
      "sampledelete\titems\tgroup\town type,ids only\tsent together"
    ) should (include("sampledelete") and include("line 1") and include("oldimage"))
  }

  it should "refuse a flag on a member that is not a boolean" in {
    refused(
      pair,
      onlyPair,
      "errors\tpage\tcase\tT title!\t-",
      "errors\tpage\tgroup\town title,pageid\t-"
    ) should (include("errors") and include("line 1") and include("title"))
  }

  it should "refuse a relative side whose words are not Compare.Relative's" in {
    val other = action("samplecompare", param(0, "torelative", "enum", Vector("cur", "prev")))
    refused(
      other,
      Vector.empty,
      "samplecompare\tto\tgroup\tCompareSide torelative max\tthe server takes the first"
    ) should (include("samplecompare") and include("line 1") and include("torelative"))
  }
