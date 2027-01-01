package ua.org.wikimedia.mediawiki4s.wikitext

/** Finds the values that hold other calls of the same template since a tag in them is not closed.
  * Only such tags right in a value are asked, so that a call in many others is looked at once.
  */
private[wikitext] object SwallowedCallFaults:

  /** Those of `page`, where `tags` are its tags that took the end of another. */
  def in(page: Document, tags: TagFaults): Vector[Fault] =
    if tags.unclosed.isEmpty then Vector.empty
    else
      for
        call <- page.templates
        title <- call.title.toVector
        argument <- call.plain.arguments
        tag <- argument.value.nodes.collect:
          case tag: Node.Extension if tags.isUnclosed(tag) => tag
        swallowed = page.surroundings.callsOf(title, tag.span)
        if swallowed.nonEmpty
      yield Fault(FaultKind.SwallowedCalls, tags.opening(tag), swallowed)
