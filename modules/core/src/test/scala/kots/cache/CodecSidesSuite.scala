package kots.cache

import cats.Eq
import cats.laws.discipline.{ContravariantTests, FunctorTests, InvariantTests}
import cats.syntax.all._
import munit.DisciplineSuite
import org.scalacheck.{Arbitrary, Gen}

/** The laws of each side of a codec, and of the pair. */
final class CodecSidesSuite extends DisciplineSuite {

  private val texts: List[String] = List("", "0", "7", "-3", "abc", "12x")

  private implicit val eqError: Eq[CodecError] = Eq.fromUniversalEquals

  private implicit def arbitraryEncoder[A](implicit show: Arbitrary[A => String]): Arbitrary[Encoder[A]] =
    Arbitrary(show.arbitrary.map(f => new Encoder[A] { def encode(value: A): String = f(value) }))

  private implicit def arbitraryDecoder[A: Arbitrary]: Arbitrary[Decoder[A]] =
    Arbitrary(Arbitrary.arbitrary[String => Option[A]].map { f =>
      new Decoder[A] {
        def decode(text: String): Either[CodecError, A] = f(text).toRight(CodecError("refused"))
      }
    })

  private implicit def arbitraryCodec[A: Arbitrary](implicit show: Arbitrary[A => String]): Arbitrary[Codec[A]] =
    Arbitrary(for { e <- arbitraryEncoder[A].arbitrary; d <- arbitraryDecoder[A].arbitrary } yield {
      new Codec[A] {
        def encode(value: A): String = e.encode(value)
        def decode(text: String): Either[CodecError, A] = d.decode(text)
      }
    })

  private def samples[A: Arbitrary]: List[A] = Gen.listOfN(5, Arbitrary.arbitrary[A]).sample.getOrElse(Nil)

  private implicit def eqEncoder[A: Arbitrary]: Eq[Encoder[A]] = {
    val values = samples[A]
    Eq.instance((l, r) => values.map(l.encode) == values.map(r.encode))
  }

  private implicit def eqDecoder[A: Eq]: Eq[Decoder[A]] =
    Eq.instance((l, r) => texts.map(l.decode) === texts.map(r.decode))

  private implicit def eqCodec[A: Arbitrary: Eq]: Eq[Codec[A]] =
    Eq.instance((l, r) => eqEncoder[A].eqv(l, r) && eqDecoder[A].eqv(l, r))

  checkAll("Encoder", ContravariantTests[Encoder].contravariant[Int, Int, Int])
  checkAll("Decoder", FunctorTests[Decoder].functor[Int, Int, Int])
  checkAll("Codec", InvariantTests[Codec].invariant[Int, Int, Int])

  test("a codec is taken where only one side is asked for") {
    val encoder: Encoder[Int] = Codec.int
    val decoder: Decoder[Int] = Codec.int
    assertEquals(decoder.decode(encoder.encode(42)), Right(42))
  }

  test("a decoder maps what it read and keeps what it refused") {
    val doubled = (Codec.int: Decoder[Int]).map(_ * 2)
    assertEquals((doubled.decode("21"), doubled.decode("x").isLeft), (Right(42), true))
  }

  test("an encoder writes a value through the function it was given") {
    val lengths = (Codec.int: Encoder[Int]).contramap[String](_.length)
    assertEquals(lengths.encode("abc"), "3")
  }
}
