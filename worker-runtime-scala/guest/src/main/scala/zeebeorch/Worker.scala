package zeebeorch

/** The code of a worker. Write one object or class that extends this.
  *
  * {{{
  * import zeebeorch.*
  *
  * case class Payment(sum: Long, account: String) derives ReadWriter
  * case class Receipt(id: String) derives ReadWriter
  *
  * object ChargeCard extends Worker:
  *   def handle(job: Job, ctx: Ctx): Answer =
  *     val payment = job.as[Payment]
  *     val receipt = ctx.once("charge"):
  *       ctx.http.post("https://pay.example.com/charges", json = payment).as[Receipt]
  *     complete(receipt)
  * }}}
  *
  * The same object handles many jobs, also after each other in time, so keep nothing about a job in fields.
  */
trait Worker:
  def handle(job: Job, ctx: Ctx): Answer
