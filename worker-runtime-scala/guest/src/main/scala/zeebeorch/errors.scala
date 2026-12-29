package zeebeorch

/** Throw this to end the job in an error event of the process. */
class BpmnError(val code: String, message: String = "", val variables: ujson.Obj = ujson.Obj()) extends RuntimeException(message)

/** Throw this inside `ctx.once` when the step certainly did not happen, so that a later run may try again. */
class StepNotDone(message: String, cause: Throwable = null) extends RuntimeException(message, cause)

/** Throw this when nobody can tell what happened. The job is then held for a person. */
class OutcomeUnknown(message: String, cause: Throwable = null) extends RuntimeException(message, cause)

/** Something asked of `ctx` did not work.
  *
  * @param kind           a short name, such as `HttpRefused`.
  * @param outcomeUnknown whether something may have happened outside.
  * @param status         the HTTP status, if there was one.
  */
class HostError(val kind: String, message: String, val outcomeUnknown: Boolean, val status: Option[Int]) extends RuntimeException(message)
