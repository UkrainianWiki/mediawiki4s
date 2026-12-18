package ua.org.wikimedia.mediawiki4s.oracle

import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.ParamValue

/** One typed read module as the oracle asks it, keyed by what a run seeded.
  *
  * @param path
  *   the module's path (`query+revisions`, `parse`)
  * @param rows
  *   where its rows sit in an answer (`query.pages[].revisions[]`, `query.recentchanges[]`): the
  *   arrays `Seeded.keep` filters and under which absences are recorded; None for an answer that is
  *   one row (`parse`, `siteinfo`)
  * @param propParameter
  *   the wire name of its prop parameter (`rvprop`); None for a fixed row
  * @param units
  *   one claim unit per selection of the binding, each the binding's own request for that one field
  *   keyed by the seeded targets, or one unit labelled `row` for a fixed row
  * @param baseline
  *   for a prop module, the same page set without the module; None otherwise
  * @param allValues
  *   for a selection, the request of the binding's whole selection with the prop parameter set to
  *   every value of `OracleModules.propValues`, its other parameters as the binding sends them; its
  *   answers are probe samples beside the units' own (a gated field's key read even when its own
  *   unit's answer lacks it). It leaves out `excludedValues`, and for [[Reader.Anonymous]]
  *   `restrictedValues` too. None for a fixed row
  * @param restrictedValues
  *   the prop values the server refuses outright to a reader who is not logged in (the whole
  *   request fails, `permissiondenied`), such as `patrolled` of `recentchanges`; values the module
  *   itself hides per row from a reader without a right are not among them
  * @param excludedValues
  *   the prop values left out of the AllValues request for every reader, because the server refuses
  *   them in a request of several pages, as the oracle's are (`inprop=preloadcontent` and
  *   `editintro`: `ApiQueryInfo.php:262-269`, `apierror-info-singlepagerevision`); no field of a
  *   binding needs one of them
  * @param identityValues
  *   the prop values that make a row tell its own seeded state (`ids` for a revision's `revid` or a
  *   log entry's `logid`; `loginfo` too for `recentchanges`, whose log rows carry `revid` 0 and
  *   their `logid` in `loginfo`, and whose title would give the page's state); a request that sends
  *   none of them gets a shadow, the same request with them added, whose rows label its own by
  *   position. Empty for a module whose rows always carry their title or name, and for a fixed row
  * @param propDefaults
  *   the prop parameter's default values as the snapshot records them, which the server sends for a
  *   request without the parameter (an example's); empty for a fixed row
  * @param targets
  *   the parameters that name the seeded pages, revisions or users, as an example gets them
  * @param exampleTarget
  *   the page an example that names one page gets: the title of the module's own state
  *   ([[Catalogue.FileTwoVersions]] for `imageinfo`, [[Catalogue.Linking]] for the modules whose
  *   rows it holds, [[Catalogue.OrdinaryPage]] for the others)
  * @param targetParams
  *   the example parameters the targets replace (`titles`, `pageids`, `revids`, `ucuser`, …); a
  *   list module's generator form names them with the prefix `g`
  * @param maps
  *   the objects of an answer whose keys are data, not names (`query.namespaces`, keyed by the
  *   namespace's id), written with "{}" for an enclosing map; every value of one is one path
  *   ([[KeyPath.generalise]]). Empty for most modules
  */
final case class OracleModule(
    path: String,
    rows: Option[KeyPath],
    propParameter: Option[String],
    units: Seeded => Vector[ClaimUnit],
    baseline: Seeded => Option[ApiRequest],
    allValues: (Seeded, Reader) => Option[ApiRequest],
    restrictedValues: Set[String],
    excludedValues: Set[String],
    identityValues: Set[String],
    propDefaults: Vector[String],
    targets: Seeded => Vector[(String, ParamValue)],
    targetParams: Set[String],
    exampleTarget: Seeded => String,
    maps: Set[KeyPath]
)
