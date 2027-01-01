package ua.org.wikimedia.mediawiki4s.wikitext

import TagMarks.{CommentEnd, CommentStart}

/** Finds the comments that nothing ends. */
private[wikitext] object CommentFaults:

  /** Those of `comments`, the spans of nodes of `source`, which may have blanks at both ends. */
  def in(source: String, comments: Vector[Span]): Vector[Fault] =
    for
      comment <- comments
      start = source.indexOf(CommentStart, comment.start)
      inside = start + CommentStart.length
      if source.indexOf(CommentEnd, inside, comment.end) < 0
    yield Fault(FaultKind.UnclosedComment, Span(start, inside), Vector.empty)
