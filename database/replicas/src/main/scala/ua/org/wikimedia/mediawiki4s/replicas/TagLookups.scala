package ua.org.wikimedia.mediawiki4s.replicas

import ua.org.wikimedia.mediawiki4s.id.RevisionId

/** The lookup of revisions' tags. */
private[replicas] object TagLookups:

  private val About = "the revisions' tags"
  private val Columns = Vector("ct_rev_id", "ctd_name")
  private val Select = Sql("SELECT ") ++ Sql.columns(Columns) ++
    Sql(" FROM change_tag t JOIN change_tag_def d ON d.ctd_id = t.ct_tag_id WHERE ")

  private final case class Tagged(revision: RevisionId, tag: String)

  def ofRevisions(wiki: WikiReplica, revisions: Seq[RevisionId]): Map[RevisionId, Set[String]] =
    wiki
      .listed(revisions, About, Columns)(part =>
        Vector(Select ++ Sql.in("t.ct_rev_id", part.map(_.value)))
      )(row => Tagged(RevisionId(row.long(0)), row.text(1)))
      .groupMapReduce(_.revision)(tagged => Set(tagged.tag))(_ ++ _)
