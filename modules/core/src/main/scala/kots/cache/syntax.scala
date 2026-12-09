package kots.cache

import cats.{Functor, Monad}
import cats.syntax.all._

/** Reads and updates written once over any cache. */
object syntax {

  implicit final class CacheOps[F[_], K, V](private val cache: Cache[F, K, V]) extends AnyVal {

    /** The value under `key`, or `default`; nothing is stored. */
    def getOrElse(key: K, default: => V)(implicit F: Functor[F]): F[V] = cache.get(key).map(_.getOrElse(default))

    /** The value under `key`, or what `fallback` yields; nothing is stored. */
    def getOrElseF(key: K)(fallback: F[V])(implicit F: Monad[F]): F[V] = cache.get(key).flatMap(_.fold(fallback)(F.pure))

    /** The value under `key` changed by `f` in one step; an absent key stays absent. */
    def update(key: K)(f: V => V): F[Unit] = cache.modify(key)(current => (current.map(f), ()))
  }
}
