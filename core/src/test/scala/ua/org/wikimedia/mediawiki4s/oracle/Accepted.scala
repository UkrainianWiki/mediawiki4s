package ua.org.wikimedia.mediawiki4s.oracle

/** An entry of the table of accepted differences, each with its reason. Paths are written as
  * `KeyPath.show` gives them.
  */
enum Accepted:

  def module: String

  /** Accepts an `OptionNeverAbsent`: the server can omit the key (as `php` shows) in a state the
    * run did not seed.
    */
  case OmissionNotSeeded(module: String, label: String, path: String, state: String, php: String)

  /** Accepts an `OptionNeverAbsent`, a flag's and a collection's included: the server always sends
    * the key (as the method `php` shows) and its none is a value (`0`, `""`, `false`, or an empty
    * `[]` or `{}`), which the reader reads as none, as it does a missing key.
    */
  case NoneByValue(module: String, label: String, path: String, php: String)

  /** Accepts an `OptionNeverAbsent` only: the server always sends the key, and the binding reads a
    * missing one as none by the owner's choice (`reason`), leniently rather than failing.
    */
  case Lenient(module: String, label: String, path: String, reason: String)

  /** Accepts a `NeverSent`: the key is sent only in a state the run did not seed. `path` is the
    * finding's: the key the decoder looked up and no answer held, such as `query.logevents[].temp`;
    * for a decoder that walks its objects (a model read through upickle), whose lookups cannot be
    * recorded, the deepest path it read, its rows.
    */
  case PresenceNotSeeded(module: String, label: String, path: String, state: String)

  /** Accepts an `Unread` at or under `path`: a key, or a subtree the binding reads nothing under.
    */
  case Unread(module: String, path: String, reason: String)
