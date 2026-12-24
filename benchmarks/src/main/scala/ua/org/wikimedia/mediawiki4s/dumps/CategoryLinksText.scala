package ua.org.wikimedia.mediawiki4s.dumps

import java.nio.charset.StandardCharsets.{ISO_8859_1, UTF_8}
import java.util.SplittableRandom

/** The SQL of a `categorylinks` table shaped like a large wiki's, made up from a fixed seed: a row
  * on each line, about 110 bytes long, in `INSERT` statements of about 1 MiB; pages of several
  * categories, sort keys that are not text and mostly have escapes, and prefixes in Cyrillic, more
  * than half of them empty.
  */
object CategoryLinksText:

  private val Seed = 2026L
  private val RowsInStatement = 9500
  private val CategoriesOfPage = 7
  private val TargetsBelow = 5_000_000
  private val KeyLength = 42

  /** The bytes of a sort key are drawn evenly from those below this; every byte that is escaped is
    * among them.
    */
  private val KeyBytesBelow = 160
  private val Days = 28
  private val InHundred = 100
  private val WithPrefixBelow = 44
  private val PagesBelow = 93
  private val FilesBelow = 97
  private val Escapes = Map(
    '\u0000' -> "\\0",
    '\n' -> "\\n",
    '\r' -> "\\r",
    '\u001a' -> "\\Z",
    '\\' -> "\\\\",
    '\'' -> "\\'",
    '"' -> "\\\""
  )

  private val Opening =
    """-- MariaDB dump
      |
      |DROP TABLE IF EXISTS `categorylinks`;
      |CREATE TABLE `categorylinks` (
      |  `cl_from` int(8) unsigned NOT NULL DEFAULT 0,
      |  `cl_sortkey` varbinary(230) NOT NULL DEFAULT '',
      |  `cl_timestamp` timestamp NOT NULL DEFAULT current_timestamp() ON UPDATE current_timestamp(),
      |  `cl_sortkey_prefix` varbinary(255) NOT NULL DEFAULT '',
      |  `cl_type` enum('page','subcat','file') NOT NULL DEFAULT 'page',
      |  `cl_collation_id` smallint(5) unsigned NOT NULL DEFAULT 0,
      |  `cl_target_id` bigint(20) unsigned NOT NULL,
      |  PRIMARY KEY (`cl_from`,`cl_target_id`),
      |  KEY `cl_sortkey_id` (`cl_target_id`,`cl_type`,`cl_sortkey`,`cl_from`),
      |  KEY `cl_timestamp_id` (`cl_target_id`,`cl_timestamp`)
      |) ENGINE=InnoDB DEFAULT CHARSET=binary;
      |
      |/*!40000 ALTER TABLE `categorylinks` DISABLE KEYS */;
      |""".stripMargin

  private val Closing = "/*!40000 ALTER TABLE `categorylinks` ENABLE KEYS */;\n"

  /** The dump of a table of `count` rows, not packed. */
  def bytes(count: Int): Array[Byte] =
    val random = SplittableRandom(Seed)
    // Every char stands for one byte.
    Iterator
      .tabulate(count)(row(_, random))
      .grouped(RowsInStatement)
      .map(_.mkString("INSERT INTO `categorylinks` VALUES\n", ",\n", ";\n"))
      .mkString(Opening, "", Closing)
      .getBytes(ISO_8859_1)

  private def row(at: Int, random: SplittableRandom): String =
    val from = 1 + at / CategoriesOfPage
    val key = Vector.fill(KeyLength)(escaped(random.nextInt(KeyBytesBelow).toChar)).mkString
    val day = 1 + random.nextInt(Days)
    val prefix =
      if random.nextInt(InHundred) < WithPrefixBelow then
        String(s"Приклад назви ${from.toString}".getBytes(UTF_8), ISO_8859_1)
      else ""
    val kind = random.nextInt(InHundred)
    val member =
      if kind < PagesBelow then "page" else if kind < FilesBelow then "file" else "subcat"
    val target = 1 + random.nextInt(TargetsBelow)
    f"($from%d,'$key%s','2025-11-$day%02d 16:15:26','$prefix%s','$member%s',1,$target%d)"

  private def escaped(byte: Char): String = Escapes.getOrElse(byte, byte.toString)
