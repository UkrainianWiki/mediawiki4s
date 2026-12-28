package ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto

import java.security.MessageDigest
import java.util.HexFormat
import java.util.zip.{Adler32, CRC32, CRC32C, Checksum}

import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Unsupported
import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.{LuaString, Num, Value}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.vm.{Arguments, LuaTable, Meter}

import Hash.*

/** What `mw.hash` asks of the host (`HashLibrary.php`). */
private[lua] final class Hash(exchange: Exchange):

  import exchange.{fail, machine, text}

  def functions: Vector[(String, Arguments => Array[Value])] = Vector(
    "listAlgorithms" -> (_ => Array(algorithms)),
    "hashValue" -> hash
  )

  private def algorithms: LuaTable =
    machine.meter.steps(Known.size.toLong * Meter.StepsOfTable)
    val table = LuaTable(machine.meter, Known.size, 0)
    machine.hold(table)
    Known.zipWithIndex.foreach((name, index) => table.set(Num(index + 1.0), text(name)))
    machine.release()
    table

  private def hash(call: Arguments): Array[Value] =
    val name = call.text(1).utf8
    val value = call.text(Second)
    // Java takes ten times as long for it as for the others
    if name == "md2" then exchange.parsing(value) else machine.meter.steps(value.length.toLong)
    val found = Checksums
      .get(name)
      .map(make => checksum(make(), value))
      .orElse(Digests.get(name).map(digest(_, value)))
    if !Known.contains(name) then fail(s"Unknown hashing algorithm: $name")
    Array(text(found.getOrElse(throw Unsupported(Kind.NoLuaFunction(s"mw.hash $name")))))

private[lua] object Hash:
  private val Second = 2

  /** Those of PHP 8.3 (`hash_algos`), in its order. Java has only some of them. */
  private val Known: Vector[String] =
    ("md2 md4 md5 sha1 sha224 sha256 sha384 sha512/224 sha512/256 sha512 sha3-224 sha3-256 " +
      "sha3-384 sha3-512 ripemd128 ripemd160 ripemd256 ripemd320 whirlpool tiger128,3 tiger160,3 " +
      "tiger192,3 tiger128,4 tiger160,4 tiger192,4 snefru snefru256 gost gost-crypto adler32 " +
      "crc32 crc32b crc32c fnv132 fnv1a32 fnv164 fnv1a64 joaat murmur3a murmur3c murmur3f xxh32 " +
      "xxh64 xxh3 xxh128 haval128,3 haval160,3 haval192,3 haval224,3 haval256,3 haval128,4 " +
      "haval160,4 haval192,4 haval224,4 haval256,4 haval128,5 haval160,5 haval192,5 haval224,5 " +
      "haval256,5").split(' ').toVector

  /** What Java calls them. */
  private val Digests = Map(
    "md2" -> "MD2",
    "md5" -> "MD5",
    "sha1" -> "SHA-1",
    "sha224" -> "SHA-224",
    "sha256" -> "SHA-256",
    "sha384" -> "SHA-384",
    "sha512" -> "SHA-512",
    "sha512/224" -> "SHA-512/224",
    "sha512/256" -> "SHA-512/256",
    "sha3-224" -> "SHA3-224",
    "sha3-256" -> "SHA3-256",
    "sha3-384" -> "SHA3-384",
    "sha3-512" -> "SHA3-512"
  )

  private val Checksums: Map[String, () => Checksum] =
    Map("adler32" -> (() => Adler32()), "crc32b" -> (() => CRC32()), "crc32c" -> (() => CRC32C()))

  private def digest(name: String, value: LuaString): String =
    HexFormat.of.formatHex(MessageDigest.getInstance(name).digest(value.bytes))

  private def checksum(sum: Checksum, value: LuaString): String =
    sum.update(value.bytes)
    f"${sum.getValue}%08x"
