package ua.org.wikimedia.mediawiki4s.modules

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.id.{PageId, UserId}
import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import ua.org.wikimedia.mediawiki4s.query.{DeclaredKey, Fields, Gate}
import ua.org.wikimedia.mediawiki4s.session.UserInfo as SessionUserInfo
import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.user.UserTarget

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

  /** A user read from its name and its flags. */
  object ActorWithFlags:
    val user: Fields["user" *: EmptyTuple, Option[UserTarget.Actor] *: EmptyTuple] =
      BindingSupport.actorByFlags("user", Gate.anyOf("user"))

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

  /** Declared keys as bindings hold them: by themselves, in a lazy val, in a `Vector`. */
  object Declares:
    private[mediawiki4s] val PageIdKey: DeclaredKey[PageId] = DeclaredKey[PageId]("pageid")
    private[mediawiki4s] lazy val LaterKey: DeclaredKey[UserId] = DeclaredKey[UserId]("userid")
    private[mediawiki4s] val keys: Vector[DeclaredKey[?]] =
      Vector(DeclaredKey[PageTitle]("title").at("links[]"), PageIdKey.at("links[]"))

  /** A private key, which no reflection over the public members finds. */
  object HidesPrivate:
    private val HiddenKey: DeclaredKey[PageId] = DeclaredKey[PageId]("pageid")
    def read(row: ujson.Obj): PageId = HiddenKey.required(row)

  /** A key in an object of its own. */
  object HidesNested:
    object Inner:
      private[mediawiki4s] val HiddenKey: DeclaredKey[PageId] = DeclaredKey[PageId]("pageid")

  /** A key in a collection that is no `Vector`. */
  object HidesInMap:
    private[mediawiki4s] val byName: Map[String, DeclaredKey[PageId]] =
      Map("page" -> DeclaredKey[PageId]("pageid"))

  /** A model with a key that its `keys` leaves out. */
  object ForgetsOne:
    private val TitleKey: DeclaredKey[PageTitle] = DeclaredKey[PageTitle]("title")
    private val PageIdKey: DeclaredKey[PageId] = DeclaredKey[PageId]("pageid")
    private[mediawiki4s] val keys: Vector[DeclaredKey[?]] = Vector(TitleKey)
    def read(row: ujson.Obj): PageId = PageIdKey.required(row)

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

  it should "find a stale entry of the left-out table" in {
    val leftOut = Vector(("query+blocks", "id", "a block id"))
    IdKeyCheck.staleLeftOut(Vector.empty, leftOut, Set("query+blocks")) should have size 1
    IdKeyCheck.staleLeftOut(Vector.empty, leftOut, Set("query+info")) shouldBe empty
  }

  it should "find every declared key, in a lazy val and in a Vector too, by its whole path" in {
    IdKeyCheck.declared("query+links", IdKeyCheckSamples.Declares) shouldBe Vector(
      IdKeyCheck.Keyed("query+links", "LaterKey", "userid", Some("UserId")),
      IdKeyCheck.Keyed("query+links", "PageIdKey", "pageid", Some("PageId")),
      IdKeyCheck.Keyed("query+links", "keys", "links[].title", Some("PageTitle")),
      IdKeyCheck.Keyed("query+links", "keys", "links[].pageid", Some("PageId"))
    )
  }

  it should "refuse a declared key that it cannot read, naming the member" in {
    def refused(binding: AnyRef): String =
      (the[IllegalStateException] thrownBy IdKeyCheck.declared("query+links", binding)).getMessage
    for binding <- Vector(
        IdKeyCheckSamples.HidesPrivate,
        IdKeyCheckSamples.HidesNested
      )
    do refused(binding) should (include("query+links") and include("HiddenKey"))
    refused(IdKeyCheckSamples.HidesInMap) should include("byName")
  }

  it should "hold a declared key to its line, a nested one by its whole path" in {
    val nested = IdKeyCheck.Line("parse", "links[].title", "PageTitle")
    val shared = IdKeyCheck.Line("*", "pageid", "PageId")
    def key(path: String, kind: String) = IdKeyCheck.Keyed("parse", "keys", path, Some(kind))
    def problems(keyed: IdKeyCheck.Keyed*) =
      IdKeyCheck.mismatches(keyed, Vector(nested, shared), Vector.empty)
    problems(key("links[].title", "PageTitle"), key("pageid", "PageId")) shouldBe empty
    for wrong <- Vector(
        key("links[].title", "FileTitle"),
        key("links[].name", "PageTitle"),
        key("links[].pageid", "PageId")
      )
    do
      withClue(wrong)(problems(wrong) should have size 1)
      problems(wrong).head should (include("parse") and include(wrong.key))
  }

  it should "find a nested line that no declared key reads" in {
    val lines = Vector(IdKeyCheck.Line("parse", "links[].title", "PageTitle"))
    def unused(keyed: IdKeyCheck.Keyed*) =
      IdKeyCheck.unused(keyed, lines, Set("parse"), wildcards = false, Vector.empty)
    unused() shouldBe Vector("parse\tlinks[].title\tPageTitle: no field reads it")
    unused(IdKeyCheck.Keyed("parse", "keys", "links[].title", Some("PageTitle"))) shouldBe empty
  }

  it should "find a model's key that its keys leave out" in {
    IdKeyCheck.unlisted(IdKeyCheckSamples.Declares) should not be empty
    IdKeyCheck.unlisted(IdKeyCheckSamples.ForgetsOne).head should
      (include("ForgetsOne") and include("pageid"))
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

  it should "give a field of several keys by its first, which its kind is of" in {
    val user = IdKeyCheck.Keyed("query+revisions", "user", "user", Some("Actor"))
    IdKeyCheck.keyed("query+revisions", IdKeyCheckSamples.ActorWithFlags) shouldBe Vector(user)
    val line = IdKeyCheck.Line("query+revisions", "user", "Actor")
    IdKeyCheck.mismatches(Vector(user), Vector(line), Vector.empty) shouldBe empty
    IdKeyCheck.mismatches(Vector(user), Vector.empty, Vector.empty).head should
      (include("query+revisions") and include("user") and include("Actor"))
  }

  it should "find a user read as a plain value" in {
    val plain = Vector(IdKeyCheck.Keyed("compare", "fromuser", "fromuser", None))
    IdKeyCheck.mismatches(plain, table, Vector.empty).head should
      (include("fromuser") and include("looks like a user"))
    IdKeyCheck.mismatches(
      plain,
      table,
      Vector(("compare", "fromuser", "a reason"))
    ) shouldBe empty
  }

  it should "refuse a field of several keys with an id-like key no field reads" in {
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
    // modules.UserInfo decodes through the session's model, which holds the key
    val fields =
      IdKeyCheck.fields(objects) ++ IdKeyCheck.declared(UserInfoParams.meta.path, SessionUserInfo)
    val modules = CoreSnapshot.paths.toSet
    fields should contain(
      IdKeyCheck.Keyed("query+revisions", "parentid", "parentid", Some("RevisionId"))
    )
    fields should contain(IdKeyCheck.Keyed("parse", "keys", "links[].title", Some("PageTitle")))
    fields should contain(IdKeyCheck.Keyed("compare", "prev", "prev", Some("RevisionId")))
    IdKeyCheck.mismatches(fields, IdKeyCheck.lines, IdKeyCheck.LeftOut) shouldBe empty
    IdKeyCheck.unused(fields, IdKeyCheck.lines, modules, wildcards = true) shouldBe empty
    IdKeyCheck.staleLeftOut(fields, IdKeyCheck.LeftOut, modules) shouldBe empty
    IdKeyCheck.staleReadOutside(IdKeyCheck.lines, IdKeyCheck.ReadOutside) shouldBe empty
    val read = fields.map(f => (f.module, f.key)).toSet
    IdKeyCheck.ReadOutside.collect { case (m, path, _) if read((m, path)) => (m, path) } shouldBe
      empty
  }

  it should "name only modules of the recorded sets" in {
    val known =
      Vector("assessments", "core", "wikibase", "wikimedia", "wikisource")
        .flatMap(SetSnapshot(_).paths)
        .toSet + "*"
    IdKeyCheck.lines.map(_.module).filterNot(known) shouldBe empty
  }

  "The core bindings and models" should "declare the keys they read" in {
    DeclaredKeyUses.problems("api/core", "modules") shouldBe empty
  }
