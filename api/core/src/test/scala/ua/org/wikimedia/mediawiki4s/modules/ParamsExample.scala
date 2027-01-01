package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.api.{ApiRequest, ParamValue}

/** One generated module's class built with every setter called once, as the generator writes it
  * into the examples of a snapshot set.
  *
  * @param path
  *   the module path
  * @param params
  *   `toParams` of the built class
  * @param files
  *   the names of the class's file parts, empty for a module without an `upload` parameter
  * @param enums
  *   for every parameter of the module that has a generated enum, in parameter order: its wire name
  *   (a templated one with its `{var}`) and the wire values of all the cases of that enum, as the
  *   generated enum reports them
  * @param request
  *   `toRequest` of the built class for an action module, else `None`
  * @param extra
  *   `toParams` of the class built again with one other case of one sum, for each case of each sum
  *   beyond the first, so that every member a case sends is sent by one of the examples
  * @param uncased
  *   the wire names of the members of a sum that no case sends, reached through `param` only
  * @param sums
  *   one entry for each sum of the module
  */
final case class ParamsExample(
    path: String,
    params: () => Vector[(String, ParamValue)],
    files: () => Vector[String],
    enums: () => Vector[(String, Vector[String])],
    request: () => Option[ApiRequest],
    extra: Vector[() => Vector[(String, ParamValue)]] = Vector.empty,
    uncased: Vector[String] = Vector.empty,
    sums: Vector[SumExample] = Vector.empty
)

/** One sum of a generated module, as the generator writes it into the examples.
  *
  * @param setter
  *   the sum's setter, or its argument of `apply` when `only`
  * @param members
  *   the wire names of the sum's members
  * @param twice
  *   `toParams` of the class after the setter was called with the first case and then with the last
  *   (for an `only` sum, built by `apply` with the last case)
  * @param second
  *   the members, with their values, that the last case sends, as the generator expects them
  */
final case class SumExample(
    path: String,
    setter: String,
    only: Boolean,
    members: Vector[String],
    twice: () => Vector[(String, ParamValue)],
    second: Vector[(String, ParamValue)]
)
