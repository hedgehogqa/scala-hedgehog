package hedgehog.sbt

object TestClassLoader {

  /** Scala.js and Scala Native look up classes without a class loader, so they ignore this value. */
  def get: ClassLoader =
    null
}
