package ua.org.wikimedia.mediawiki4s

import sttp.monad.MonadError
import sttp.monad.syntax.*
import ua.org.wikimedia.mediawiki4s.api.{ApiCall, Cell}
import ua.org.wikimedia.mediawiki4s.modules.{ModuleMeta, ModuleUnavailable, ParamInfo}
import ua.org.wikimedia.mediawiki4s.title.*
import ua.org.wikimedia.mediawiki4s.user.TemporaryNames

/** What a wiki says about itself, fetched with `meta=siteinfo` on first use and kept for the life
  * of the `Wiki`. A failed fetch keeps nothing, so the next call fetches again; two first calls
  * running at once may both fetch, and the later one is kept.
  */
final class SiteOps[F[_]] private[mediawiki4s] (wiki: Wiki[F]):

  // Lazy, as `known`: the `Wiki` is still being built when it makes its `SiteOps`.
  private lazy val cell: Cell[F, Option[Loaded]] = wiki.runtime.unsafeCell(None)

  private given MonadError[F] = wiki.monad

  def info: F[SiteInfo] = wiki.monad.map(loaded)(_.info)

  /** Title normalisation for this wiki, built from [[info]]. */
  def titleCodec: F[TitleCodec] = wiki.monad.map(loaded)(_.codec)

  private lazy val temporary: Cell[F, Option[TemporaryNames]] = wiki.runtime.unsafeCell(None)

  /** How this wiki names its temporary accounts, asked by itself on first use and kept as [[info]]
    * is; `TemporaryNames.None` for a wiki that has none or is older than MediaWiki 1.41.
    */
  def temporaryNames: F[TemporaryNames] =
    keptIn(temporary, modules.SiteInfo.temporaryNames())

  private lazy val markup: Cell[F, Option[MarkupWords]] = wiki.runtime.unsafeCell(None)

  /** The words of this wiki's markup, asked by themselves on first use and kept as [[info]] is. */
  def markupWords: F[MarkupWords] = keptIn(markup, modules.SiteInfo.markupWords())

  private lazy val links: Cell[F, Option[LinkRules]] = wiki.runtime.unsafeCell(None)

  /** What this wiki decides about links, asked by itself on first use and kept as [[info]] is. */
  def linkRules: F[LinkRules] = keptIn(links, modules.SiteInfo.linkRules())

  private lazy val files: Cell[F, Option[FileRules]] = wiki.runtime.unsafeCell(None)

  /** Where this wiki has its files and in which sizes it shows them, asked by itself on first use
    * and kept as [[info]] is.
    */
  def fileRules: F[FileRules] = keptIn(files, modules.FileRepoInfo.rules())

  private lazy val special: Cell[F, Option[SpecialPages]] = wiki.runtime.unsafeCell(None)

  /** What this wiki calls its special pages, asked by itself on first use and kept as [[info]] is.
    */
  def specialPages: F[SpecialPages] = keptIn(special, modules.SiteInfo.specialPages())

  /** What this wiki counts: its articles, edits, accounts. It changes all the time, so it is asked
    * for at each call and not kept.
    */
  def numbers: F[SiteInfo.Numbers] = wiki.call(modules.SiteInfo.numbers())

  /** What `cell` holds, else the answer of `call`, kept there. */
  private def keptIn[A](cell: Cell[F, Option[A]], call: => ApiCall[A]): F[A] =
    val monad = wiki.monad
    monad.flatMap(monad.suspend(cell.get)) {
      case Some(value) => monad.unit(value)
      case None        =>
        for
          value <- wiki.call(call)
          kept <- cell.modify(_ => (Some(value), value))
        yield kept
    }

  private lazy val known: Cell[F, Map[String, Boolean]] = wiki.runtime.unsafeCell(Map.empty)

  /** The modules of `modules` that the wiki lacks, in input order. The answers of `paraminfo` are
    * kept for the life of the `Wiki`; paths without an answer are asked together, at most the
    * multi-value limit to a request. A failed request keeps nothing of its own batch. Two callers
    * asking at once may both ask `paraminfo`; each adds its answers to the shared map in one atomic
    * step, so neither loses the other's answers.
    */
  def missingModules(modules: Seq[ModuleMeta]): F[Vector[ModuleMeta]] =
    val monad = wiki.monad
    val paths = modules.map(_.path).distinct
    def unanswered(answers: Map[String, Boolean]) = paths.filterNot(answers.contains)
    val asked = monad.flatMap(monad.suspend(known.get)) { answers =>
      val todo = unanswered(answers)
      if todo.isEmpty then monad.unit(())
      else
        monad.flatMap(monad.suspend(wiki.multiValueLimit)) { limit =>
          todo.grouped(math.max(limit, 1)).foldLeft(monad.unit(())) { (done, batch) =>
            for
              _ <- done
              reply <- wiki.call(ParamInfo(batch*))
              have = reply.modules.map(_.path).toSet
              _ <- known.modify(m => (m ++ batch.map(p => p -> have(p)), ()))
            yield ()
          }
        }
    }
    monad.flatMap(asked) { _ =>
      monad.map(known.get)(answers =>
        modules.toVector.filterNot(m => answers.get(m.path).contains(true))
      )
    }

  /** Fails inside `F` with `ModuleUnavailable` for the first of `modules` the wiki lacks. */
  def require(modules: ModuleMeta*): F[Unit] =
    val monad = wiki.monad
    monad.flatMap(missingModules(modules)) { missing =>
      missing.headOption.fold(monad.unit(()))(m => monad.error(ModuleUnavailable(m.path)))
    }

  private def loaded: F[Loaded] =
    val monad = wiki.monad
    monad.flatMap(monad.suspend(cell.get)) {
      case Some(site) => monad.unit(site)
      case None       =>
        val fetch = modules.SiteInfo()
        val call = ApiCall(fetch.request) { response =>
          val info = fetch.decode(response)
          Loaded(info, TitleCodec(info))
        }
        for
          site <- wiki.call(call)
          kept <- cell.modify(_ => (Some(site), site))
        yield kept
    }

  /** The site information and the title codec built from it, kept together. */
  private final case class Loaded(info: SiteInfo, codec: TitleCodec)
