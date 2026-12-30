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
  */
final case class ParamsExample(
    path: String,
    params: () => Vector[(String, ParamValue)],
    files: () => Vector[String],
    enums: () => Vector[(String, Vector[String])],
    request: () => Option[ApiRequest]
)
