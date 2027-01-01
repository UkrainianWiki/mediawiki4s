package ua.org.wikimedia.mediawiki4s.modules

import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*
import scala.util.Using

import ua.org.wikimedia.mediawiki4s.model.PageKeys

/** What reflection does not tell [[IdKeyCheck]]: that a binding reads the keys of a model, or a key
  * of `PageKeys`, without declaring them. It goes by the text of the binding files and of the files
  * under `model`, comments left out: one that names a model with `keys` of another file also has
  * `{Model}.keys`, and one that names a key of `PageKeys` has `PageKeys.keys` or declares a key of
  * its path; a model that holds a `DeclaredKey` has `keys` with all of them. It does not see the
  * place a binding gives the keys (`_.at("links[]")`), a wildcard import, a key of any other object
  * (`Users.BlockIdKey`), or a helper's file.
  */
object DeclaredKeyUses:

  private val Main = "src/main/scala/ua/org/wikimedia/mediawiki4s"
  private val Package = """(?m)^package (\S+)""".r
  private val ObjectName = """(?m)^(?:[\w\[\]]+ )*object (\w+)""".r
  private val Comment = """(?s)/\*.*?\*/|//[^\n]*""".r

  /** The problems of the binding files of the folder `folder` of a project's main sources, and of
    * those under its `model`, if any.
    */
  def problems(project: String, folder: String): Vector[String] =
    val dir = BindingStyle.sourceDir(project, s"$Main/$folder")
    val core = modelsOf(BindingStyle.sourceDir("api/core", s"$Main/model"))
    val own = if project == "api/core" then core else modelsOf(dir.resolve("model"))
    val models = (core ++ own).flatMap(objectNames)
    val files = BindingStyle.bindingFiles(dir).map(Files.readString(_)) ++ own
    own.filter(objectNames(_).isEmpty).map(text => s"no object found in: $text") ++
      own.flatMap(objects).flatMap(IdKeyCheck.unlisted) ++
      files.flatMap(text =>
        undeclared(
          text,
          models,
          objects(text).flatMap(IdKeyCheck.publicKeys).map((_, key) => key.path).toSet
        )
      )

  /** What `text` names and does not declare: `models` are those with `keys`, `declared` the paths
    * of the keys that its objects declare.
    */
  def undeclared(text: String, models: Seq[String], declared: Set[String]): Vector[String] =
    val code = Comment.replaceAllIn(text, "")
    val own = objectNames(text)
    def names(word: String) = s"\\b$word\\b".r.findFirstIn(code).isDefined
    val read = models.distinct.filter(m => !own.contains(m) && names(m) && !names(s"$m.keys"))
    val shared = names("PageKeys") && !names("PageKeys.keys")
    val keys = IdKeyCheck.publicKeys(PageKeys).collect {
      case (key, held) if shared && key != "keys" && names(key) && !declared(held.path) => key
    }
    (read ++ keys).toVector.map(n => s"${own.mkString(", ")} reads $n and does not declare it")

  /** The files of a folder of models that hold a key, `PageKeys` left out: who reads it declares
    * it.
    */
  private def modelsOf(dir: Path): Vector[String] =
    if !Files.isDirectory(dir) then Vector.empty
    else
      Using
        .resource(Files.walk(dir))(_.iterator.asScala.filter(Files.isRegularFile(_)).toVector)
        .map(Files.readString(_))
        .filter(text => text.contains("DeclaredKey") && !objectNames(text).contains("PageKeys"))

  private def objectNames(text: String): Vector[String] =
    ObjectName.findAllMatchIn(text).map(_.group(1)).toVector

  private def objects(text: String): Vector[AnyRef] =
    val pkg = Package.findFirstMatchIn(text).fold("")(_.group(1))
    objectNames(text).map { name =>
      Class.forName(s"$pkg.$name$$").getField("MODULE$").get(null) // scalafix:ok DisableSyntax.null
    }
