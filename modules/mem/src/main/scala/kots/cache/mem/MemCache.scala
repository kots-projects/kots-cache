package kots.cache.mem

import cats.{Functor, Monad}
import cats.effect.kernel.{Clock, Ref, Resource, Temporal}
import cats.effect.syntax.all._
import cats.syntax.all._
import kots.cache.{Cache, CacheMetrics, Expiry}

import scala.concurrent.duration.FiniteDuration

object MemCache {

  private final case class Entry[V](value: V, writeAt: FiniteDuration, touchAt: FiniteDuration)

  private final case class Store[K, V](entries: Map[K, Entry[V]], sweepAt: Int)

  private final val SweepFloor = 64

  private final case class Stamped[V](value: V, stamp: Long)
  private final case class Recency[K, V](entries: Map[K, Stamped[V]], tick: Long)

  /** Builds an in-memory cache evicting the least recently used entry. */
  def bounded[F[_]: Monad: Ref.Make, K, V](maximum: Int): F[Cache[F, K, V]] =
    bounded(maximum, CacheMetrics.noop[F])

  /** Bounded cache reporting each eviction to the metrics port. */
  def bounded[F[_]: Monad: Ref.Make, K, V](
    maximum: Int,
    metrics: CacheMetrics[F],
  ): F[Cache[F, K, V]] =
    Ref.of[F, Recency[K, V]](Recency(Map.empty, 0L)).map { ref =>
      def within(entries: Map[K, Stamped[V]]): (Map[K, Stamped[V]], Boolean) =
        if (entries.size <= maximum) (entries, false)
        else (entries - entries.minBy(_._2.stamp)._1, true)

      new Cache[F, K, V] {
        def get(key: K): F[Option[V]] =
          ref.modify { s =>
            s.entries.get(key) match {
              case Some(e) =>
                (Recency(s.entries.updated(key, e.copy(stamp = s.tick)), s.tick + 1), Some(e.value))
              case None => (s, None)
            }
          }

        def put(key: K, value: V): F[Unit] =
          ref.modify { s =>
            val (entries, evicted) = within(s.entries.updated(key, Stamped(value, s.tick)))
            (Recency(entries, s.tick + 1), evicted)
          }.flatMap(metrics.eviction.whenA(_))

        def modify[A](key: K)(f: Option[V] => (Option[V], A)): F[A] =
          ref.modify { s =>
            val (next, a) = f(s.entries.get(key).map(_.value))
            val (entries, evicted) = next match {
              case Some(v) => within(s.entries.updated(key, Stamped(v, s.tick)))
              case None    => (s.entries - key, false)
            }
            (Recency(entries, s.tick + 1), (a, evicted))
          }.flatMap { case (a, evicted) => metrics.eviction.whenA(evicted).as(a) }

        def remove(key: K): F[Unit] =
          ref.update(s => s.copy(entries = s.entries - key))

        def clear: F[Unit] = ref.update(_.copy(entries = Map.empty))
      }
    }

  /** Builds an in-memory cache whose entries follow the expiry policy. */
  def expiring[F[_]: Monad: Clock: Ref.Make, K, V](expiry: Expiry): F[Cache[F, K, V]] =
    expiring(expiry, CacheMetrics.noop[F])

  /** Expiring cache reporting each entry's lifetime at its expiry death. */
  def expiring[F[_]: Monad: Clock: Ref.Make, K, V](
    expiry: Expiry,
    metrics: CacheMetrics[F],
  ): F[Cache[F, K, V]] =
    built[F, K, V](expiry, metrics, inline = true).map(_._1)

  /** An expiring cache swept every `every` instead of on writes, until release. */
  def expiringSwept[F[_]: Temporal, K, V](expiry: Expiry, metrics: CacheMetrics[F], every: FiniteDuration): Resource[F, Cache[F, K, V]] =
    Resource.eval(built[F, K, V](expiry, metrics, inline = false)).flatMap { case (cache, sweepAll) =>
      (Temporal[F].sleep(every) *> sweepAll).foreverM[Unit].background.as(cache)
    }

