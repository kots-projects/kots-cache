package kots.cache.mem

import cats.Monad
import cats.data.NonEmptyList
import cats.effect.kernel.{Clock, Ref}
import cats.syntax.all._
import kots.cache.Cardinality

import scala.concurrent.duration.FiniteDuration

object MemCardinality {

  private final case class Counted[M](members: Set[M], deadline: FiniteDuration)

  private final case class Store[K, M](counts: Map[K, Counted[M]], sweepAt: Int)

  private final val SweepFloor = 64

  /** Exact in-memory counter; a key past its time-to-live counts zero. */
  def of[F[_]: Monad: Clock: Ref.Make, K, M](timeToLive: FiniteDuration): F[Cardinality[F, K, M]] =
    Ref.of[F, Store[K, M]](Store(Map.empty, SweepFloor)).map { ref =>
      def live(store: Store[K, M], key: K, now: FiniteDuration): Option[Counted[M]] =
        store.counts.get(key).filter(_.deadline > now)

      def swept(store: Store[K, M], now: FiniteDuration): Store[K, M] =
        if (store.counts.size < store.sweepAt) store
        else {
          val kept = store.counts.filter { case (_, c) => c.deadline > now }
          Store(kept, math.max(SweepFloor, kept.size * 2))
        }

      new Cardinality[F, K, M] {
        def add(key: K, members: NonEmptyList[M]): F[Unit] =
          Clock[F].monotonic.flatMap { now =>
            ref.update { store =>
              val kept = live(store, key, now).fold(Set.empty[M])(_.members)
              swept(store.copy(counts = store.counts.updated(key, Counted(kept ++ members.toList, now + timeToLive))), now)
            }
          }

        def estimate(key: K): F[Long] =
          Clock[F].monotonic.flatMap(now => ref.get.map(live(_, key, now).fold(0L)(_.members.size.toLong)))
      }
    }
}
