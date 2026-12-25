package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import java.net.URLEncoder
import java.nio.charset.StandardCharsets.UTF_8

import ua.org.wikimedia.mediawiki4s.bots.ui.{Method, Request}

/** Requests as the guard gives them to the routes. */
object Sent:

  private val FormType = "application/x-www-form-urlencoded"

  def get(path: Seq[String]): Request =
    Request(Method.Get, path.toVector, None, None, Vector.empty)

  /** A POST of `body` as a form's, byte for byte. */
  def post(body: String, path: Seq[String]): Request =
    Request(Method.Post, path.toVector, None, Some(FormType), body.getBytes(UTF_8).toVector)

  /** A POST of the fields, encoded as a browser sends them. */
  def post(fields: Vector[(String, String)], path: Seq[String]): Request =
    post(encoded(fields), path)

  def encoded(fields: Vector[(String, String)]): String =
    fields
      .map((name, value) => s"${URLEncoder.encode(name, UTF_8)}=${URLEncoder.encode(value, UTF_8)}")
      .mkString("&")
