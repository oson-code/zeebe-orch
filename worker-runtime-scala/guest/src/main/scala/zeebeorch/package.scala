package zeebeorch

/** Turns a case class into JSON and back: `case class Payment(sum: Long) derives ReadWriter`. */
type ReadWriter[T] = Json.ReadWriter[T]
val ReadWriter: Json.ReadWriter.type = Json.ReadWriter
type Reader[T] = Json.Reader[T]
type Writer[T] = Json.Writer[T]

/** Finishes the job without variables. */
def complete(): Answer = Answer.complete("{}", None)

/** Finishes the job. The fields of the value become process variables. */
def complete[T: Writer](variables: T, businessId: Option[String] = None): Answer = Answer.complete(Json.write(variables), businessId)

/** Reports a technical failure. Without `retries`, one retry is used up. */
def fail(reason: String, retries: Option[Int] = None, backoffMs: Option[Long] = None): Answer = Answer.fail(reason, retries, backoffMs)

/** Ends the job in an error event of the process. */
def bpmnError(code: String, message: String = "", variables: ujson.Obj = ujson.Obj()): Answer = Answer.error(code, message, variables)

/** For user task listeners: refuses the change. */
def deny(reason: String): Answer = Answer.deny(reason)

/** For user task listeners: accepts the task with changes. */
def correct(corrections: TaskCorrections): Answer = Answer.correct(corrections)

/** For ad-hoc sub-processes: names the elements to start. */
def activate(elements: Seq[Activation], conditionFulfilled: Boolean = false, cancelOthers: Boolean = false): Answer = Answer.activate(elements, conditionFulfilled, cancelOthers)
