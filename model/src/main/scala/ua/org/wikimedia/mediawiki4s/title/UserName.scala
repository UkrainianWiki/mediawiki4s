package ua.org.wikimedia.mediawiki4s.title

/** User names as the API and the wiki text spell them: an underscore and a space are the same
  * character. No other folding is done: the first letter's case and the rest are the wiki's
  * business, and two names that differ there are different accounts to this comparison.
  */
object UserName:

  /** `name` with every underscore a space, the form the API answers with. */
  def canonical(name: String): String = name.replace('_', ' ')

  /** Whether `a` and `b` name the same account, underscores read as spaces. */
  def same(a: String, b: String): Boolean = canonical(a) == canonical(b)
