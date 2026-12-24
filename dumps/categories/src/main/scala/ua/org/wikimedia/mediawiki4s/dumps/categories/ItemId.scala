package ua.org.wikimedia.mediawiki4s.dumps.categories

/** A Wikidata item's id, by its number (`Q42` is 42), which starts at 1. An opaque type over
  * `Long`: the compiler tells it from any other number (a page's id above all) and refuses one for
  * the other, while the program holds it as a plain `long`. It compares with an item id only: `==`
  * with a page id or a plain number does not compile.
  */
opaque type ItemId = Long

object ItemId:

  private val Letter = "Q"

  def apply(number: Long): ItemId = number

  extension (id: ItemId)
    def value: Long = id

    /** The id as Wikidata writes it: `Q42`. */
    def text: String = s"$Letter$id"

  /** The number, so that a pattern can match an id: `case ItemId(42L) =>`. */
  def unapply(id: ItemId): Some[Long] = Some(id)

  /** The item `text` names: `Q` and a number without a leading zero that fits a `Long`; `None` for
    * anything else, another kind of entity (`P31`, `L1`) included.
    */
  def parse(text: String): Option[ItemId] =
    val digits = text.stripPrefix(Letter)
    val number =
      text.startsWith(Letter) && !digits.startsWith("0") && digits.forall(c => c >= '0' && c <= '9')
    if number then digits.toLongOption else None

  given Ordering[ItemId] = Ordering.Long

  /** An item id compares with an item id; without this, `==` with another id would compile. */
  given CanEqual[ItemId, ItemId] = CanEqual.derived
