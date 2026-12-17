package ua.org.wikimedia.mediawiki4s.apidocs

import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.ParamValue

/** What `Snippet` and `Explain` read alike from a request's parameters. */
private[apidocs] object RequestParams:

  /** Each name once, at its first place, with its last value (as `ApiRequest.param` sets it). */
  def lastValues(params: Vector[(String, ParamValue)]): Vector[(String, ParamValue)] =
    val last = params.toMap
    params.map((name, _) => name).distinct.map(name => name -> last(name))

  /** Whether a parameter's value is a secret: its name as sent is one `ApiRequest` redacts
    * (`ApiRequest.isSecret`), or the docs mark the parameter sensitive.
    */
  def secret(wireName: String, doc: Option[ParamDoc]): Boolean =
    ApiRequest.isSecret(wireName) || doc.exists(_.sensitive)

  /** The pairs with the value of each secret parameter replaced by `Finding.Redacted`, of the same
    * form: a single value as one, a multi-value as one value; a flag, which holds nothing, as it
    * is.
    */
  def redacted(pairs: Vector[(String, ParamValue)], layout: Layout): Vector[(String, ParamValue)] =
    pairs.map { (name, value) =>
      if !secret(name, layout.lookup(name).map(_.doc)) then name -> value
      else
        name -> (value match
          case ParamValue.Single(_) => ParamValue.Single(Finding.Redacted)
          case ParamValue.Multi(_)  => ParamValue.Multi(Seq(Finding.Redacted))
          case ParamValue.Flag      => ParamValue.Flag)
    }
