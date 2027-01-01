package ua.org.wikimedia.mediawiki4s.modules

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.id.{PageId, UserId}
import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import ua.org.wikimedia.mediawiki4s.query.{Fields, Gate}

/** Binding-like objects that the check must refuse or read in full. */
object IdKeyCheckSamples:

  /** A selection on an object that has no params class. */
  object NoParams:
    val ids: Fields["pageid" *: EmptyTuple, PageId *: EmptyTuple] =
      Fields.required[PageId]("pageid")

  /** A field that reads two keys. */
  object TwoKeys:
    val both: Fields[Tuple, Tuple] =
      new Fields(Vector(Fields.Spec("both", Gate.Always, _ => 0, Vector("a", "b"), None)))

  /** A field that reads two keys and has a kind. */
  object TwoKeysWithKind:
    val both: Fields[Tuple, Tuple] =
      new Fields(Vector(Fields.Spec("both", Gate.Always, _ => 0, Vector("a", "b"), Some("PageId"))))

  /** A user read from its name and its id, beside a field that reads the id alone. */
  object ActorWithId:
    val user: Fields[Tuple, Tuple] =
      new Fields(Vector(Fields.Spec("user", Gate.Always, _ => 0, Vector("user", "userid"), None)))
    val userid: Fields["userid" *: EmptyTuple, Option[UserId] *: EmptyTuple] =
      Fields.optionalId[UserId]("userid")

  /** A user read from its name and its id, with no field that reads the id alone. */
  object ActorAlone:
    val user: Fields[Tuple, Tuple] =
      new Fields(Vector(Fields.Spec("user", Gate.Always, _ => 0, Vector("user", "userid"), None)))

  /** Two selections whose fields share a label and a gate but read different keys. */
  object SameLabel:
    val first: Fields["id" *: EmptyTuple, PageId *: EmptyTuple] =
      Fields.required[PageId]("id", Gate.Always, "pageid")
    val second: Fields["id" *: EmptyTuple, Long *: EmptyTuple] =
      Fields.required[Long]("id", Gate.Always, "rcid")

