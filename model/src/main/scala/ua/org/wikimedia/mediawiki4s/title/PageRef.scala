package ua.org.wikimedia.mediawiki4s.title

import ua.org.wikimedia.mediawiki4s.id.PageId

/** A page named by its title or by its id, as a pair of parameters that exclude each other names it
  * (`title` or `pageid`, `from` or `fromid`, `cmtitle` or `cmpageid`). [[Title]] sends the title,
  * [[Id]] the id; the other parameter of the pair is not sent.
  *
  * `T` is the kind of title the pair takes: a [[CategoryTitle]] where only a category is named
  * (`categorymembers`), a [[FileTitle]] where only a file is (`imageusage`), else a [[PageTitle]].
  * An id fits any of them. The title is converted when the reference is built ([[page]], [[file]],
  * [[category]]), so a setter that takes one needs no evidence of its form.
  */
enum PageRef[+T <: PageTitle]:

  /** The page named by its title. */
  case Title(title: T)

  /** The page named by its id. */
  case Id(id: PageId) extends PageRef[Nothing]

object PageRef:

  /** A page named by its title, in any of the forms of [[PageForm]]. */
  def page[A](value: A)(using form: PageForm[A]): PageRef[PageTitle] = Title(form.title(value))

  /** A file named by its title, in any of the forms of [[FileForm]]. */
  def file[A](value: A)(using form: FileForm[A]): PageRef[FileTitle] = Title(form.title(value))

  /** A category named by its title, in any of the forms of [[CategoryForm]]. */
  def category[A](value: A)(using form: CategoryForm[A]): PageRef[CategoryTitle] =
    Title(form.title(value))

  /** A reference compares with a reference, of any kind of title. */
  given [A <: PageTitle, B <: PageTitle]: CanEqual[PageRef[A], PageRef[B]] = CanEqual.derived
