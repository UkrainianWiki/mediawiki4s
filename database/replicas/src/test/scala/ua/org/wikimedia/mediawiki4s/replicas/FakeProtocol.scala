package ua.org.wikimedia.mediawiki4s.replicas

import java.io.{ByteArrayOutputStream, OutputStream}
import java.nio.charset.StandardCharsets.UTF_8

/** The packets of MariaDB's protocol that the made-up servers send
  * (https://mariadb.com/docs/server/reference/clientserver-protocol).
  */
private[replicas] object FakeProtocol:

  // CLIENT_MYSQL, CONNECT_WITH_DB, PROTOCOL_41, TRANSACTIONS, SECURE_CONNECTION, PLUGIN_AUTH
  private val Capabilities = 1 | 8 | 512 | 8192 | 32768 | (1 << 19)
  private val Ssl = 2048

  /** `body` behind its length and its number in the exchange. */
  def packet(number: Int, body: Array[Byte]): Array[Byte] =
    val length = body.length
    Array(length, length >> 8, length >> 16, number).map(_.toByte) ++ body

  /** The server's first packet, which asks for the password by `plugin`. */
  def greeting(ssl: Boolean, plugin: String): Array[Byte] =
    val capabilities = if ssl then Capabilities | Ssl else Capabilities
    val body = ByteArrayOutputStream()
    body.write(10)
    text(body, "8.0.36")
    body.write(Array[Byte](1, 0, 0, 0))
    body.write(Array.fill[Byte](8)('a'))
    body.write(0)
    short(body, capabilities)
    body.write(45)
    short(body, 2)
    short(body, capabilities >> 16)
    body.write(21)
    body.write(Array.ofDim[Byte](10))
    body.write(Array.fill[Byte](12)('b'))
    body.write(0)
    text(body, plugin)
    packet(0, body.toByteArray)

  /** Says that what the client asked is done. */
  def done(number: Int): Array[Byte] = packet(number, Array[Byte](0, 0, 0, 2, 0, 0, 0))

  /** An answer of one column of numbers, up to its last of `count` rows and without its end. */
  def endless(count: Int): Array[Byte] =
    val column = ByteArrayOutputStream()
    for name <- Vector("def", "", "", "", "n", "n") do
      column.write(name.length)
      column.write(name.getBytes(UTF_8))
    // The rest's length, binary, the width, BIGINT, no flags, no decimals.
    column.write(Array[Byte](12, 63, 0, 20, 0, 0, 0, 8, 0, 0, 0, 0, 0))
    val head = Vector(Array[Byte](1), column.toByteArray, Array[Byte](-2, 0, 0, 2, 0))
    val rows = Vector.fill(count)(Array[Byte](1, '7'))
    (head ++ rows).zipWithIndex.map((body, index) => packet(index + 1, body)).toArray.flatten

  private def text(to: OutputStream, value: String): Unit =
    to.write(value.getBytes(UTF_8))
    to.write(0)

  private def short(to: OutputStream, value: Int): Unit =
    to.write(value & 0xff)
    to.write((value >> 8) & 0xff)