class IdKeyCheckSpec extends AnyFlatSpec with Matchers:

  private val table = Vector(
    IdKeyCheck.Line("*", "parentid", "RevisionId"),
    IdKeyCheck.Line("compare", "prev", "RevisionId")
  )

  "IdKeyCheck" should "find a key read as another kind or as a plain number" in {
    val fields = Vector(
      IdKeyCheck.Keyed("query+revisions", "parentid", "parentid", None),
      IdKeyCheck.Keyed("compare", "prev", "prev", Some("UserId"))
    )
    IdKeyCheck.mismatches(fields, table, Vector.empty) should have size 2
  }

  it should "find a title key read as a plain value, naming the key and PageTitle" in {
    val titles = Vector(IdKeyCheck.Line("query+search", "title", "PageTitle"))
    val plain = Vector(
      IdKeyCheck.Keyed("query+search", "title", "title", None),
      IdKeyCheck.Keyed("compare", "fromtitle", "fromtitle", None)
    )
    val found = IdKeyCheck.mismatches(plain, titles, Vector.empty)
    found should have size 2
    found.head should (include("title") and include("PageTitle"))
    found.last should (include("fromtitle") and include("looks like a title"))
    IdKeyCheck.mismatches(
      Vector(IdKeyCheck.Keyed("query+search", "title", "title", Some("PageTitle"))),
      titles,
      Vector.empty
    ) shouldBe empty
    IdKeyCheck.mismatches(
      Vector(IdKeyCheck.Keyed("query+search", "sectiontitle", "sectiontitle", None)),
      titles,
      Vector(("query+search", "sectiontitle", "a section heading"))
    ) shouldBe empty
  }

  it should "check a field by its key, not its label" in {
    val fields =
      Vector(IdKeyCheck.Keyed("query+revisions", "parent", "parentid", Some("RevisionId")))
    IdKeyCheck.mismatches(fields, table, Vector.empty) shouldBe empty
  }

  it should "find an id kind on a key the table does not give, and an id-like key left unlisted" in {
    val fields = Vector(
      IdKeyCheck.Keyed("query+info", "touched", "touched", Some("PageId")),
      IdKeyCheck.Keyed("query+blocks", "id", "id", None)
    )
    IdKeyCheck.mismatches(fields, table, Vector.empty) should have size 2
    IdKeyCheck.mismatches(fields.take(1), table, Vector.empty) should have size 1
    IdKeyCheck.mismatches(
      fields.drop(1),
      table,
      Vector(("query+blocks", "id", "a block id"))
    ) shouldBe empty
  }

  it should "find an unused line of the project's modules and an unused * line only where asked" in {
    val fields =
      Vector(IdKeyCheck.Keyed("query+revisions", "parentid", "parentid", Some("RevisionId")))
    IdKeyCheck.unused(fields, table, Set("compare"), wildcards = true) should have size 1
    IdKeyCheck.unused(fields, table, Set("query+revisions"), wildcards = true) shouldBe empty
    IdKeyCheck.unused(Vector.empty, table, Set.empty, wildcards = false) shouldBe empty
    IdKeyCheck.unused(Vector.empty, table, Set.empty, wildcards = true) should have size 1
  }

  it should "not count a line that is read outside the bindings as unused" in {
    val lines = Vector(IdKeyCheck.Line("query+allpages", "title", "PageTitle"))
    IdKeyCheck.unused(
      Vector.empty,
      lines,
      Set("query+allpages"),
      wildcards = false,
      Vector.empty
    ) shouldBe
      Vector("query+allpages\ttitle\tPageTitle: no field reads it")
    IdKeyCheck.unused(
      Vector.empty,
      lines,
      Set("query+allpages"),
      wildcards = false,
      Vector(("query+allpages", "title", "model.PageEntry's reader"))
    ) shouldBe empty
  }

  it should "find an entry of the table of lines read outside the bindings without its line" in {
    IdKeyCheck.staleReadOutside(
      Vector.empty,
      Vector(("query+allpages", "title", "model.PageEntry's reader"))
    ) shouldBe Vector("query+allpages title: no line of id-keys.tsv")
  }

  it should "find a stale entry of the left-out table and a nested line without its reader" in {
    val leftOut = Vector(("query+blocks", "id", "a block id"))
    IdKeyCheck.staleLeftOut(Vector.empty, leftOut, Set("query+blocks")) should have size 1
    IdKeyCheck.staleLeftOut(Vector.empty, leftOut, Set("query+info")) shouldBe empty
    val nested = Vector(IdKeyCheck.Line("query+globaluserinfo", "merged[].id", "UserId"))
    IdKeyCheck.nestedProblems(nested, Vector.empty) should have size 1
    IdKeyCheck.nestedProblems(
      Vector.empty,
      Vector(("query+globaluserinfo", "merged[].id", "a reader"))
    ) should have size 1
  }

  it should "refuse a binding object without a params class, naming it" in {
    (the[IllegalStateException] thrownBy IdKeyCheck.fields(
      Seq(IdKeyCheckSamples.NoParams.getClass)
    )).getMessage should include("NoParams")
  }

  it should "leave out a field of several keys and no kind whose id-like keys another field reads" in {
    IdKeyCheck.keyed("compare", IdKeyCheckSamples.TwoKeys) shouldBe empty
    IdKeyCheck.keyed("query+usercontribs", IdKeyCheckSamples.ActorWithId) shouldBe
      Vector(IdKeyCheck.Keyed("query+usercontribs", "userid", "userid", Some("UserId")))
  }

  it should "refuse a field of several keys with a kind, or with an id-like key no field reads" in {
    (the[IllegalStateException] thrownBy IdKeyCheck.keyed(
      "compare",
      IdKeyCheckSamples.TwoKeysWithKind
    )).getMessage should (include("compare") and include("both"))
    (the[IllegalStateException] thrownBy IdKeyCheck.keyed(
      "query+usercontribs",
      IdKeyCheckSamples.ActorAlone
    )).getMessage should (include("user") and include("userid"))
  }

  it should "keep every field of a label and gate that reads another key" in {
    IdKeyCheck.keyed("compare", IdKeyCheckSamples.SameLabel).toSet shouldBe Set(
      IdKeyCheck.Keyed("compare", "id", "pageid", Some("PageId")),
      IdKeyCheck.Keyed("compare", "id", "rcid", None)
    )
  }

  it should "read a line of two fields as an error naming it" in {
    (the[IllegalArgumentException] thrownBy IdKeyCheck.read("# c\n*\tns\n")).getMessage should
      include("line 2")
    IdKeyCheck.read("# c\r\n\r\n*\tns\tNamespace\r\n") shouldBe
      Vector(IdKeyCheck.Line("*", "ns", "Namespace"))
  }

  private val objects: Vector[Class[?]] = BindingStyle.bindingObjects(
    BindingStyle.bindingFiles(
      BindingStyle.sourceDir("api/core", "src/main/scala/ua/org/wikimedia/mediawiki4s/modules")
    ),
    "ua.org.wikimedia.mediawiki4s.modules"
  )

  "The core bindings" should "read every id key as the kind id-keys.tsv gives it" in {
    val fields = IdKeyCheck.fields(objects)
    val modules = CoreSnapshot.paths.toSet
    fields should contain(
      IdKeyCheck.Keyed("query+revisions", "parentid", "parentid", Some("RevisionId"))
    )
    fields should contain(IdKeyCheck.Keyed("compare", "prev", "prev", Some("RevisionId")))
    IdKeyCheck.mismatches(fields, IdKeyCheck.lines, IdKeyCheck.LeftOut) shouldBe empty
    IdKeyCheck.unused(fields, IdKeyCheck.lines, modules, wildcards = true) shouldBe empty
    IdKeyCheck.staleLeftOut(fields, IdKeyCheck.LeftOut, modules) shouldBe empty
    IdKeyCheck.nestedProblems(IdKeyCheck.lines, IdKeyCheck.Nested) shouldBe empty
    IdKeyCheck.staleReadOutside(IdKeyCheck.lines, IdKeyCheck.ReadOutside) shouldBe empty
  }

  it should "name only modules of the recorded sets" in {
    val known =
      Vector("assessments", "core", "wikibase", "wikimedia", "wikisource")
        .flatMap(SetSnapshot(_).paths)
        .toSet + "*"
    IdKeyCheck.lines.map(_.module).filterNot(known) shouldBe empty
  }
