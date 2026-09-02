package kots.cache

import cats.effect.IO
import cats.effect.kernel.Ref
import cats.syntax.all._
import munit.CatsEffectSuite

import scala.concurrent.duration._

final class SingleFlightSuite extends CatsEffectSuite {

  private def stub: IO[Cache[IO, String, Int]] =
    Ref.of[IO, Map[String, Int]](Map.empty).map { ref =>
      new Cache[IO, String, Int] {
        def get(key: String): IO[Option[Int]] = ref.get.map(_.get(key))
        def put(key: String, value: Int): IO[Unit] = ref.update(_.updated(key, value))
        def modify[A](key: String)(f: Option[Int] => (Option[Int], A)): IO[A] =
          ref.modify { m =>
            val (next, a) = f(m.get(key))
            (next.fold(m - key)(v => m.updated(key, v)), a)
          }
        def remove(key: String): IO[Unit] = ref.update(_ - key)
        def clear: IO[Unit] = ref.set(Map.empty)
      }
    }

  private def loading: IO[(LoadingCache[IO, String, Int], Ref[IO, Int])] =
    for {
      c <- stub
      lc <- LoadingCache.singleFlight(c)
      calls <- Ref.of[IO, Int](0)
    } yield (lc, calls)

  test("fifty concurrent loads of one key run the loader once") {
    loading.flatMap { case (c, calls) =>
      val load = calls.update(_ + 1) *> IO.sleep(10.millis).as(42)
      List.fill(50)(c.getOrLoad("k")(load)).parSequence.product(calls.get)
    }.map { case (vs, n) =>
      assertEquals(vs.toSet, Set(42))
      assertEquals(n, 1)
    }
  }

  test("a present value is returned without running the loader") {
    loading.flatMap { case (c, calls) =>
      c.put("k", 7) *> c.getOrLoad("k")(calls.update(_ + 1).as(0)).product(calls.get)
    }.assertEquals((7, 0))
  }

  test("the loaded value lands in the cache") {
    loading.flatMap { case (c, _) => c.getOrLoad("k")(IO.pure(5)) *> c.get("k") }
      .assertEquals(Some(5))
  }

  test("a canceled leader hands the flight to a follower") {
    loading.flatMap { case (c, _) =>
      for {
        gate <- IO.deferred[Unit]
        leader <- c.getOrLoad("k")(gate.complete(()) *> IO.never[Int]).start
        _ <- gate.get
        follower <- c.getOrLoad("k")(IO.pure(7)).attempt.start
        _ <- IO.sleep(20.millis)
        _ <- leader.cancel
        followed <- follower.joinWithNever
        retried <- c.getOrLoad("k")(IO.pure(9))
      } yield {
        assertEquals(followed, Right(7))
        assertEquals(retried, 7)
      }
    }
  }

  test("a miss read before a finished flight does not run the loader again") {
    (for {
      store <- stub
      reading <- IO.deferred[Unit]
      gate <- IO.deferred[Unit]
      first <- Ref.of[IO, Boolean](true)
      lagging = new Cache[IO, String, Int] {
        def get(key: String): IO[Option[Int]] =
          store.get(key).flatMap { seen =>
            first.getAndSet(false).flatMap { isFirst =>
              if (isFirst) reading.complete(()) *> gate.get.as(seen)
              else IO.pure(seen)
            }
          }
        def put(key: String, value: Int): IO[Unit] = store.put(key, value)
        def modify[A](key: String)(f: Option[Int] => (Option[Int], A)): IO[A] = store.modify(key)(f)
        def remove(key: String): IO[Unit] = store.remove(key)
        def clear: IO[Unit] = store.clear
      }
      c <- LoadingCache.singleFlight(lagging)
      calls <- Ref.of[IO, Int](0)
      stale <- c.getOrLoad("k")(calls.update(_ + 1).as(1)).start
      _ <- reading.get
      _ <- c.getOrLoad("k")(calls.update(_ + 1).as(1))
      _ <- gate.complete(())
      _ <- stale.joinWithNever
      n <- calls.get
    } yield assertEquals(n, 1))
  }

  test("the loading cache delegates the base algebra") {
    loading.flatMap { case (c, _) =>
      c.put("a", 1) *> c.modify("a")(o => (o.map(_ + 1), ())) *> c.get("a").flatMap { v =>
        c.remove("a") *> c.put("b", 2) *> c.clear *> c.get("b").map(after => (v, after))
      }
    }.assertEquals((Some(2), None))
  }

  test("a failed load reaches every waiter and caches nothing") {
    loading.flatMap { case (c, _) =>
      val boom = IO.raiseError[Int](new IllegalStateException("load failed"))
      List.fill(10)(c.getOrLoad("k")(boom).attempt).parSequence.product(c.get("k"))
    }.map { case (rs, cached) =>
      assert(rs.forall(_.isLeft))
      assertEquals(cached, None)
    }
  }

  test("a failed load releases the flight for a retry") {
    loading.flatMap { case (c, calls) =>
      val once = calls.update(_ + 1)
      c.getOrLoad("k")(once *> IO.raiseError[Int](new Exception("first"))).attempt *>
        c.getOrLoad("k")(once.as(9)).product(calls.get)
    }.assertEquals((9, 2))
  }

  test("a store failure releases the flight for a retry") {
    (for {
      store <- stub
      writes <- Ref.of[IO, Int](0)
      failing = new Cache[IO, String, Int] {
        def get(key: String): IO[Option[Int]] = store.get(key)
        def put(key: String, value: Int): IO[Unit] =
          writes.get.flatMap { n =>
            if (n == 0) writes.update(_ + 1) *> IO.raiseError(new IllegalStateException("store full"))
            else store.put(key, value)
          }
        def modify[A](key: String)(f: Option[Int] => (Option[Int], A)): IO[A] = store.modify(key)(f)
        def remove(key: String): IO[Unit] = store.remove(key)
        def clear: IO[Unit] = store.clear
      }
      c <- LoadingCache.singleFlight(failing)
      first <- c.getOrLoad("k")(IO.pure(5)).attempt
      retried <- c.getOrLoad("k")(IO.pure(9))
      cached <- c.get("k")
    } yield {
      assert(first.isLeft)
      assertEquals(retried, 9)
      assertEquals(cached, Some(9))
    })
  }
}
