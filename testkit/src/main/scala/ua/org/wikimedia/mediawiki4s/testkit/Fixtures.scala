package ua.org.wikimedia.mediawiki4s.testkit

import java.nio.charset.StandardCharsets

/** Recorded API responses kept as test resources. */
object Fixtures:

  /** The text of the classpath resource `{directory}/{name}.json`, read as UTF-8. The directory is
    * taken from the classpath root, with or without a leading `/`.
    */
  def load(directory: String, name: String): String =
    val path = s"${directory.stripPrefix("/")}/$name.json"
    val loader =
      Option(Thread.currentThread.getContextClassLoader).getOrElse(getClass.getClassLoader)
    val stream = Option(loader.getResourceAsStream(path))
      .getOrElse(throw IllegalArgumentException(s"Fixture not found: $path"))
    try new String(stream.readAllBytes(), StandardCharsets.UTF_8)
    finally stream.close()
