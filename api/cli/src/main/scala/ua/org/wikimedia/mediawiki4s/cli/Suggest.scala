package ua.org.wikimedia.mediawiki4s.cli

import java.util.Locale

/** Did-you-mean: the names closest to a word that was typed. */
object Suggest:

  /** The most suggestions given. */
  val Most: Int = 3

  private val MinDistance = 1
  private val CharsPerEdit = 4
  private val SwapSpan = 2 // the characters a transposition spans

  private final case class Candidate(name: String, distance: Int, prefix: Boolean)

  /** Candidates within Damerau–Levenshtein distance `max(1, word.length / 4)` of `word` (case
    * ignored) or that start with it, prefix matches and the closest first, then alphabetical, at
    * most [[Most]].
    */
  def nearest(word: String, candidates: Iterable[String]): Vector[String] =
    val typed = word.toLowerCase(Locale.ROOT)
    val limit = math.max(MinDistance, typed.length / CharsPerEdit)
    // A distance is at least the difference of the lengths, so most of many candidates need none.
    def near(lower: String): Boolean =
      math.abs(lower.length - typed.length) <= limit || lower.startsWith(typed)
    candidates.toVector.distinct
      .map(name => name -> name.toLowerCase(Locale.ROOT))
      .collect {
        case (name, lower) if near(lower) =>
          Candidate(name, distance(typed, lower), typed.nonEmpty && lower.startsWith(typed))
      }
      .filter(c => c.prefix || c.distance <= limit)
      .sortBy(c => (if c.prefix then 0 else c.distance, c.name))
      .take(Most)
      .map(_.name)

  /** The restricted Damerau–Levenshtein distance (insert, delete, substitute, swap neighbours). */
  def distance(a: String, b: String): Int =
    val rows = Array.ofDim[Int](a.length + 1, b.length + 1)
    for i <- 0 to a.length do rows(i)(0) = i
    for j <- 0 to b.length do rows(0)(j) = j
    for
      i <- 1 to a.length
      j <- 1 to b.length
    do
      val cost = if a(i - 1) == b(j - 1) then 0 else 1
      val base = math.min(
        math.min(rows(i - 1)(j) + 1, rows(i)(j - 1) + 1),
        rows(i - 1)(j - 1) + cost
      )
      val swapped =
        if i >= SwapSpan && j >= SwapSpan && a(i - 1) == b(j - SwapSpan) &&
          a(i - SwapSpan) == b(j - 1)
        then rows(i - SwapSpan)(j - SwapSpan) + 1
        else base
      rows(i)(j) = math.min(base, swapped)
    rows(a.length)(b.length)
