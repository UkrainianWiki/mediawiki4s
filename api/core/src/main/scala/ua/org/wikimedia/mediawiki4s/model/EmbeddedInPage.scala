package ua.org.wikimedia.mediawiki4s.model

import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.modules.BindingSupport.{flagOf, rowReader}
import ua.org.wikimedia.mediawiki4s.query.DeclaredKey
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}
import upickle.default.Reader

import PageKeys.{NsKey, PageIdKey, TitleKey}

/** A page that embeds a template or file; `redirect` is set by the server only for a redirect. */
final case class EmbeddedInPage(
    pageid: PageId,
    ns: Namespace,
    title: PageTitle,
    redirect: Boolean = false
)

object EmbeddedInPage:
  /** The keys read, in the row. */
  private[mediawiki4s] val keys: Vector[DeclaredKey[?]] = PageKeys.keys

  given Reader[EmbeddedInPage] = rowReader(row =>
    EmbeddedInPage(
      PageIdKey.required(row),
      NsKey.required(row),
      TitleKey.required(row),
      redirect = flagOf(row, "redirect")
    )
  )
