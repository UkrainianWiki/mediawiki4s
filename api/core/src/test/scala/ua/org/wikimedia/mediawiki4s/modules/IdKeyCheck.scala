package ua.org.wikimedia.mediawiki4s.modules

import java.lang.reflect.Modifier
import java.nio.charset.StandardCharsets
import ua.org.wikimedia.mediawiki4s.query.Fields

/** The response side's id check: every binding's selection fields against `id-keys.tsv`
  * (`codegen/src/main/resources/id-keys.tsv`, on the test classpath), both ways.
  *
  * A field records the kind of value it reads where it is built (`Fields.Spec.kind`: the name of an
  * id type or of a title type, or `Namespace`); the table gives the kind each key holds, per module
  * path or for every module (`*`); a binding's selections are its public zero-argument methods that
  * return a `Fields`. A field whose kind differs from its key's, a field that reads an id-like key
  * (`id`, or a name ending in `id` or `ids`) or a title-like key (`title`, or a name ending in
  * `title`) as no kind without a line or an entry of [[LeftOut]], and a line no field reads all
  * fail. Core and the packs each run it on their own binding objects, through [[BindingStyle]]; the
  * `*` lines are checked by core's run. Computed fields and the hand-written decoders are outside
  * it (their keys are no field's), and so are the nested keys a model's own reader reads inside one
  * selection, which [[Nested]] lists with that reader.
  */
