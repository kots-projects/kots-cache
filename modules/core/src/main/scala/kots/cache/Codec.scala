package kots.cache

import cats.{Contravariant, Functor, Invariant}

/** Writes a typed value as its text form. */
trait Encoder[-A] {
  def encode(value: A): String
}

/** Reads a typed value from its text form; reading is a parse. */
trait Decoder[+A] {
  def decode(text: String): Either[CodecError, A]
}

/** Codec between a typed value and its text form; decoding is a parse. */
trait Codec[A] extends Encoder[A] with Decoder[A]

object Encoder {

  implicit val contravariant: Contravariant[Encoder] =
    new Contravariant[Encoder] {
      def contramap[A, B](fa: Encoder[A])(f: B => A): Encoder[B] =
        new Encoder[B] {
          def encode(value: B): String = fa.encode(f(value))
        }
    }
}

object Decoder {

  implicit val functor: Functor[Decoder] =
    new Functor[Decoder] {
      def map[A, B](fa: Decoder[A])(f: A => B): Decoder[B] =
        new Decoder[B] {
          def decode(text: String): Either[CodecError, B] = fa.decode(text).map(f)
        }
    }
}

/** Decode failure; the description never carries input contents. */
final case class CodecError(description: String)

object Codec {

  implicit val invariant: Invariant[Codec] =
    new Invariant[Codec] {
      def imap[A, B](fa: Codec[A])(f: A => B)(g: B => A): Codec[B] =
        new Codec[B] {
          def encode(value: B): String = fa.encode(g(value))
          def decode(text: String): Either[CodecError, B] = fa.decode(text).map(f)
        }
    }

  val string: Codec[String] =
    new Codec[String] {
      def encode(value: String): String = value
      def decode(text: String): Either[CodecError, String] = Right(text)
    }

  val int: Codec[Int] =
    new Codec[Int] {
      def encode(value: Int): String = value.toString
      def decode(text: String): Either[CodecError, Int] =
        text.toIntOption.toRight(CodecError("not a base-10 int"))
    }
}
