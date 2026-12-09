package kots.cache

import cats.{Functor, Invariant}

/** Effect-polymorphic cache algebra over typed keys and values. */
trait Cache[F[_], K, V] {
  def get(key: K): F[Option[V]]
  def put(key: K, value: V): F[Unit]
  def modify[A](key: K)(f: Option[V] => (Option[V], A)): F[A]
  def remove(key: K): F[Unit]
  def clear: F[Unit]
}

object Cache {

  /** A cache seen through `f` and `g`; values go in by `g`, come out by `f`. */
  implicit def invariant[F[_]: Functor, K]: Invariant[({ type L[V] = Cache[F, K, V] })#L] =
    new Invariant[({ type L[V] = Cache[F, K, V] })#L] {
      def imap[A, B](fa: Cache[F, K, A])(f: A => B)(g: B => A): Cache[F, K, B] =
        new Cache[F, K, B] {
          def get(key: K): F[Option[B]] = Functor[F].map(fa.get(key))(_.map(f))
          def put(key: K, value: B): F[Unit] = fa.put(key, g(value))
          def modify[C](key: K)(h: Option[B] => (Option[B], C)): F[C] =
            fa.modify(key) { current =>
              val (next, c) = h(current.map(f))
              (next.map(g), c)
            }
          def remove(key: K): F[Unit] = fa.remove(key)
          def clear: F[Unit] = fa.clear
        }
    }
}
