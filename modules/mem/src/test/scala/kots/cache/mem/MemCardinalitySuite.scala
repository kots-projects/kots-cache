package kots.cache.mem

import cats.data.NonEmptyList
import cats.effect.IO
import cats.effect.testkit.TestControl
import cats.syntax.all._
import kots.cache.{Cardinality, CardinalityContract}

import scala.concurrent.duration._

final class MemCardinalitySuite extends CardinalityContract {
  def timeToLive: FiniteDuration = 48.hours
  def tolerance: Double = 0.0
  def counter: IO[Cardinality[IO, String, Int]] = MemCardinality.of[IO, String, Int](timeToLive)
  override def clocked[A](run: IO[A]): IO[A] = TestControl.executeEmbed(run)

  test("a sweep over many keys keeps the live ones") {
    TestControl.executeEmbed {
      counter.flatMap { c =>
        (1 to 200).toList.traverse_(i => c.add(s"old$i", NonEmptyList.of(i))) *> IO.sleep(timeToLive) *>
          (1 to 200).toList.traverse_(i => c.add(s"new$i", NonEmptyList.of(i, -i))) *>
          ((1 to 200).toList.traverse(i => c.estimate(s"old$i")), (1 to 200).toList.traverse(i => c.estimate(s"new$i"))).tupled
      }
    }.assertEquals((List.fill(200)(0L), List.fill(200)(2L)))
  }
}
