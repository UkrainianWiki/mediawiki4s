package ua.org.wikimedia.mediawiki4s.replicas

import java.nio.charset.StandardCharsets.UTF_8

import scala.collection.mutable

/** Replicas over one [[FakeJdbc]] connection, whose queries `answers` answers by their texts. */
private[replicas] final class FakeReplicas private (answers: String => Vector[Vector[AnyRef]]):

  /** Where each connection was opened to, in order. */
  val hosts: mutable.ArrayBuffer[Address] = mutable.ArrayBuffer.empty

  val jdbc: FakeJdbc =
    FakeJdbc(text => if text.startsWith(FakeReplicas.SetUp) then Vector.empty else answers(text))

  val replicas: Replicas = Replicas.over(
    Access.Toolforge(DbAccount("s1", "p1")),
    Cluster.Analytics,
    Connections(
      1,
      (address, _) =>
        hosts += address
        jdbc.connection
    )
  )

  /** The replica of `ukwiki`. */
  def wiki: WikiReplica = replicas.wiki("ukwiki")

  /** The texts asked after the session's settings, in order. */
  def queries: Vector[String] =
    jdbc.prepared.filterNot(_.startsWith(FakeReplicas.SetUp)).toVector

object FakeReplicas:

  /** Every query is answered with `rows`. */
  def apply(rows: Vector[AnyRef]*): FakeReplicas = answering(_ => rows.toVector)

  /** Each query is answered with what `answers` gives of its text. */
  def answering(answers: String => Vector[Vector[AnyRef]]): FakeReplicas =
    new FakeReplicas(answers)

  private val SetUp = "SET "

  /** A text as the replicas give it, in a binary column. */
  def text(value: String): AnyRef = value.getBytes(UTF_8)
