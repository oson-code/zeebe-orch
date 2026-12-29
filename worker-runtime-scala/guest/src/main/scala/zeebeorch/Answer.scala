package zeebeorch

/** Changes to a user task. What is `None` stays as it is. */
final case class TaskCorrections(
    assignee: Option[String] = None,
    dueDate: Option[String] = None,
    followUpDate: Option[String] = None,
    candidateUsers: Option[Seq[String]] = None,
    candidateGroups: Option[Seq[String]] = None,
    priority: Option[Int] = None
)

/** An element of an ad-hoc sub-process to start. */
final case class Activation(elementId: String, variables: ujson.Obj = ujson.Obj())

/** What to tell the process about a job. Made by `complete`, `fail`, `bpmnError`, `deny`, `correct` and `activate`. */
final class Answer private (private[zeebeorch] val json: String)

private[zeebeorch] object Answer:

  def complete(variables: String, businessId: Option[String]): Answer =
    // the work is done by now, so the job must not simply run again
    if !variables.startsWith("{") then unknown("the worker returned something that has no fields, so it cannot become variables")
    // put in as text, because the JSON tree would round very large numbers
    else Answer(s"""{"type":"complete","completion":{"variables":$variables${businessId.map(id => s""","businessId":${ujson.write(id)}""").getOrElse("")}}}""")

  def fail(reason: String, retries: Option[Int], backoffMs: Option[Long]): Answer =
    of("fail", "failure", fields("errorMessage" -> Some(ujson.Str(reason)), "retries" -> retries.map(ujson.Num(_)), "retryBackoffMs" -> backoffMs.map(ms => ujson.Num(ms.toDouble))))

  def error(code: String, message: String, variables: ujson.Obj): Answer =
    of("error", "error", ujson.Obj("errorCode" -> code, "errorMessage" -> message, "variables" -> variables))

  def deny(reason: String): Answer = completion("taskResult", ujson.Obj("denied" -> true, "deniedReason" -> reason))

  def correct(to: TaskCorrections): Answer =
    val list = (values: Seq[String]) => ujson.Arr.from(values.map(ujson.Str(_)))
    completion("taskResult", ujson.Obj("corrections" -> fields(
      "assignee" -> to.assignee.map(ujson.Str(_)), "dueDate" -> to.dueDate.map(ujson.Str(_)), "followUpDate" -> to.followUpDate.map(ujson.Str(_)),
      "candidateUsers" -> to.candidateUsers.map(list), "candidateGroups" -> to.candidateGroups.map(list), "priority" -> to.priority.map(ujson.Num(_))
    )))

  def activate(elements: Seq[Activation], conditionFulfilled: Boolean, cancelOthers: Boolean): Answer =
    completion("adHocResult", ujson.Obj(
      "activateElements" -> ujson.Arr.from(elements.map(element => ujson.Obj("elementId" -> element.elementId, "variables" -> element.variables))),
      "completionConditionFulfilled" -> conditionFulfilled, "cancelRemainingInstances" -> cancelOthers
    ))

  /** Nobody knows what happened. Code says this by throwing `OutcomeUnknown`. */
  def unknown(message: String): Answer = Answer(ujson.write(ujson.Obj("type" -> "unknown", "message" -> message)))

  private def completion(name: String, value: ujson.Value): Answer = of("complete", "completion", ujson.Obj(name -> value))

  private def of(kind: String, name: String, value: ujson.Value): Answer = Answer(ujson.write(ujson.Obj("type" -> kind, name -> value)))

  private def fields(values: (String, Option[ujson.Value])*): ujson.Obj =
    val result = ujson.Obj()
    for (name, value) <- values; found <- value do result(name) = found
    result
