package zeebeorch.internal

import zeebeorch.HostError

/** Asks the host to do something. One question at a time, whichever thread asks. */
private[zeebeorch] final class Host(lines: Lines):

  private var running = false
  private var changeCount = 0
  private var doubt: Option[String] = None

  /** How many calls went out that may have changed something. */
  def changes: Int = synchronized(changeCount)

  /** The last call whose outcome is unknown. */
  def inDoubt: Option[String] = synchronized(doubt)

  def begin(): Unit = synchronized { running = true; changeCount = 0; doubt = None }

  /** Threads that outlive their job cannot reach anything any more. */
  def end(): Unit = synchronized { running = false }

  def ask(operation: String, arguments: ujson.Value, changes: Boolean = false): ujson.Value = ask(operation, ujson.write(arguments), changes)

  def ask(operation: String, argumentsJson: String): ujson.Value = ask(operation, argumentsJson, false)

  private def ask(operation: String, argumentsJson: String, changes: Boolean): ujson.Value = synchronized:
    if !running then throw HostError("NoJob", "this can only be used while a job is running", false, None)
    lines.write(LineKind.Call, s"""{"operation":${ujson.write(operation)},"arguments":$argumentsJson}""")
    val answer = ujson.read(lines.read(LineKind.Reply))
    val ok = answer("ok").bool
    val unknown = answer.obj.get("outcomeUnknown").exists(_.boolOpt.contains(true))
    if changes && (ok || unknown) then changeCount += 1
    if ok then answer("value")
    else
      val message = answer("message").str
      if unknown then doubt = Some(message)
      throw HostError(answer("type").str, message, unknown, answer.obj.get("status").flatMap(_.numOpt).map(_.toInt))
