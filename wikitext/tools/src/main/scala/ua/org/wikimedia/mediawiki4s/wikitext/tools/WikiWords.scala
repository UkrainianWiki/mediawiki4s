package ua.org.wikimedia.mediawiki4s.wikitext.tools

import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*
import scala.util.Using

import ua.org.wikimedia.mediawiki4s.modules
import ua.org.wikimedia.mediawiki4s.title.MarkupWords

/** The words of the wikis that `parser-features/siteinfo` keeps. */
object WikiWords:

  /** Those of all wikis in `folder`. */
  def in(folder: Path): MarkupWords =
    val files = Using.resource(Files.list(folder))(_.iterator.asScala.toVector.sorted)
    joined(files.map(file => of(ujson.read(Files.readString(file)))))

  private def of(answer: ujson.Value): MarkupWords =
    modules.SiteInfo.readMarkupWords(ujson.Obj(answer("query").obj))

  /** The names of all `wikis`; the words of a name are those of the last wiki that has it. */
  def joined(wikis: Vector[MarkupWords]): MarkupWords =
    wikis.foldLeft(
      MarkupWords(Set.empty, Map.empty, Map.empty, Map.empty, Vector.empty, Set.empty)
    ): (all, one) =>
      MarkupWords(
        all.extensionTags ++ one.extensionTags,
        all.functions ++ one.functions,
        all.variables ++ one.variables,
        all.others ++ one.others,
        one.protocols,
        all.switches ++ one.switches
      )
