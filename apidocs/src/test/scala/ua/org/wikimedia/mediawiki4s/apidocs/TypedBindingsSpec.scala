package ua.org.wikimedia.mediawiki4s.apidocs

import java.lang.reflect.Method
import java.lang.reflect.Modifier

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.modules.BindingStyle
import ua.org.wikimedia.mediawiki4s.modules.Revisions
import ua.org.wikimedia.mediawiki4s.query.Fields

/** The hand-kept table of the typed core bindings, checked against the bindings: their files and
  * tiers (through core's `BindingStyle`), their objects' public selections and entry points (by
  * reflection), and the modules the core docs know.
  */
class TypedBindingsSpec extends AnyFlatSpec with Matchers:

  private val Modules = "ua.org.wikimedia.mediawiki4s.modules"
  private val Generated = s"$Modules.generated"
  private val TypedTiers = Set("fixed", "selected")
  private val DefaultMember = "default"

  private lazy val docs = ApiDocs()

  /** The core binding files that state a typed tier, by name. */
  private lazy val typedBindings: Set[String] =
    val files = BindingStyle.bindingFiles(
      BindingStyle.sourceDir("core", "src/main/scala/ua/org/wikimedia/mediawiki4s/modules")
    )
    BindingStyle.statedTiers(files).collect { case (name, tier) if TypedTiers(tier) => name }.toSet

  /** The public `Fields` members of a binding object that are not selections a request maps to, by
    * object, member and reason.
    */
  private val NotSelections: Map[String, Map[String, String]] = Map(
    "Categories" -> Map(DefaultMember -> "an alias of title, which the entry's default names"),
    "ImageInfo" -> Map("recordFields" -> "a composite of other selections, for toRecord"),
    "LangLinks" -> Map(DefaultMember -> "an alias of link, which the entry's default names"),
    "Revisions" -> Map(
      "recordFields" -> "a composite of other selections, for toRecord",
      "recordFieldsWithContent" -> "a composite of other selections, for toRecordWithContent"
    ),
    "Users" -> Map(
      DefaultMember -> "an alias of identity, which the entry's default names",
      "recordFields" -> "a composite of other selections, for toRecord"
    )
  )

  private def objectOf(name: String): Class[?] = Class.forName(s"$Modules.$name$$")

  private def instanceOf(cls: Class[?]): AnyRef =
    // A static field: reflection reads it with no receiver.
    cls.getField("MODULE$").get(null) // scalafix:ok DisableSyntax.null

  private def isPublic(method: Method): Boolean =
    Modifier.isPublic(method.getModifiers) && !method.isSynthetic && !method.isBridge &&
      !method.getName.contains("$")

  /** The public `Fields` members of the object `name`, by member. */
  private def fieldsMembers(name: String): Map[String, Fields[?, ?]] =
    val cls = objectOf(name)
    val instance = instanceOf(cls)
    cls.getDeclaredMethods.toVector
      .filter(m => isPublic(m) && m.getParameterCount == 0)
      .filter(m => classOf[Fields[?, ?]].isAssignableFrom(m.getReturnType))
      .flatMap { m =>
        m.invoke(instance) match
          case fields: Fields[?, ?] => Some(m.getName -> fields)
          case _                    => None
      }
      .toMap

  /** Whether the binding object has the entry form: its method name and parameter types. */
  private def hasForm(binding: String, form: EntryForm): Boolean =
    val params = Class.forName(s"$Generated.${binding}Params")
    val fields = classOf[Fields[?, ?]]
    val signature: (String, Seq[Class[?]]) = form match
      case EntryForm.Empty         => ("apply", Seq.empty)
      case EntryForm.Fields        => ("apply", Seq(fields))
      case EntryForm.Params        => ("apply", Seq(params))
      case EntryForm.FieldsParams  => ("apply", Seq(fields, params))
      case EntryForm.Named(method) => (method, Seq(params))
    signature match
      case (name, types) =>
        objectOf(binding).getMethods.exists(m =>
          isPublic(m) && m.getName == name && m.getParameterTypes.toSeq == types
        )

  "TypedBindings" should "have an entry for every typed core binding" in {
    TypedBindings.all.map(_.binding).toSet shouldBe typedBindings
    TypedBindings.all.map(_.binding).distinct.size shouldBe TypedBindings.all.size
    TypedBindings.all.map(_.path).distinct.size shouldBe TypedBindings.all.size
  }

  it should "name only modules the core docs know" in {
    val unknown = TypedBindings.all.filterNot(e => docs.module(e.path).map(_.set) == Some("core"))
    unknown.map(_.path) shouldBe empty
  }

  it should "name each binding's own module" in {
    val wrong = for
      entry <- TypedBindings.all
      path = BindingStyle.metaOf(objectOf(entry.binding)).map(_.path)
      if !path.contains(entry.path)
    yield s"${entry.binding}: ${entry.path}, not $path"
    wrong shouldBe empty
  }

  it should "name only entry forms its binding has" in {
    val missing = for
      entry <- TypedBindings.all
      form <- entry.forms.toVector ++ entry.generatorForm
      if !hasForm(entry.binding, form)
    yield s"${entry.binding}: $form"
    missing shouldBe empty
  }

  it should "give a generator form exactly to the generators" in {
    val generators = Set(Shape.ListGenerator)
    for entry <- TypedBindings.all if entry.shape != Shape.Prop do
      withClue(entry.binding)(entry.generatorForm.isDefined shouldBe generators(entry.shape))
  }

  it should "list every public selection of a selection binding" in {
    for entry <- TypedBindings.all do
      val left = NotSelections.getOrElse(entry.fieldsFrom, Map.empty)
      val members = fieldsMembers(entry.fieldsFrom).keySet -- left.keySet
      withClue(entry.binding)(entry.selections.map(_.member).toSet shouldBe members)
      entry.selections.map(_.member).distinct.size shouldBe entry.selections.size
  }

  it should "compute each selection's values from the binding" in {
    TypedBindings
      .byPath("query+revisions")
      .get
      .selections
      .find(_.member == "content")
      .get
      .values shouldBe Revisions.content.values
    for
      entry <- TypedBindings.all
      members = fieldsMembers(entry.fieldsFrom)
      selection <- entry.selections
    do
      withClue(s"${entry.binding}.${selection.member}") {
        selection.values shouldBe members(selection.member).values
      }
  }

  it should "name as its default a selection whose values are the binding's default" in {
    for entry <- TypedBindings.all; default <- entry.default do
      val selection = entry.selections.find(_.member == default)
      withClue(entry.binding)(selection should not be empty)
      fieldsMembers(entry.fieldsFrom).get(DefaultMember).foreach { fields =>
        withClue(entry.binding)(selection.map(_.values) shouldBe Some(fields.values))
      }
  }

  it should "keep refused parameters the binding refuses" in {
    TypedBindings.byPath("query+revisions").get.refused should contain allOf (
      "limit",
      "dir",
      "start"
    )
    TypedBindings.byPath("query+backlinks").get.refused should contain("redirect")
  }

  it should "name only parameters and prop values the module has" in {
    val unknown = for
      entry <- TypedBindings.all
      module = docs.module(entry.path).get
      names = module.parameters.map(_.name).toSet
      wire <- entry.additions.map(_.wire) ++ entry.refused ++ entry.bounds.map(_.wire) ++
        entry.reads.map(_.wire)
      if !names(wire)
    yield s"${entry.path}: $wire"
    unknown shouldBe empty
    val unselectable = for
      entry <- TypedBindings.all
      addition <- entry.additions
      value <- addition.whenSelected
      if !entry.selections.exists(_.values(value))
    yield s"${entry.path}: ${addition.wire} when $value"
    unselectable shouldBe empty
  }

  it should "tie an addition only to a form its binding is called in" in {
    val wrong = for
      entry <- TypedBindings.all
      addition <- entry.additions
      form <- addition.form
      if !entry.forms(form)
    yield s"${entry.path}: ${addition.wire} in $form"
    wrong shouldBe empty
    TypedBindings.byPath("query+siteinfo").get.additions.map(_.form) shouldBe
      Vector(Some(EntryForm.Empty))
  }

  it should "bound the thumbnail size of imageinfo" in {
    TypedBindings.byPath("query+imageinfo").get.bounds shouldBe
      Vector(Bound("urlwidth", 1), Bound("urlheight", 1))
  }

  /** The selections a typed snippet can join for an entry: those it always includes (no prop
    * value), and each that is the first in table order to carry one of its own values among the
    * selections whose values it holds (so a request of exactly its values picks it).
    */
  private def joinable(entry: TypedBinding): Vector[Selection] =
    entry.selections.filter { selection =>
      selection.values.isEmpty || selection.values.exists { value =>
        entry.selections
          .find(other => other.values(value) && other.values.subsetOf(selection.values))
          .contains(selection)
      }
    }

  it should "give the selections a snippet can join labels of their own" in {
    val clashes = for
      entry <- TypedBindings.all
      members = fieldsMembers(entry.fieldsFrom)
      pair <- joinable(entry).combinations(2).toVector
      first <- pair.headOption.toVector
      second <- pair.lastOption.toVector
      common = members(first.member).labels.intersect(members(second.member).labels)
      if common.nonEmpty
    yield s"${entry.binding}: ${first.member} and ${second.member} share ${common.mkString(", ")}"
    clashes shouldBe empty
  }

  it should "find an entry by its path and no other" in {
    TypedBindings.byPath("query+categorymembers").map(_.binding) shouldBe Some("CategoryMembers")
    TypedBindings.byPath("query+example") shouldBe None
  }
