package ua.org.wikimedia.mediawiki4s.codegen

import java.nio.charset.StandardCharsets
import java.nio.file.Path

import scala.annotation.tailrec

/** The golden snapshot set and small hand-built modules, shared by the generator's specs. */
object TestModules:

  lazy val sample: SnapshotSet =
    Snapshot.read(
      Path.of(getClass.getResource("/golden/snapshots/sample/set.json").toURI).getParent
    )

  /** The id parameters of the golden set: `query+samples`' `pageid` and `sampleedit`'s `ids`. */
  val sampleIds: IdParams =
    IdParams.parse("query+samples\tpageid\tPageId\nsampleedit\tids\tRevisionId\n")

  /** The title parameter of the golden set: `query+samples`' `title`, any page. */
  val sampleTitles: TitleParams = TitleParams.parse("query+samples\ttitle\tpage\n")

  /** The sum of the golden set: `query+samples`' `title` and `pageid`, a recorded `max` group. */
  val sampleSums: SumParams =
    SumParams.parse("query+samples\tpage\tgroup\tPageRef title,pageid\t-\n")

  def module(path: String): SnapshotModule =
    sample.modules.find(_.path == path).getOrElse(throw new NoSuchElementException(path))

  private val Variable = "\\{([^}]+)\\}".r

  /** An optional, single-valued parameter with no constraints; change it with `copy`. */
  def param(
      index: Int,
      name: String,
      typeName: String = "string",
      values: Vector[String] = Vector.empty
  ): SnapshotParam =
    SnapshotParam(
      index = index,
      name = name,
      typeName = typeName,
      values = values,
      required = false,
      multi = false,
      default = None,
      deprecated = false,
      sensitive = false,
      lowLimit = None,
      highLimit = None,
      min = None,
      max = None,
      highMax = None,
      maxBytes = None,
      maxChars = None,
      allSpecifier = None,
      deprecatedValues = Set.empty,
      internalValues = Set.empty,
      subtypes = Vector.empty,
      tokenType = None,
      selectsSubmodules = false,
      submoduleParamPrefix = None,
      templateVars = Variable.findAllMatchIn(name).map(_.group(1)).toVector
    )

  /** An action module of source `MediaWiki` with no prefix and no flags. */
  def action(path: String, params: SnapshotParam*): SnapshotModule =
    SnapshotModule(
      path = path,
      name = path,
      prefix = "",
      group = Some("action"),
      source = Some("MediaWiki"),
      generator = false,
      mustBePosted = false,
      readRights = false,
      writeRights = false,
      deprecated = false,
      internal = false,
      dynamicParameters = false,
      parameters = params.toVector.filter(_.templateVars.isEmpty),
      templated = params.toVector.filter(_.templateVars.nonEmpty)
    )

  /** A `list=` module `query+{name}` with the prefix `xx`. */
  def listModule(name: String, params: SnapshotParam*): SnapshotModule =
    action(s"query+$name", params*).copy(name = name, prefix = "xx", group = Some("list"))

  /** Modules with groups of parameters that exclude each other, the lines of `sum-params.tsv` that
    * make their sums, and their models; every kind of line, member and case is here once.
    */
  object Sums:

    val ids: IdParams = IdParams.parse(
      Vector(
        "sampleblock\tid\tBlockId",
        "sampleblock\tuserid\tUserId",
        "samplecompare\tfromid\tPageId",
        "samplecompare\tfromrev\tRevisionId",
        "samplecompare\ttoid\tPageId",
        "samplecompare\ttorev\tRevisionId",
        "samplelanguage\tpageid\tPageId",
        "samplenotify\tpageid\tPageId",
        "sampleold\toldid\tPageId",
        "samplepage\tpageid\tPageId",
        "samplequery\tpageids\tPageId",
        "samplequery\trevids\tRevisionId",
        "sampletwo\tpageid\tPageId",
        "sampletwo\tpageids\tPageId",
        "sampletwo\trevids\tRevisionId"
      ).mkString("", "\n", "\n")
    )

    val titles: TitleParams = TitleParams.parse(
      Vector(
        "samplecompare\tfromtitle\tpage",
        "samplecompare\ttotitle\tpage",
        "sampledelete\ttarget\tpage",
        "samplelanguage\ttitle\tpage",
        "samplenotify\ttitle\tpage",
        "sampleold\toldtitle\tpage",
        "samplepage\ttitle\tpage",
        "samplequery\ttitles\tpage",
        "sampletwo\ttitle\tpage",
        "sampletwo\ttitles\tpage"
      ).mkString("", "\n", "\n")
    )

    /** An `only` group as a `PageRef`, and a text beside it in no group. */
    val page: SnapshotModule =
      action("samplepage", param(0, "title"), param(1, "pageid", "integer"), param(2, "text"))

    /** A `block`: an `only`, a `max` and a `conflict` group folded into one own sum, with flag
      * members and a deprecated member in no case.
      */
    val block: SnapshotModule = action(
      "sampleblock",
      param(0, "user"),
      param(1, "id", "integer"),
      param(2, "userid", "integer").copy(deprecated = true),
      param(3, "reblock", "boolean"),
      param(4, "newblock", "boolean")
    )

    /** A `revisiondelete`: an `alone` group with fixed values and members of their own kinds. */
    val delete: SnapshotModule = action(
      "sampledelete",
      param(0, "type", "enum", Vector("archive", "logging", "revision")).copy(required = true),
      param(1, "ids").copy(required = true, multi = true),
      param(2, "target")
    )

    /** A `compare`: two `alone` sides of a shared sum, one without `Relative`, `least` sets and a
      * group left out against a deprecated member.
      */
    val compare: SnapshotModule = action(
      "samplecompare",
      param(0, "fromtitle"),
      param(1, "fromid", "integer"),
      param(2, "fromrev", "integer"),
      param(3, "fromtext").copy(deprecated = true),
      param(4, "fromslots").copy(multi = true),
      param(5, "totitle"),
      param(6, "toid", "integer"),
      param(7, "torev", "integer"),
      param(8, "torelative", "enum", Vector("cur", "next", "prev"))
    )

    /** A `setnotificationtimestamp`: a case of a flag alone and a case of a nested `PageRef`. */
    val notification: SnapshotModule = action(
      "samplenotify",
      param(0, "entirewatchlist", "boolean"),
      param(1, "title"),
      param(2, "pageid", "integer")
    )

    /** A `setpagelanguage`: a group the probe cannot find, given by a `php` line. */
    val language: SnapshotModule =
      action("samplelanguage", param(0, "title"), param(1, "pageid", "integer"))

    /** A group of deprecated members only. */
    val old: SnapshotModule =
      action(
        "sampleold",
        param(0, "oldtitle").copy(deprecated = true),
        param(1, "oldid", "integer").copy(deprecated = true)
      )

    /** The subtypes of a list's `user` and `excludeuser`: a name, an actor's other forms, an id. */
    val UserSubtypes: Vector[String] = Vector("name", "ip", "temp", "interwiki", "id")

    /** A page set: titles, page ids and revision ids, a `PageSelection`. */
    val query: SnapshotModule = action(
      "samplequery",
      param(0, "titles").copy(multi = true),
      param(1, "pageids", "integer").copy(multi = true),
      param(2, "revids", "integer").copy(multi = true)
    )

    /** A case that holds two shared sums, the second with more cases than the first; not in the
      * table, whose lines for it are [[twoTable]].
      */
    val two: SnapshotModule = action(
      "sampletwo",
      param(0, "title"),
      param(1, "pageid", "integer"),
      param(2, "titles").copy(multi = true),
      param(3, "pageids", "integer").copy(multi = true),
      param(4, "revids", "integer").copy(multi = true)
    )

    /** The table's lines of [[two]]. */
    val twoTable: String = Vector(
      "sampletwo\ttarget\tcase\tBoth PageRef(title,pageid) PageSelection(titles,pageids,revids)\t-",
      "sampletwo\ttarget\tgroup\town title,pageid,titles,pageids,revids\t-"
    ).mkString("", "\n", "\n")

    /** The users a list keeps or leaves out, a `UserFilter`. */
    val users: SnapshotModule = action(
      "sampleusers",
      param(0, "user", "user").copy(subtypes = UserSubtypes),
      param(1, "excludeuser", "user").copy(subtypes = UserSubtypes)
    )

    /** A `diffto`: one string member of a shared sum of a fixed value or an id. */
    val revisions: SnapshotModule = action("samplerevisions", param(0, "diffto"))

    val groups: Map[String, Vector[RecordedGroup]] = Map(
      "sampleblock" -> Vector(
        RecordedGroup(GroupCheck.Only, Vector("id", "user", "userid"), None),
        RecordedGroup(GroupCheck.Max, Vector("newblock", "reblock"), None),
        RecordedGroup(GroupCheck.Conflict, Vector("newblock", "reblock"), Some("id"))
      ),
      "samplecompare" -> Vector(
        RecordedGroup(GroupCheck.Max, Vector("fromslots", "fromtext"), None),
        RecordedGroup(
          GroupCheck.Least,
          Vector("fromid", "fromrev", "fromslots", "fromtext", "fromtitle"),
          None
        )
      ),
      "samplenotify" -> Vector(
        RecordedGroup(GroupCheck.Max, Vector("entirewatchlist", "pageid", "title"), None)
      ),
      "sampleold" -> Vector(RecordedGroup(GroupCheck.Only, Vector("oldid", "oldtitle"), None)),
      "samplepage" -> Vector(RecordedGroup(GroupCheck.Only, Vector("pageid", "title"), None)),
      "samplequery" -> Vector(
        RecordedGroup(GroupCheck.Max, Vector("pageids", "revids", "titles"), None)
      ),
      "sampleusers" -> Vector(RecordedGroup(GroupCheck.Max, Vector("excludeuser", "user"), None)),
      "sampletwo" -> Vector(
        RecordedGroup(GroupCheck.Max, Vector("pageid", "title"), None),
        RecordedGroup(GroupCheck.Max, Vector("pageids", "revids", "titles"), None)
      )
    )

    /** The table's lines of the sample, as `sum-params.tsv` holds them. */
    val table: String = Vector(
      "sampleblock\ttarget\tcase\tAgain user reblock!\t-",
      "sampleblock\ttarget\tcase\tAnew user newblock!\t-",
      "sampleblock\ttarget\tcase\tById id\tThe block's id, as list=blocks gives it.",
      "sampleblock\ttarget\tcase\tUser user\t-",
      "sampleblock\ttarget\tgroup\town id,user,userid,reblock,newblock\t-",
      "samplecompare\t-\tleft-out\tmax fromslots,fromtext\tagainst a deprecated parameter",
      "samplecompare\tfrom\tgroup\tCompareSide fromtitle,fromid,fromrev max\tthe server takes the first",
      "samplecompare\tto\tgroup\tCompareSide totitle,toid,torev,torelative max\tthe server takes the first",
      "sampledelete\titems\tcase\tArchived type=archive ids:Instant/yyyyMMddHHmmss target\t-",
      "sampledelete\titems\tcase\tLogging type=logging ids:LogId\t-",
      "sampledelete\titems\tcase\tRevisions type=revision ids:RevisionId target?\t-",
      "sampledelete\titems\tgroup\town type,ids,target only\tsent together",
      "samplelanguage\tpage\tgroup\tPageRef title,pageid\t-",
      "samplelanguage\tpage\tphp\tonly title,pageid ApiSample.php:7\tthe probe stops before",
      "samplenotify\tpages\tcase\tAll entirewatchlist!\t-",
      "samplenotify\tpages\tcase\tOne PageRef(title,pageid)\t-",
      "samplenotify\tpages\tgroup\town entirewatchlist,title,pageid\t-",
      "sampleold\tpage\tgroup\tPageRef oldtitle,oldid\t-",
      "samplepage\tpage\tgroup\tPageRef title,pageid\t-",
      "samplequery\tpages\tgroup\tPageSelection titles,pageids,revids\t-",
      "samplerevisions\tdiffto\tgroup\tDiffTo diffto max\tone parameter",
      "sampleusers\tusers\tgroup\tUserFilter user,excludeuser\t-"
    ).mkString("", "\n", "\n")

    val modules: Vector[SnapshotModule] =
      Vector(block, compare, delete, language, notification, old, page, query, revisions, users)

    /** The model of `snapshot` with its recorded groups. */
    def model(snapshot: SnapshotModule): ApiModule =
      ApiModel
        .module(snapshot, OpenEnums.parse(""), ids, titles, None)
        .copy(groups =
          Some(
            ModuleGroups(snapshot.path, groups.getOrElse(snapshot.path, Vector.empty), Vector.empty)
          )
        )

  /** Every run of whitespace as one space. */
  def flat(text: String): String = text.replaceAll("\\s+", " ")

  /** The reviewed text of one generated file of the golden set. */
  def golden(name: String): String = resource(s"/golden/expected/$name.scala.txt")

  /** The reviewed text of one module file of the golden set read without its help: the text the
    * generator wrote before it read help.
    */
  def goldenWithoutHelp(name: String): String =
    resource(s"/golden/expected-without-help/$name.scala.txt")

  /** Every comment of a Scala source closes once and holds no comment opener or terminator: the
    * problems, empty when there are none. String literals and line comments are skipped.
    */
  def commentProblems(source: String): Vector[String] =
    def at(i: Int, token: String) = source.startsWith(token, i)
    @tailrec def stringEnd(i: Int): Int =
      if i >= source.length || source.charAt(i) == '"' then i + 1
      else stringEnd(i + (if source.charAt(i) == '\\' then 2 else 1))
    @tailrec def scan(i: Int, opened: Option[Int], problems: Vector[String]): Vector[String] =
      if i >= source.length then problems ++ opened.map(o => s"the comment at $o is not closed")
      else
        opened match
          case Some(_) if at(i, "*/") => scan(i + 2, None, problems)
          case Some(o) if at(i, "/*") =>
            scan(i + 2, opened, problems :+ s"a comment opener inside the comment at $o")
          case Some(_)             => scan(i + 1, opened, problems)
          case None if at(i, "/*") => scan(i + 2, Some(i), problems)
          case None if at(i, "*/") =>
            scan(i + 2, None, problems :+ s"a comment terminator outside a comment at $i")
          case None if at(i, "//") =>
            val end = source.indexOf('\n', i)
            scan(if end < 0 then source.length else end, None, problems)
          case None if source.charAt(i) == '"' => scan(stringEnd(i + 1), None, problems)
          case None                            => scan(i + 1, None, problems)
    scan(0, None, Vector.empty)

  def resource(name: String): String =
    val found = Option(getClass.getResourceAsStream(name))
    require(found.isDefined, s"resource $name is missing")
    val stream = found.get
    try new String(stream.readAllBytes(), StandardCharsets.UTF_8)
    finally stream.close()
