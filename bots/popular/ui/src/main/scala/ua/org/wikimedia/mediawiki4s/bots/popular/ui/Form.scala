package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import java.util.HexFormat

import ua.org.wikimedia.mediawiki4s.bots.ui.{PercentText, Request, Response}

/** A posted form's fields. */
object Form:

  private val Plus = '+'
  private val Space = ' '
  private val AsciiEnd = 0x80
  private val ByteMask = 0xff
  private val BadRequest = 400

  /** The fields of the request's body, read as a form's whatever its content type is; else the 400
    * that says why it is not one.
    */
  def fields(request: Request): Either[Response, Vector[(String, String)]] =
    read(ascii(request.body)).left.map(Response.refused(BadRequest, _))

  /** The first value of the field `name`, as sent (not trimmed). */
  def value(fields: Vector[(String, String)], name: String): Option[String] =
    fields.collectFirst { case (`name`, found) => found }

  /** The fields of an `application/x-www-form-urlencoded` body, in order; why it is not one. */
  def read(body: String): Either[String, Vector[(String, String)]] =
    val pairs = body.split('&').toVector.filter(_.nonEmpty).map { pair =>
      val (name, rest) = pair.span(_ != '=')
      for
        decodedName <- PercentText.decoded(name.replace(Plus, Space))
        decodedValue <- PercentText.decoded(rest.drop(1).replace(Plus, Space))
      yield decodedName -> decodedValue
    }
    pairs
      .collectFirst { case Left(reason) => s"the form $reason" }
      .toLeft(pairs.collect { case Right(field) => field })

  /** The body as text with every byte beyond ASCII percent-encoded, so that [[read]] judges whether
    * the bytes are UTF-8, those a client left unescaped too.
    */
  private def ascii(body: Vector[Byte]): String =
    val text = StringBuilder(body.length)
    body.foreach { byte =>
      val value = byte & ByteMask
      if value < AsciiEnd then text.append(value.toChar)
      else text.append('%').append(HexFormat.of.toHexDigits(byte))
    }
    text.toString
