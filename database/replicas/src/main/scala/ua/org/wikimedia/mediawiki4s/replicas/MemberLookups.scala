package ua.org.wikimedia.mediawiki4s.replicas

import ua.org.wikimedia.mediawiki4s.title.{CategoryName, Namespace, Title, TitleText}

/** The lookups of the pages that link to a target in one of the links tables: a category's members
  * and the pages with a template. A table has one row for a page and a target, and a title is one
  * target, so no page comes twice.
  */
private[replicas] object MemberLookups:

  /** A links table: `target` and `from` are its columns of the target and of the page with the
    * link, `fromNamespace` that of this page's namespace, where the table has one, and `about` says
    * in an error what was asked.
    */
  private enum Links(
      val about: String,
      table: String,
      target: String,
      from: String,
      fromNamespace: Option[String]
  ):
    case OfCategories
        extends Links("the category's members", "categorylinks", "cl_target_id", "cl_from", None)
    case OfTemplates
        extends Links(
          "the pages with the template",
          "templatelinks",
          "tl_target_id",
          "tl_from",
          Some("tl_from_namespace")
        )

    /** The pages with a link to the title that the two places are for. */
    val select: Sql = Sql("SELECT ") ++ Sql.columns(Page.Columns) ++ Sql(
      s" FROM linktarget l JOIN $table c ON c.$target = l.lt_id" +
        s" JOIN page p ON p.page_id = c.$from WHERE "
    )

    /** The condition that the page is in `namespace`, by the links table's own column where it has
      * one. That column has an index with the target, so the server begins at the links from the
      * namespace. By the page's alone it began at every page of the namespace, with four times as
      * many reads for a widely used template of `ukwiki`. The links' column follows a move only
      * later, so the page's own is asked for too.
      */
    def within(namespace: Namespace): Sql =
      val columns = fromNamespace.map(column => s"c.$column") ++ Some("p.page_namespace")
      columns
        .map(column => Sql(s" AND $column = ") ++ Sql.value(namespace.value.toLong))
        .reduce(_ ++ _)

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
      namespace.fold(Sql(""))(links.within)
    Rows: step =>
      if target.interwiki.nonEmpty then 0L
      else
        wiki.links(_.rows(sql, links.about) { row =>
          step(Page.of(LookupRow(row, links.about, Page.Columns), 0))
        })
