/** What a new worker starts with. */
export const EXAMPLES = {
  JAVASCRIPT: `export default async function (job, ctx) {
  const { amount } = job.variables

  // runs at most once, even when the job runs again
  const receipt = await ctx.once('charge', async () => {
    const answer = await ctx.http.post('https://payments.example.com/charges', {
      json: { amount },
      headers: { Authorization: ctx.secrets.API_KEY, 'Idempotency-Key': job.idempotencyKey },
    })
    return answer.json().id
  })

  return ctx.complete({ receipt })
}
`,
  SCALA: `import zeebeorch.*

case class Payment(amount: BigDecimal) derives ReadWriter
case class Result(receipt: String) derives ReadWriter

object Charge extends Worker:
  def handle(job: Job, ctx: Ctx): Answer =
    val payment = job.as[Payment]

    // runs at most once, even when the job runs again
    val receipt = ctx.once("charge"):
      val answer = ctx.http.post(
        "https://payments.example.com/charges",
        json = payment,
        headers = Map("Authorization" -> ctx.secrets("API_KEY"), "Idempotency-Key" -> job.idempotencyKey)
      )
      answer.json("id").str

    complete(Result(receipt))
`,
}

/** How libraries are named in each language. */
export const LIBRARY_EXAMPLES = {
  JAVASCRIPT: { name: 'date-fns', version: '4.1.0' },
  SCALA: { name: 'org.typelevel::cats-core', version: '2.13.0' },
}

export const DEFAULT_LIMITS = { timeoutSeconds: 60, cpuSeconds: 10, heapMb: 128, outputKb: 64, concurrency: 4 }
