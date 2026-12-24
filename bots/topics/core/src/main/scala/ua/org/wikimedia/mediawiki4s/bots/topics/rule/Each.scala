package ua.org.wikimedia.mediawiki4s.bots.topics.rule

import scala.annotation.tailrec

/** `read` of every one of `items` in order, or the first refusal. */
private[rule] def each[A, E, B](items: Vector[A])(read: A => Either[E, B]): Either[E, Vector[B]] =
  @tailrec def from(at: Int, done: Vector[B]): Either[E, Vector[B]] =
    if at == items.length then Right(done)
    else
      read(items(at)) match
        case Right(value) => from(at + 1, done :+ value)
        case Left(error)  => Left(error)
  from(0, Vector.empty)

/** Why a part of a rule is refused, before the rule's name is put to it. */
private[rule] final case class Fault(line: Option[Int], message: String)
