package ua.org.wikimedia.mediawiki4s.oracle

object ValueDiff:

  /** The pairs of leaf values that differ, walking Products (named tuples, case classes), Options,
    * Maps and Iterables in step. Collections of different sizes (or Products of different kinds)
    * are not walked: the change is then one pair, the two whole values.
    */
  def changes(before: Any, after: Any): Vector[(Any, Any)] = (before, after) match
    case (Some(b), Some(a))           => changes(b, a)
    case (b: Option[?], a: Option[?]) => leaf(b, a)
    case (b: Map[?, ?], a: Map[?, ?]) =>
      mapChanges(b.asInstanceOf[Map[Any, Any]], a.asInstanceOf[Map[Any, Any]])
    case (b: Iterable[?], a: Iterable[?]) =>
      if b.sizeIs == a.size then pairs(b.iterator, a.iterator) else leaf(b, a)
    case (b: Product, a: Product) =>
      if b.productPrefix == a.productPrefix && b.productArity == a.productArity then
        pairs(b.productIterator, a.productIterator)
      else leaf(b, a)
    case _ => leaf(before, after)

  /** None, false, "", or an empty collection or map. */
  def isNone(value: Any): Boolean = value match
    case None               => true
    case false              => true
    case text: String       => text.isEmpty
    case items: Iterable[?] => items.isEmpty
    case _                  => false

  private def mapChanges(before: Map[Any, Any], after: Map[Any, Any]): Vector[(Any, Any)] =
    (before.keySet ++ after.keySet).toVector.flatMap(key =>
      changes(before.get(key), after.get(key))
    )

  private def pairs(before: Iterator[Any], after: Iterator[Any]): Vector[(Any, Any)] =
    before.zip(after).toVector.flatMap { case (b, a) => changes(b, a) }

  private def leaf(before: Any, after: Any): Vector[(Any, Any)] =
    if before == after then Vector.empty else Vector((before, after))
