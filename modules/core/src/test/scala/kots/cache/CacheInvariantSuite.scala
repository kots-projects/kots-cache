package kots.cache

import cats.{Eq, Id, Invariant}
import cats.effect.IO
import cats.syntax.all._
import cats.laws.discipline.InvariantTests
import kots.cache.syntax._
import munit.{CatsEffectSuite, DisciplineSuite}
import org.scalacheck.{Arbitrary, Gen}

import scala.collection.mutable

/** The invariant laws of a cache in its values, and the cache syntax. */
final class CacheInvariantSuite extends CatsEffectSuite with DisciplineSuite {

  private type Of[A] = Cache[Id, Int, A]

  private final class Plain[A] extends Cache[Id, Int, A] {
    private val held = mutable.Map.empty[Int, A]
    def get(key: Int): Option[A] = held.get(key)
    def put(key: Int, value: A): Unit = held.update(key, value)
    def modify[B](key: Int)(f: Option[A] => (Option[A], B)): B = {
      val (next, b) = f(held.get(key))
      next.fold(held.remove(key))(held.put(key, _))
      b
    }
    def remove(key: Int): Unit = { held.remove(key); () }
    def clear: Unit = held.clear()
  }

  private implicit def arbitraryCache[A]: Arbitrary[Of[A]] = Arbitrary(Gen.const(()).map(_ => new Plain[A]))

  private implicit def eqCache[A: Arbitrary: Eq]: Eq[Of[A]] = {
    val values = Gen.listOfN(3, Arbitrary.arbitrary[A]).sample.getOrElse(Nil)
    def script(cache: Of[A]): List[Option[A]] = {
      cache.clear
      values.zipWithIndex.flatMap { case (value, key) =>
        cache.put(key, value)
        val read = cache.get(key)
        val swapped = cache.modify(key)(current => (current, current))
        cache.remove(key)
        List(read, swapped, cache.get(key))
      }
    }
    Eq.instance((left, right) => script(left).zip(script(right)).forall { case (a, b) => Eq[Option[A]].eqv(a, b) })
  }

  checkAll("Cache[Id, Int, *]", InvariantTests[Of].invariant[Int, Int, Int])

  private def plain: IO[Cache[IO, String, Int]] =
    cats.effect.Ref.of[IO, Map[String, Int]](Map.empty).map { ref =>
      new Cache[IO, String, Int] {
        def get(key: String): IO[Option[Int]] = ref.get.map(_.get(key))
        def put(key: String, value: Int): IO[Unit] = ref.update(_.updated(key, value))
        def modify[B](key: String)(f: Option[Int] => (Option[Int], B)): IO[B] =
          ref.modify { held =>
            val (next, b) = f(held.get(key))
            (next.fold(held - key)(held.updated(key, _)), b)
          }
        def remove(key: String): IO[Unit] = ref.update(_ - key)
        def clear: IO[Unit] = ref.set(Map.empty)
      }
    }

  test("imap reads and writes through the pair of functions") {
    plain.flatMap { cache =>
      val labelled = Invariant[({ type L[A] = Cache[IO, String, A] })#L].imap(cache)(n => s"n$n")(s => s.drop(1).toInt)
      labelled.put("a", "n7") *> (cache.get("a"), labelled.get("a")).tupled
    }.assertEquals((Some(7), Some("n7")))
  }

  test("getOrElse gives the default for an absent key and stores nothing") {
    plain.flatMap(cache => (cache.getOrElse("a", 3), cache.get("a")).tupled).assertEquals((3, None))
  }

  test("getOrElseF runs the fallback only for an absent key") {
    plain.flatMap { cache =>
      cats.effect.Ref.of[IO, Int](0).flatMap { runs =>
        val fallback = runs.update(_ + 1).as(9)
        cache.put("a", 1) *> (cache.getOrElseF("a")(fallback), cache.getOrElseF("b")(fallback), runs.get).tupled
      }
    }.assertEquals((1, 9, 1))
  }

  test("update changes a present value and leaves an absent key absent") {
    plain.flatMap(cache => cache.put("a", 1) *> cache.update("a")(_ + 1) *> cache.update("b")(_ + 1) *> (cache.get("a"), cache.get("b")).tupled)
      .assertEquals((Some(2), None))
  }
}
