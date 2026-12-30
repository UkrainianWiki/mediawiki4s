package ua.org.wikimedia.mediawiki4s.model

/** A place where a wiki finds its files (`FileRepo::getInfo`).
  *
  * @param name
  *   the name by which an answer about a file tells where it lies: `local`, `shared`
  * @param displayName
  *   its name for people
  * @param url
  *   where the originals are
  * @param thumbUrl
  *   where the pictures made of them are
  */
final case class FileRepositoryInfo(
    name: String,
    displayName: String,
    isLocal: Boolean,
    url: String,
    thumbUrl: String
)
