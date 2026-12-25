package ua.org.wikimedia.mediawiki4s.title

/** A page's title as a wiki writes it, with its namespace's prefix (MediaWiki's
  * `Title::getPrefixedText()`): `Main Page`, `File:Example.jpg`, `Категорія:Приклад`. An underscore
  * and a space are the same character to the wiki, so the title is held with every underscore a
  * space, the form the API answers with; nothing else is folded, and the prefix is kept as given (a
  * localised or aliased prefix is not rewritten: [[TitleCodec]] knows the wiki's names).
  *
  * An opaque type over `String`: the compiler tells it from any other text. It compares with a
  * title of its family only ([[FileTitle]] and [[CategoryTitle]] are titles too).
  */
opaque type PageTitle = String

object PageTitle:

  /** `title` with every underscore a space. */
  def apply(title: String): PageTitle = Titles.spaced(title)

  /** The text, so that a pattern can match a title: `case PageTitle("Example page") =>`. The
    * pattern's literal is compared as written, not read as a title: write it with spaces, as the
    * title holds it (`case PageTitle("Example_page")` never matches).
    */
  def unapply(title: PageTitle): Some[String] = Some(title)

  extension (title: PageTitle)
    def value: String = title

    /** This title as a file's, with the canonical prefix `File:` in place of the text up to its
      * first colon; `None` unless `namespace` is [[Namespace.File]] (the namespace the wiki gave
      * the page, which the text alone does not tell: `Star Wars: X` is in the main namespace).
      */
    def asFile(namespace: Namespace): Option[FileTitle] =
      Option.when(namespace == Namespace.File)(File(Titles.afterPrefix(title)))

    /** This title as a category's, as [[asFile]] does for [[Namespace.Category]]. */
    def asCategory(namespace: Namespace): Option[CategoryTitle] =
      Option.when(namespace == Namespace.Category)(Category(Titles.afterPrefix(title)))

  given Ordering[PageTitle] = Ordering.String

  /** A title compares with a title (of any of the three kinds); without this, `==` with a plain
    * text would compile.
    */
  given CanEqual[PageTitle, PageTitle] = CanEqual.derived

/** A file page's title, always with the canonical prefix `File:` (MediaWiki's `NS_FILE`), so two
  * spellings of one file's title are equal whatever prefix the wiki wrote. Built by [[File]],
  * [[FileName.title]] or [[PageTitle.asFile]].
  */
opaque type FileTitle <: PageTitle = String

object FileTitle:

  /** `text`, already canonical, as a file's title. */
  private[title] def held(text: String): FileTitle = text

  extension (title: FileTitle)
    def value: String = title

    /** The file's name, the title without `File:` (MediaWiki's `File::getName()`). */
    def name: FileName = FileName(title.substring(Titles.FilePrefix.length))

  given Ordering[FileTitle] = Ordering.String

/** A category page's title, always with the canonical prefix `Category:` (MediaWiki's
  * `NS_CATEGORY`). Built by [[Category]], [[CategoryName.title]] or [[PageTitle.asCategory]].
  */
opaque type CategoryTitle <: PageTitle = String

object CategoryTitle:

  /** `text`, already canonical, as a category's title. */
  private[title] def held(text: String): CategoryTitle = text

  extension (title: CategoryTitle)
    def value: String = title

    /** The category's name, the title without `Category:` (MediaWiki's `Category::getName()`). */
    def name: CategoryName = CategoryName(title.substring(Titles.CategoryPrefix.length))

  given Ordering[CategoryTitle] = Ordering.String

/** A file's title from its name: `File("Example.jpg")` is `File:Example.jpg`. */
object File:

  /** `File:` and `name`, every underscore a space. */
  def apply(name: String): FileTitle = FileTitle.held(Titles.FilePrefix + Titles.spaced(name))

/** A category's title from its name: `Category("Example files")` is `Category:Example files`. */
object Category:

  /** `Category:` and `name`, every underscore a space. */
  def apply(name: String): CategoryTitle =
    CategoryTitle.held(Titles.CategoryPrefix + Titles.spaced(name))

/** A file's name, its title without the namespace (MediaWiki's `File::getName()`, an upload's
  * `filename`, `img_name` of the dumps), every underscore a space.
  */
opaque type FileName = String

object FileName:

  /** `name` with every underscore a space. */
  def apply(name: String): FileName = Titles.spaced(name)

  extension (name: FileName)
    def value: String = name

    /** The file's title, `File:` and the name. */
    def title: FileTitle = File(name)

  given Ordering[FileName] = Ordering.String

  /** A file name compares with a file name only. */
  given CanEqual[FileName, FileName] = CanEqual.derived

/** A category's name, its title without the namespace (MediaWiki's `Category::getName()`,
  * `cat_title` of the dumps), every underscore a space.
  */
opaque type CategoryName = String

object CategoryName:

  /** `name` with every underscore a space. */
  def apply(name: String): CategoryName = Titles.spaced(name)

  extension (name: CategoryName)
    def value: String = name

    /** The category's title, `Category:` and the name. */
    def title: CategoryTitle = Category(name)

  given Ordering[CategoryName] = Ordering.String

  /** A category name compares with a category name only. */
  given CanEqual[CategoryName, CategoryName] = CanEqual.derived

/** A title's text without its namespace, in a namespace given beside it (MediaWiki's
  * `Title::getText()`, `page_title` of the dumps, `apfrom` of a list in one namespace), every
  * underscore a space. With the namespace, [[TitleCodec.title]] makes it a [[PageTitle]].
  */
opaque type TitleText = String

object TitleText:

  /** `text` with every underscore a space. */
  def apply(text: String): TitleText = Titles.spaced(text)

  extension (text: TitleText)
    def value: String = text

    /** The title of the page of `text` in the main namespace, which writes no prefix: the same for
      * every wiki, so no [[TitleCodec]] is needed.
      */
    def inMain: PageTitle = PageTitle(text)

  given Ordering[TitleText] = Ordering.String

  /** A title's text compares with a title's text only. */
  given CanEqual[TitleText, TitleText] = CanEqual.derived

/** What the title types share. */
private[title] object Titles:

  /** The canonical prefixes, as MediaWiki's `NamespaceInfo::$canonicalNames` has them. */
  val FilePrefix: String = "File:"
  val CategoryPrefix: String = "Category:"

  def spaced(text: String): String = text.replace('_', ' ')

  /** The text after the first colon, the whole text when there is none. */
  def afterPrefix(title: String): String = title.substring(title.indexOf(':') + 1)
