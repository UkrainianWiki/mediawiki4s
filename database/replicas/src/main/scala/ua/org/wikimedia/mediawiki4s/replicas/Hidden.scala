package ua.org.wikimedia.mediawiki4s.replicas

import ua.org.wikimedia.mediawiki4s.record.Visibility

/** The hidden parts of a revision or a file's version, which MediaWiki keeps as the bits of one
  * number, `rev_deleted` or `fr_deleted` (`RevisionRecord::DELETED_TEXT` and the others).
  */
private[replicas] object Hidden:

  private val Content = 1L
  private val Comment = 2L
  private val User = 4L

  /** What the bits of `parts` say. */
  def of(parts: Long): Visibility =
    def has(bit: Long): Boolean = (parts & bit) != 0
    Visibility(
      contentHidden = has(Content),
      commentHidden = has(Comment),
      contributorHidden = has(User)
    )
