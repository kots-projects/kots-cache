package kots.cache

import cats.effect.IO
import cats.syntax.all._
import cats.effect.unsafe.implicits.global
import munit.ScalaCheckSuite
import org.scalacheck.Prop.forAll

/** Properties every cache holds for any keys and values; bind `fresh`. */
abstract class CacheLaws extends ScalaCheckSuite {

  def fresh: IO[Cache[IO, String, Int]]

  private def holds(check: Cache[IO, String, Int] => IO[Boolean]): Boolean = fresh.flatMap(check).unsafeRunSync()

  property("a put is read back") {
    forAll((key: String, value: Int) => holds(c => c.put(key, value) *> c.get(key).map(_ == Some(value))))
  }

  property("a removed key is gone") {
    forAll((key: String, value: Int) => holds(c => c.put(key, value) *> c.remove(key) *> c.get(key).map(_.isEmpty)))
  }

  property("modify returns its result and leaves what it wrote") {
    forAll { (key: String, before: Option[Int], after: Option[Int], result: Int) =>
      holds { c =>
        before.fold(IO.unit)(c.put(key, _)) *>
          c.modify(key)(seen => (after, (seen, result))).flatMap { case (seen, out) =>
            c.get(key).map(now => seen == before && out == result && now == after)
          }
      }
    }
  }

  property("writing one key leaves another as it was") {
    forAll { (a: String, b: String, x: Int, y: Int) =>
      a == b || holds(c => c.put(a, x) *> c.put(b, y) *> c.get(a).map(_ == Some(x)))
    }
  }

  property("clear empties every key") {
    forAll((keys: List[String]) => holds(c => keys.traverse_(c.put(_, 1)) *> c.clear *> keys.traverse(c.get).map(_.forall(_.isEmpty))))
  }
}
