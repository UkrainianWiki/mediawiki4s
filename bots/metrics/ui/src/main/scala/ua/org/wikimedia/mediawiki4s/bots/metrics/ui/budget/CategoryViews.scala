package ua.org.wikimedia.mediawiki4s.bots.metrics.ui.budget

import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.Category
import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.spending.{
  CategorySum,
  CategoryTotals,
  SpendingFiles
}
import ua.org.wikimedia.mediawiki4s.bots.metrics.report.Labels
import upickle.default.ReadWriter

import BudgetJson.given

/** A category of the project's list, with how many `payments` a person put in it. */
final case class CategoryView(key: String, name: String, payments: Int) derives ReadWriter

/** A `key` that so many `payments` have and the list lacks. */
final case class UnknownCategoryView(key: String, payments: Int) derives ReadWriter

final case class OfferedCategoryView(key: String, name: String) derives ReadWriter

/** The list that a project without its own is offered in a `language`. */
final case class OfferedCategoriesView(language: String, categories: Vector[OfferedCategoryView])
    derives ReadWriter

/** The project's categories of payments. The `version` is that of their file, empty without one,
  * which a change of them gives back. `offered` are the lists of which one can be the project's,
  * the same keys in each language, and none once there is a file. `payments` count those of all
  * years and tables, also a choice whose payment is gone.
  */
final case class CategoriesView(
    version: String,
    all: Vector[CategoryView],
    unknown: Vector[UnknownCategoryView],
    offered: Vector[OfferedCategoriesView]
) derives ReadWriter

object CategoriesView:

  private[ui] def of(version: String, files: SpendingFiles): CategoriesView =
    val used = files.paymentsByCategory
    val listed = files.categories.getOrElse(Vector.empty)
    val keys = listed.map(_.key).toSet
    CategoriesView(
      version,
      listed.map(of => CategoryView(of.key.value, of.name, used.getOrElse(of.key, 0))),
      used.toVector
        .filterNot((key, _) => keys(key))
        .map((key, payments) => UnknownCategoryView(key.value, payments))
        .sortBy(_.key),
      if files.categories.isDefined then Vector.empty
      else
        Labels.Languages.map(language =>
          OfferedCategoriesView(
            language,
            offeredIn(language).map(of => OfferedCategoryView(of.key.value, of.name))
          )
        )
    )

  /** The list offered in a `language`, empty for one without texts. */
  private[ui] def offeredIn(language: String): Vector[Category] =
    Labels.of(language).fold(_ => Vector.empty, Category.offered)

/** What was spent of a `category` by its key, `None` for the payments without one. */
final case class CategorySumView(category: Option[String], amount: BigDecimal) derives ReadWriter

object CategorySumView:

  /** In cents, so that they make exactly the whole as [[SpentView]] shows it: what the cents of the
    * others leave is in the largest.
    */
  private[ui] def of(sums: Vector[CategorySum]): Vector[CategorySumView] =
    val shown = sums.map(of => CategorySumView(of.category.map(_.value), inCents(of.sum)))
    val left = inCents(sums.map(_.sum).sum) - shown.map(_.amount).sum
    if left.signum == 0 then shown
    else
      val largest = shown.indices.maxBy(at => shown(at).amount.abs)
      shown.updated(largest, shown(largest).copy(amount = shown(largest).amount + left))

/** What was spent of all `funds` of a `currency` in the year, by category; `atLeast` as what was
  * spent of one of them.
  */
final case class CategoryTotalsView(
    currency: String,
    funds: Vector[String],
    sums: Vector[CategorySumView],
    atLeast: Boolean
) derives ReadWriter

object CategoryTotalsView:
  private[ui] def of(totals: CategoryTotals): CategoryTotalsView = CategoryTotalsView(
    totals.currency,
    totals.funds,
    CategorySumView.of(totals.sums),
    totals.isAtLeast
  )
