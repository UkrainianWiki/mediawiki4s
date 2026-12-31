package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.title.{PageForm, PageTitle}

/** The pages a module works on, as the page set's three parameters that exclude each other name
  * them: [[Titles]] sends `titles`, [[Ids]] `pageids` and [[Revisions]] `revids`; the other two are
  * not sent.
  *
  * A generator is not one of them: with one, these parameters are the generator's input
  * (`ApiPageSet::executeInternal`), so it stays a setter of its own.
  */
enum PageSelection:

  /** The pages of these titles. */
  case Titles(titles: Seq[PageTitle])

  /** The pages of these ids. */
  case Ids(ids: Seq[PageId])

  /** The revisions of these ids; most modules work on each one's page instead. */
  case Revisions(ids: Seq[RevisionId])

object PageSelection:

  /** The pages of these titles, in any of the forms of [[PageForm]]. */
  def titles[A](values: A*)(using form: PageForm[A]): Titles = Titles(values.map(form.title))

  /** A selection compares with a selection. */
  given CanEqual[PageSelection, PageSelection] = CanEqual.derived
