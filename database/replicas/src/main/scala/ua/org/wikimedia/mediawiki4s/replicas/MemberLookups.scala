package ua.org.wikimedia.mediawiki4s.replicas

import ua.org.wikimedia.mediawiki4s.title.{CategoryName, Namespace, Title, TitleText}

/** The lookups of the pages that link to a target in one of the links tables: a category's members
  * and the pages with a template. A table has one row for a page and a target, and a title is one
  * target, so no page comes twice.
  */
private[replicas] object MemberLookups:

  /** A links table: `target` and `from` are its columns of the target and of the page with the
    * link, and `about` says in an error what was asked.
    */
  private enum Links(val about: String, table: String, target: String, from: String):
    case OfCategories
        extends Links("the category's members", "categorylinks", "cl_target_id", "cl_from")
    case OfTemplates
        extends Links("the pages with the template", "templatelinks", "tl_target_id", "tl_from")

    /** The pages with a link to the title that the two places are for. */
    val select: Sql = Sql("SELECT ") ++ Sql.columns(Page.Columns) ++ Sql(
      s" FROM linktarget l JOIN $table c ON c.$target = l.lt_id" +
        s" JOIN page p ON p.page_id = c.$from WHERE "
    )

  def ofCategory(
      wiki: WikiReplica,
      category: CategoryName,
      namespace: Option[Namespace]
  ): Rows[Page] =
    linking(
      wiki,
      Links.OfCategories,
      Title(Namespace.Category, TitleText(category.value)),
      namespace
    )

  def withTemplate(wiki: WikiReplica, page: Title, namespace: Option[Namespace]): Rows[Page] =
    linking(wiki, Links.OfTemplates, page, namespace)

  /** The pages, of `namespace` if there is one, that link to `target`. */
  private def linking(
      wiki: WikiReplica,
      links: Links,
      target: Title,
      namespace: Option[Namespace]
  ): Rows[Page] =
    val sql = links.select ++
      Sql("l.lt_namespace = ") ++ Sql.value(target.ns.value.toLong) ++
      Sql(" AND l.lt_title = ") ++ Sql.value(Sql.title(target.text)) ++
      namespace.fold(Sql(""))(ns => Sql(" AND p.page_namespace = ") ++ Sql.value(ns.value.toLong))
    Rows: step =>
      if target.interwiki.nonEmpty then 0L
      else
        wiki.links(_.rows(sql, links.about) { row =>
          step(Page.of(LookupRow(row, links.about, Page.Columns), 0))
        })
