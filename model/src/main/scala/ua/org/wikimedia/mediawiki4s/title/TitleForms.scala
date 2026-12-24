package ua.org.wikimedia.mediawiki4s.title

/** The forms a page's title can be given in and sent as a page's title, each converted exactly: a
  * [[PageTitle]] (or a [[FileTitle]] or [[CategoryTitle]]) as it is, a [[FileName]] or a
  * [[CategoryName]] with its canonical prefix. A [[TitleText]] has none: without its namespace it
  * is no title. Contravariant, so one list may mix the kinds of [[PageTitle]].
  */
trait PageForm[-A]:

  /** `value` as a page's title. */
  def title(value: A): PageTitle

object PageForm:
  given PageForm[PageTitle] = title => title
  given PageForm[FileName] = _.title
  given PageForm[CategoryName] = _.title

/** The forms a file can be given in, each converted exactly to its name and to its title: a
  * [[FileName]] or a [[FileTitle]]. A plain [[PageTitle]] is not one: whether it names a file is
  * the wiki's to say ([[PageTitle.asFile]], [[TitleCodec.asFile]]).
  */
trait FileForm[-A]:

  /** `value` as the file's name, without `File:`. */
  def name(value: A): FileName

  /** `value` as the file's title, `File:` and the name. */
  def title(value: A): FileTitle

object FileForm:

  given FileForm[FileName] with
    def name(value: FileName): FileName = value
    def title(value: FileName): FileTitle = value.title

  given FileForm[FileTitle] with
    def name(value: FileTitle): FileName = value.name
    def title(value: FileTitle): FileTitle = value

/** The forms a category can be given in, as [[FileForm]] for files: a [[CategoryName]] or a
  * [[CategoryTitle]].
  */
trait CategoryForm[-A]:

  /** `value` as the category's name, without `Category:`. */
  def name(value: A): CategoryName

  /** `value` as the category's title, `Category:` and the name. */
  def title(value: A): CategoryTitle

object CategoryForm:

  given CategoryForm[CategoryName] with
    def name(value: CategoryName): CategoryName = value
    def title(value: CategoryName): CategoryTitle = value.title

  given CategoryForm[CategoryTitle] with
    def name(value: CategoryTitle): CategoryName = value.name
    def title(value: CategoryTitle): CategoryTitle = value