  private def built[F[_]: Monad: Clock: Ref.Make, K, V](expiry: Expiry, metrics: CacheMetrics[F], inline: Boolean): F[(Cache[F, K, V], F[Unit])] =
    Ref.of[F, Store[K, V]](Store(Map.empty, SweepFloor)).map { ref =>
      def dead(e: Entry[V], now: FiniteDuration): Boolean =
        expiry.timeToLive.exists(ttl => now - e.writeAt >= ttl) ||
          expiry.timeToIdle.exists(tti => now - e.touchAt >= tti)

      def died(age: Option[FiniteDuration]): F[Unit] =
        age.traverse_(metrics.entryLifetime)

      def sweep(s: Store[K, V], now: FiniteDuration): (Store[K, V], List[FiniteDuration]) =
        if (!inline || s.entries.size < s.sweepAt) (s, Nil)
        else {
          val (gone, kept) = s.entries.partition { case (_, e) => dead(e, now) }
          (Store(kept, math.max(SweepFloor, kept.size * 2)), gone.values.map(now - _.writeAt).toList)
        }

      val cache: Cache[F, K, V] = new Cache[F, K, V] {
        def get(key: K): F[Option[V]] =
          Clock[F].monotonic.flatMap { now =>
            ref.modify { s =>
              s.entries.get(key) match {
                case Some(e) if dead(e, now) =>
                  (s.copy(entries = s.entries - key), (Option.empty[V], Some(now - e.writeAt)))
                case Some(e) =>
                  (s.copy(entries = s.entries.updated(key, e.copy(touchAt = now))), (Some(e.value), None))
                case None => (s, (None, None))
              }
            }.flatMap { case (value, age) => died(age).as(value) }
          }

        def put(key: K, value: V): F[Unit] =
          Clock[F].monotonic.flatMap { now =>
            ref.modify { s =>
              sweep(s.copy(entries = s.entries.updated(key, Entry(value, now, now))), now)
            }.flatMap(_.traverse_(metrics.entryLifetime))
          }

        def modify[A](key: K)(f: Option[V] => (Option[V], A)): F[A] =
          Clock[F].monotonic.flatMap { now =>
            ref.modify { s =>
              val (live, age) = s.entries.get(key) match {
                case Some(e) if dead(e, now) => (None, Some(now - e.writeAt))
                case found                   => (found, None)
              }
              val (next, a) = f(live.map(_.value))
              val updated = next.fold(s.entries - key)(v => s.entries.updated(key, Entry(v, live.fold(now)(_.writeAt), now)))
              val (swept, gone) = sweep(s.copy(entries = updated), now)
              (swept, (a, age.toList ++ gone))
            }.flatMap { case (a, ages) => ages.traverse_(metrics.entryLifetime).as(a) }
          }

        def remove(key: K): F[Unit] = ref.update(s => s.copy(entries = s.entries - key))
        def clear: F[Unit] = ref.update(_.copy(entries = Map.empty))
      }

      val sweepAll: F[Unit] =
        Clock[F].monotonic.flatMap { now =>
          ref.modify { s =>
            val (gone, kept) = s.entries.partition { case (_, e) => dead(e, now) }
            (s.copy(entries = kept), gone.values.map(now - _.writeAt).toList)
          }.flatMap(_.traverse_(metrics.entryLifetime))
        }

      (cache, sweepAll)
    }

  /** Builds an in-memory cache over an atomically updated immutable map. */
  def of[F[_]: Functor: Ref.Make, K, V]: F[Cache[F, K, V]] =
    Ref.of[F, Map[K, V]](Map.empty).map { ref =>
      new Cache[F, K, V] {
        def get(key: K): F[Option[V]] = ref.get.map(_.get(key))
        def put(key: K, value: V): F[Unit] = ref.update(_.updated(key, value))
        def modify[A](key: K)(f: Option[V] => (Option[V], A)): F[A] =
          ref.modify { m =>
            val (next, a) = f(m.get(key))
            (next.fold(m - key)(v => m.updated(key, v)), a)
          }
        def remove(key: K): F[Unit] = ref.update(_ - key)
        def clear: F[Unit] = ref.set(Map.empty)
      }
    }
}