object IdKeyCheck:

  /** A line of id-keys.tsv. */
  final case class Line(module: String, path: String, kind: String)

  /** A selection field of a binding: the binding's module path, the field's label, the key it reads
    * and the kind it records.
    */
  final case class Keyed(module: String, label: String, key: String, kind: Option[String])

  private val AnyModule = "*"
  private val FieldCount = 3

  /** The lines of a table, comments and blank lines skipped; a line that is not three tab-separated
    * fields fails naming its number.
    */
  def read(text: String): Vector[Line] =
    text.split("\n", -1).toVector.map(_.stripSuffix("\r")).zipWithIndex.collect {
      case (line, index) if line.nonEmpty && !line.startsWith("#") && !line.isBlank =>
        line.split("\t", -1).toVector match
          case Vector(module, path, kind) => Line(module, path, kind)
          case parts                      =>
            throw IllegalArgumentException(
              s"id-keys.tsv line ${index + 1}: expected $FieldCount tab-separated fields, " +
                s"found ${parts.size}: $line"
            )
    }

  private val Resource = "/id-keys.tsv"

  /** The repository's table. */
  lazy val lines: Vector[Line] =
    val found = Option(getClass.getResourceAsStream(Resource))
    require(found.isDefined, s"$Resource is not on the test classpath")
    val stream = found.get
    try read(new String(stream.readAllBytes(), StandardCharsets.UTF_8))
    finally stream.close()

  /** The selection fields of the binding objects, each object's module path from its params class
    * (an object without one fails, naming it, rather than being passed over).
    */
  def fields(objects: Seq[Class[?]]): Vector[Keyed] =
    objects.toVector.flatMap { cls =>
      val meta = BindingStyle
        .metaOf(cls)
        .getOrElse(
          throw IllegalStateException(s"${cls.getName}: a binding object without a params class")
        )
      keyed(meta.path, cls.getField("MODULE$").get(null)) // scalafix:ok DisableSyntax.null
    }

  /** Every field of the public zero-argument methods of `binding` that return a `Fields` (its
    * selections; one taking arguments or a private one is not walked), each once: a computed field,
    * which names no key, is left out. A field that reads several keys (a user read from its name
    * and flags or id, `BindingSupport.actorByFlags`) gives none of them its kind: one of no kind is
    * left out when each id-like key among them is read by a field of one key of the same module,
    * which the table then checks, and fails naming it otherwise; one with a kind fails, naming it.
    */
  def keyed(module: String, binding: AnyRef): Vector[Keyed] =
    val specs = binding.getClass.getMethods.toVector
      .filter(m =>
        m.getParameterCount == 0 && !Modifier.isStatic(m.getModifiers) && !m.isBridge &&
          !m.isSynthetic && classOf[Fields[?, ?]].isAssignableFrom(m.getReturnType)
      )
      .sortBy(_.getName)
      .flatMap { method =>
        method.invoke(binding) match
          case fields: Fields[?, ?] => fields.specs
          case _                    => Vector.empty
      }
    severalKeys(module, specs)
    specs.flatMap { spec =>
      spec.keys match
        case Vector(key) => Some(Keyed(module, spec.label, key, spec.kind))
        case _           => None
    }.distinct

  /** Fails for a field of several keys that has a kind, or one of whose id-like keys no field of
    * one key among `specs` reads.
    */
  def severalKeys(module: String, specs: Seq[Fields.Spec]): Unit =
    val single = specs.collect { case spec if spec.keys.size == 1 => spec.keys.head }.toSet
    specs.filter(_.keys.size > 1).foreach { spec =>
      val keys = spec.keys.mkString(", ")
      if spec.kind.isDefined then
        throw IllegalStateException(s"$module: ${spec.label} reads several keys ($keys)")
      spec.keys.filter(key => idLike(key) && !single(key)).foreach { key =>
        throw IllegalStateException(
          s"$module: ${spec.label} reads several keys ($keys), and no field of one key reads $key"
        )
      }
    }

  /** The kind the table gives `key` of `module`: the module's own line, else the `*` line. */
  def kindOf(lines: Seq[Line], module: String, key: String): Option[String] =
    lines
      .find(l => l.module == module && l.path == key)
      .orElse(lines.find(l => l.module == AnyModule && l.path == key))
      .map(_.kind)

  private def idLike(key: String): Boolean =
    key.endsWith("id") || key.endsWith("ids")

  /** A key named `title` or ending in it (`fromtitle`, `redirecttitle`). */
  private def titleLike(key: String): Boolean = key.endsWith("title")

  /** Each field whose kind is not its key's, and each id-like key read as no kind that no line
    * gives a kind and `leftOut` (module, key, reason) does not hold.
    */
  def mismatches(
      fields: Seq[Keyed],
      lines: Seq[Line],
      leftOut: Seq[(String, String, String)]
  ): Vector[String] =
    val held = leftOut.map((module, key, _) => (module, key)).toSet
    fields.toVector.flatMap { f =>
      val expected = kindOf(lines, f.module, f.key)
      def shown(kind: Option[String], none: String) = kind.getOrElse(none)
      if f.kind != expected then
        Some(
          s"${f.module}: ${f.label} reads ${f.key} as ${shown(f.kind, "no id")}, " +
            s"id-keys.tsv says ${shown(expected, "nothing")}"
        )
      else if f.kind.isEmpty && idLike(f.key) && !held((f.module, f.key)) then
        Some(
          s"${f.module}: ${f.label} reads ${f.key}, which looks like an id, as a plain value; " +
            "give it a line of id-keys.tsv or an entry of IdKeyCheck.LeftOut with its reason"
        )
      else if f.kind.isEmpty && titleLike(f.key) && !held((f.module, f.key)) then
        Some(
          s"${f.module}: ${f.label} reads ${f.key}, which looks like a title, as a plain " +
            "value; give it a line of id-keys.tsv (PageTitle or another title kind) or an entry " +
            "of IdKeyCheck.LeftOut with its reason"
        )
      else None
    }.distinct

  private def nested(path: String): Boolean = path.contains('.') || path.contains("[]")

  /** The lines of `modules`, and with `wildcards` the `*` lines, that no field reads; nested lines
    * are [[nestedProblems]]'.
    */
  def unused(
      fields: Seq[Keyed],
      lines: Seq[Line],
      modules: Set[String],
      wildcards: Boolean
  ): Vector[String] =
    unused(fields, lines, modules, wildcards, ReadOutside)

  /** As [[unused]], leaving out the lines of `readOutside`: (module, path, where it is read). */
  def unused(
      fields: Seq[Keyed],
      lines: Seq[Line],
      modules: Set[String],
      wildcards: Boolean,
      readOutside: Seq[(String, String, String)]
  ): Vector[String] =
    val outside = readOutside.map((module, path, _) => (module, path)).toSet
    lines.toVector
      .filter(l => modules(l.module) || (wildcards && l.module == AnyModule))
      .filterNot(l => nested(l.path))
      .filterNot(l => outside((l.module, l.path)))
      .filterNot { l =>
        fields.exists(f =>
          f.key == l.path && (l.module == AnyModule || f.module == l.module) &&
            kindOf(lines, f.module, f.key).contains(l.kind)
        )
      }
      .map(l => s"${l.module}\t${l.path}\t${l.kind}: no field reads it")

  /** The entries of `leftOut` of a module in `modules` that no field reads as no kind. */
  def staleLeftOut(
      fields: Seq[Keyed],
      leftOut: Seq[(String, String, String)],
      modules: Set[String]
  ): Vector[String] =
    leftOut.toVector.collect {
      case (module, key, reason)
          if modules(module) &&
            !fields.exists(f => f.module == module && f.key == key && f.kind.isEmpty) =>
        s"$module $key ($reason): no field reads it"
    }

  /** A nested line without an entry of `nested` (module, path, reader), and an entry without its
    * line.
    */
  def nestedProblems(lines: Seq[Line], nested: Seq[(String, String, String)]): Vector[String] =
    val listed = nested.map((module, path, _) => (module, path)).toSet
    val nestedLines = lines.filter(l => this.nested(l.path)).map(l => (l.module, l.path)).toSet
    (nestedLines -- listed).toVector.sorted.map((m, p) =>
      s"$m $p: no entry of IdKeyCheck.Nested"
    ) ++
      (listed -- nestedLines).toVector.sorted.map((m, p) => s"$m $p: no line of id-keys.tsv")

  /** The id-like and title-like keys read as plain values, with the reason (the kinds the opaque
    * ids leave out, as `NameFilesSpec`'s `LeftOut` does on the request side).
    */
  val LeftOut: Vector[(String, String, String)] =
    Vector(
      ("wbgetentities", "id", "a Wikibase entity id, a string"),
      ("query+info", "displaytitle", "HTML the page shows as its title, not a title"),
      ("query+search", "sectiontitle", "a section heading, not a page's title"),
      ("parse", "displaytitle", "HTML the page shows as its title, not a title"),
      ("parse", "subtitle", "HTML of the line under the title, not a title")
    )

  /** The entries of `readOutside` that no line of `lines` has. */
  def staleReadOutside(
      lines: Seq[Line],
      readOutside: Seq[(String, String, String)]
  ): Vector[String] =
    val held = lines.map(l => (l.module, l.path)).toSet
    readOutside.toVector.collect {
      case (module, path, _) if !held((module, path)) => s"$module $path: no line of id-keys.tsv"
    }

  /** The lines of id-keys.tsv that no field of a binding's selection reads, with where they are
    * read: by a model's own reader (a fixed row), or only by `apidocs`' link graph, for the answers
    * of modules that have no binding yet (`mwx`'s chains): (module, path, where).
    */
  val ReadOutside: Vector[(String, String, String)] = Vector(
    ("block", "id", "Block's decoder"),
    ("block", "userID", "Block's decoder"),
    ("delete", "title", "Delete's decoder"),
    ("edit", "newrevid", "Edit's decoder"),
    ("edit", "oldrevid", "Edit's decoder"),
    ("edit", "title", "Edit's decoder"),
    ("move", "from", "Move's decoder"),
    ("move", "talkfrom", "Move's decoder"),
    ("move", "talkto", "Move's decoder"),
    ("move", "to", "Move's decoder"),
    ("protect", "title", "Protect's decoder"),
    ("purge", "title", "Purge's decoder"),
    ("query+allcategories", "category", "no binding yet: apidocs' link graph (mwx's chains)"),
    ("query+alldeletedrevisions", "title", "AllDeletedRevisions' page reader"),
    ("query+allfileusages", "title", "no binding yet: apidocs' link graph (mwx's chains)"),
    ("query+allimages", "name", "no binding yet: apidocs' link graph (mwx's chains)"),
    ("query+allimages", "title", "no binding yet: apidocs' link graph (mwx's chains)"),
    ("query+alllinks", "title", "no binding yet: apidocs' link graph (mwx's chains)"),
    ("query+allpages", "title", "model.PageEntry's reader"),
    ("query+allrevisions", "title", "AllRevisions' page reader"),
    ("query+alltransclusions", "title", "no binding yet: apidocs' link graph (mwx's chains)"),
    ("query+allusers", "blockid", "Users' block reader"),
    ("query+backlinks", "title", "model.Backlink's reader"),
    ("query+categorymembers", "title", "model.CategoryMember's reader"),
    ("query+deletedrevs", "title", "no binding yet: apidocs' link graph (mwx's chains)"),
    ("query+embeddedin", "title", "model.EmbeddedInPage's reader"),
    ("query+exturlusage", "title", "no binding yet: apidocs' link graph (mwx's chains)"),
    ("query+filearchive", "name", "no binding yet: apidocs' link graph (mwx's chains)"),
    ("query+filearchive", "title", "no binding yet: apidocs' link graph (mwx's chains)"),
    ("query+geosearch", "title", "no binding yet: apidocs' link graph (mwx's chains)"),
    ("query+images", "title", "Images' row reader"),
    ("query+imageusage", "title", "no binding yet: apidocs' link graph (mwx's chains)"),
    ("query+iwbacklinks", "title", "no binding yet: apidocs' link graph (mwx's chains)"),
    ("query+langbacklinks", "title", "no binding yet: apidocs' link graph (mwx's chains)"),
    ("query+links", "title", "model.PageLink's reader"),
    ("query+mostviewed", "title", "no binding yet: apidocs' link graph (mwx's chains)"),
    ("query+pageswithprop", "title", "no binding yet: apidocs' link graph (mwx's chains)"),
    ("query+prefixsearch", "title", "no binding yet: apidocs' link graph (mwx's chains)"),
    ("query+projectpages", "title", "wikimedia.assessments.ProjectPages' page reader"),
    ("query+protectedtitles", "title", "no binding yet: apidocs' link graph (mwx's chains)"),
    ("query+random", "title", "no binding yet: apidocs' link graph (mwx's chains)"),
    ("query+templates", "title", "model.PageLink's reader"),
    ("query+userinfo", "id", "session.UserInfo's decoder"),
    ("query+users", "blockid", "Users' block reader"),
    ("query+watchlist", "title", "no binding yet: apidocs' link graph (mwx's chains)"),
    ("query+watchlistraw", "title", "no binding yet: apidocs' link graph (mwx's chains)"),
    ("undelete", "title", "Undelete's decoder"),
    ("upload", "filename", "Upload's decoder")
  )

  /** The nested key paths of id-keys.tsv, each read by a model's own reader inside one selection,
    * where the selection's reflection cannot see it, or by no binding yet: (module, path, the
    * reader or why there is none).
    */
  val Nested: Vector[(String, String, String)] = Vector(
    ("move", "subpages-talk[].from", "Move's decoder"),
    ("move", "subpages-talk[].to", "Move's decoder"),
    ("move", "subpages[].from", "Move's decoder"),
    ("move", "subpages[].to", "Move's decoder"),
    ("parse", "categories[].category", "model.ParsedCategory's reader"),
    ("parse", "iwlinks[].title", "model.ParsedWikiLink's reader"),
    ("parse", "langlinks[].title", "model.ParsedLanguageLink's reader"),
    ("parse", "links[].ns", "model.ParsedLink's reader"),
    ("parse", "links[].title", "model.ParsedLink's reader"),
    ("parse", "sections[].fromtitle", "model.ParsedSection.ofSections"),
    ("parse", "templates[].ns", "model.ParsedLink's reader"),
    ("parse", "templates[].title", "model.ParsedLink's reader"),
    ("parse", "tocdata.sections[].fromTitle", "model.ParsedSection.ofContents"),
    ("query+backlinks", "redirlinks[].ns", "model.Backlink's reader"),
    ("query+backlinks", "redirlinks[].pageid", "model.Backlink's reader"),
    ("query+backlinks", "redirlinks[].title", "model.Backlink's reader"),
    ("query+globaluserinfo", "merged[].id", "wikimedia.model.MergedAccount's reader"),
    ("query+info", "protection[].source", "model.Protection's reader"),
    ("query+proofread", "proofread.quality_text", "wikisource.Proofread's decoder"),
    ("query+proofreadinfo", "proofreadnamespaces.index.id", "wikisource.ProofreadInfo's decoder"),
    ("query+proofreadinfo", "proofreadnamespaces.page.id", "wikisource.ProofreadInfo's decoder"),
    (
      "query+proofreadinfo",
      "proofreadqualitylevels[].category",
      "wikisource.ProofreadInfo's decoder"
    ),
    ("query+querypage", "results[].title", "no binding yet: apidocs' link graph (mwx's chains)"),
    ("query+siteinfo", "general.mainpage", "SiteInfo's decoder"),
    ("query+siteinfo", "general.nofollownsexceptions[]", "SiteInfo.linkRules' decoder"),
    ("query+siteinfo", "namespacealiases[].id", "SiteInfo's decoder"),
    ("query+siteinfo", "namespaces.*.id", "SiteInfo's decoder"),
    ("wbsearchentities", "search[].pageid", "wikibase.WbSearchEntities' decoder"),
    ("wbsearchentities", "search[].title", "wikibase.WbSearchEntities' decoder")
  )
