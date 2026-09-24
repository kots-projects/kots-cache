package kots.cache.redis

final class NamespaceSuite extends munit.FunSuite {

  test("a plain name parses") {
    assertEquals(Namespace.parse("app").map(_.value), Right("app"))
  }

  test("a nested namespace is rejected") {
    assert(Namespace.parse("app:tenantB").isLeft)
  }

  test("an empty namespace is rejected") {
    assert(Namespace.parse("").isLeft)
  }

  test("glob characters are rejected") {
    List("a*", "a?", "a[b]", "a\\b").foreach(n => assert(Namespace.parse(n).isLeft, n))
  }

  test("the cache takes a parsed namespace, not a string") {
    assert(compileErrors("""RedisCache.of[cats.effect.IO, String, Int](null, kots.cache.Codec.string, kots.cache.Codec.int, "app", None)""").nonEmpty)
  }
}
