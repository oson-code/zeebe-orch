package zeebeorch

import upickle.core.Visitor

/** JSON as Camunda uses it. The usual settings of upickle would write large and exact numbers as text, and leave out fields that
  * equal their default value.
  */
object Json extends upickle.AttributeTagged:

  override def serializeDefaults: Boolean = true

  override implicit val LongWriter: Writer[Long] = number(_.toString)
  override implicit val BigIntWriter: Writer[BigInt] = number(_.toString)
  override implicit val BigDecimalWriter: Writer[BigDecimal] = number(_.bigDecimal.toPlainString)
  override implicit val BigIntReader: Reader[BigInt] = numberOrText(BigInt(_))
  override implicit val BigDecimalReader: Reader[BigDecimal] = numberOrText(BigDecimal(_))

  private def number[T](digits: T => String): Writer[T] = new Writer[T]:
    def write0[V](out: Visitor[?, V], value: T): V =
      val text = digits(value)
      out.visitFloat64StringParts(text, text.indexOf('.'), -1, -1)

  private def numberOrText[T](parse: String => T): Reader[T] = new SimpleReader[T]:
    override def expectedMsg = "expected a number"
    override def visitString(text: CharSequence, index: Int): T = parse(text.toString)
    override def visitFloat64StringParts(text: CharSequence, decimal: Int, exponent: Int, index: Int): T = parse(text.toString)
    override def visitInt32(value: Int, index: Int): T = parse(value.toString)
    override def visitInt64(value: Long, index: Int): T = parse(value.toString)
    override def visitFloat64(value: Double, index: Int): T = parse(java.math.BigDecimal.valueOf(value).stripTrailingZeros.toPlainString)
