import zeebeorch.*

case class Request(customer: String, orderId: String, receipt: String, places: Seq[String]) derives ReadWriter
case class Variables(confirmRequest: Request) derives ReadWriter

object Confirm extends Worker:
  def handle(job: Job, ctx: Ctx): Answer =
    val request = job.as[Variables].confirmRequest
    if request.customer.isBlank then
      throw BpmnError("LETTER_REFUSED", "The customer has no name", ujson.Obj("errorCode" -> "LETTER_REFUSED", "errorMessage" -> "The customer has no name"))
    complete(ujson.Obj("letter" -> s"Dear ${request.customer}, order ${request.orderId} with ${request.places.size} items is on its way. Paid with ${request.receipt}."))
