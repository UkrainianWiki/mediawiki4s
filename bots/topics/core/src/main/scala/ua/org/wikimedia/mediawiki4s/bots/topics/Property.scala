package ua.org.wikimedia.mediawiki4s.bots.topics

/** A Wikidata property's id, by its number (`P31` is 31), which starts at 1. An opaque type over
  * `Int`, which compares with a property only: `==` with an item id or a plain number does not
  * compile.
  */
opaque type Property = Int

object Property:

  private val Letter = "P"

  /** P31. */
  val InstanceOf: Property = 31

  /** P279. */
  val SubclassOf: Property = 279

  /** P301, a category's main topic. */
  val MainTopic: Property = 301

  /** P361. */
  val PartOf: Property = 361

  /** P425. */
  val FieldOfOccupation: Property = 425

  /** P971, the topics a category combines. */
  val CombinesTopics: Property = 971

  /** P4224, what a category contains. */
  val Contains: Property = 4224

  /** P1269. */
  val FacetOf: Property = 1269

  /** P366, what a thing is used for. */
  val HasUse: Property = 366

  /** P2579, the field that studies a thing. */
  val StudiedBy: Property = 2579

  /** P106. */
  val Occupation: Property = 106

  /** P101. */
  val FieldOfWork: Property = 101

  /** P136. */
  val Genre: Property = 136

  /** P921, what a work is about. */
  val MainSubject: Property = 921

  /** P641. */
  val Sport: Property = 641

  /** What is always there for the rules. */
  val Rules: Set[Property] =
    Set(InstanceOf, SubclassOf, MainTopic, FieldOfOccupation, CombinesTopics, Contains)

  /** What judging articles by their statements ([[measure.Typed]]) asks about beside [[Rules]]. */
  val Judging: Set[Property] =
    Set(PartOf, FacetOf, StudiedBy, Occupation, FieldOfWork, Genre, MainSubject, Sport)

  /** What a rule may use: beside [[Rules]] what is had of every item when articles are to be
    * judged, else only when a rule names it, and then of the wiki's pages and of the topics of its
    * categories.
    */
  val InRules: Set[Property] = Rules + PartOf

  /** The property `text` names: `P` and a number without a leading zero that fits an `Int`; `None`
    * for anything else, another kind of entity (`Q42`) included.
    */
  def parse(text: String): Option[Property] =
    val digits = text.stripPrefix(Letter)
    val number =
      text.startsWith(Letter) && !digits.startsWith("0") && digits.forall(c => c >= '0' && c <= '9')
    if number then digits.toIntOption else None

  extension (property: Property)
    /** The id as Wikidata writes it: `P31`. */
    def text: String = s"$Letter${property.toString}"

  given Ordering[Property] = Ordering.Int

  /** A property compares with a property. */
  given CanEqual[Property, Property] = CanEqual.derived
