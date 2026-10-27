package kots.cache

import cats.data.NonEmptyList

/** Distinct-member counter per key; an add restarts the key's time-to-live. */
trait Cardinality[F[_], K, M] {
  def add(key: K, members: NonEmptyList[M]): F[Unit]
  def estimate(key: K): F[Long]
}
