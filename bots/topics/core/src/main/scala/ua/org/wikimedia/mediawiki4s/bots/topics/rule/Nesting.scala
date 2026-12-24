package ua.org.wikimedia.mediawiki4s.bots.topics.rule

import scala.annotation.tailrec

/** How deep an expression or a path may be, an operator inside an operator. What reads, checks,
  * compares and runs a rule goes down its tree, so a deep one would overflow the stack.
  */
private[rule] val DeepestNesting = 100

/** Whether `root` is at most [[DeepestNesting]] deep, `parts` being what stands directly in a node.
  * It does not go down the tree itself.
  */
private[rule] def shallow[A](root: A)(parts: A => Vector[A]): Boolean =
  @tailrec def from(open: List[(A, Int)]): Boolean =
    open match
      case Nil                   => true
      case (node, depth) :: rest =>
        if depth > DeepestNesting then false
        else from(parts(node).foldLeft(rest)((more, part) => (part, depth + 1) :: more))
  from(List((root, 1)))
