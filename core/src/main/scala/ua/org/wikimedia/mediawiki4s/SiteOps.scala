package ua.org.wikimedia.mediawiki4s

import ua.org.wikimedia.mediawiki4s.api.ApiCall
import ua.org.wikimedia.mediawiki4s.api.Cell
import ua.org.wikimedia.mediawiki4s.modules.ModuleMeta
import ua.org.wikimedia.mediawiki4s.modules.ModuleUnavailable
import ua.org.wikimedia.mediawiki4s.modules.ParamInfo
import ua.org.wikimedia.mediawiki4s.title.SiteInfo
import ua.org.wikimedia.mediawiki4s.title.TitleCodec

/** What a wiki says about itself, fetched with `meta=siteinfo` on first use and kept for the life
  * of the `Wiki`. A failed fetch keeps nothing, so the next call fetches again; two first calls
  * running at once may both fetch, and the later one is kept.
  */
final class SiteOps[F[_]] private[mediawiki4s] (wiki: Wiki[F]):

  // Lazy, as `known`: the `Wiki` is still being built when it makes its `SiteOps`.
  private lazy val cell: Cell[F, Option[(SiteInfo, TitleCodec)]] = wiki.runtime.unsafeCell(None)

  def info: F[SiteInfo] = wiki.monad.map(loaded)(_._1)

  /** Title normalisation for this wiki, built from [[info]]. */
  def titleCodec: F[TitleCodec] = wiki.monad.map(loaded)(_._2)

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
            monad.flatMap(done) { _ =>
              monad.flatMap(wiki.call(ParamInfo(batch*))) { reply =>
                val have = reply.modules.map(_.path).toSet
                known.modify(m => (m ++ batch.map(p => p -> have(p)), ()))
              }
            }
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

  private def loaded: F[(SiteInfo, TitleCodec)] =
    val monad = wiki.monad
    monad.flatMap(monad.suspend(cell.get)) {
      case Some(site) => monad.unit(site)
      case None       =>
        val fetch = modules.SiteInfo()
        val call = ApiCall(fetch.request) { response =>
          val info = fetch.decode(response)
          (info, TitleCodec(info))
        }
        monad.flatMap(wiki.call(call))(site => cell.modify(_ => (Some(site), site)))
    }
