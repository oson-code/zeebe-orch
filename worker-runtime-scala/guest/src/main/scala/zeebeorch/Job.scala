package zeebeorch

/** The job. */
final class Job private[zeebeorch] (json: ujson.Value, variablesJson: String):

  val key: String = json("key").str
  val jobType: String = json("type").str
  val environment: String = json("environment").str
  val tenantId: String = json("tenantId").str

  /** 1 for the first run. */
  val attempt: Int = json("attempt").num.toInt

  /** The same in every run of this job. Pass it to other systems, so that they can recognise a repetition. */
  val idempotencyKey: String = json("idempotencyKey").str

  /** The custom headers of the BPMN element. */
  val headers: Map[String, String] = json.obj.get("headers").filterNot(_.isNull).map(_.obj.view.mapValues(_.str).toMap).getOrElse(Map.empty)

  /** Everything else, such as `processInstanceKey`, `elementId` and `retries`. */
  val details: ujson.Value = json.obj.getOrElse("details", ujson.Obj())

  /** The process variables. Numbers above 2^53 lose digits here; read those with `as`. */
  lazy val variables: ujson.Obj = ujson.read(variablesJson).asInstanceOf[ujson.Obj]

  /** Reads the variables into a case class. */
  def as[T: Reader]: T = Json.read[T](variablesJson)
