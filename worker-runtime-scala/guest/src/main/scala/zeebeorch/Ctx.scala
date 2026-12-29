package zeebeorch

import java.util.Base64
import zeebeorch.internal.Host

/** What a worker can use. There is no other way out: the code has no network and no files.
  *
  * @param secrets the secrets of this version by name.
  */
final class Ctx private[zeebeorch] (host: Host, val secrets: Map[String, String]):

  val http: Http = Http(host)
  val camunda: Camunda = Camunda(host)
  val log: Log = Log(host)

  /** Does a step that must happen once, such as charging a card. When the job is run again, a finished step is skipped and its
    * stored result returned.
    *
    * @param name unique within the job, and the same in every run.
    */
  def once[T: ReadWriter](name: String)(step: => T): T =
    val start = host.ask("once.begin", ujson.Obj("name" -> name))
    if start("alreadyDone").bool then Json.read[T](start.obj.getOrElse("result", ujson.Null))
    else
      val changesBefore = host.changes
      val result =
        try step
        catch
          case error: StepNotDone => notDone(name, error)
          case error: HostError if !error.outcomeUnknown && host.changes == changesBefore => notDone(name, error)
          case error: Exception => throw OutcomeUnknown(s"the step \"$name\" was started, but nobody knows whether it happened: ${error.getMessage}", error)
      host.ask("once.finish", s"""{"name":${ujson.write(name)},"result":${Json.write(result)}}""")
      result

  /** Whether the job is not wanted any more, for example because its process was cancelled. */
  def cancelled: Boolean = host.ask("cancelled", ujson.Obj()).bool

  /** Changes the retries or priority of the job. */
  def change(retries: Option[Int] = None, priority: Option[Int] = None): Unit =
    val request = ujson.Obj()
    retries.foreach(count => request("retries") = count)
    priority.foreach(value => request("priority") = value)
    host.ask("change", request)

  private def notDone(name: String, error: Exception): Nothing =
    host.ask("once.release", ujson.Obj("name" -> name))
    throw error

/** An HTTP answer. A status like 404 is an answer, not an exception. */
final case class HttpAnswer(status: Int, headers: Map[String, String], body: String):

  def ok: Boolean = status >= 200 && status < 300

  def json: ujson.Value = ujson.read(body)

  def as[T: Reader]: T = Json.read[T](body)

  /** The content of a call made with `binary = true`. */
  def bytes: Array[Byte] = Base64.getDecoder.decode(body)

/** Calls the hosts that this version may reach. */
final class Http private[zeebeorch] (host: Host):

  def get(url: String, headers: Map[String, String] = Map.empty, query: Map[String, String] = Map.empty, timeoutMs: Option[Int] = None, binary: Boolean = false): HttpAnswer =
    send("GET", url, None, headers, query, timeoutMs, binary)

  def post[T: Writer](url: String, json: T, headers: Map[String, String] = Map.empty, query: Map[String, String] = Map.empty, timeoutMs: Option[Int] = None): HttpAnswer =
    sendJson("POST", url, json, headers, query, timeoutMs)

  def put[T: Writer](url: String, json: T, headers: Map[String, String] = Map.empty, query: Map[String, String] = Map.empty, timeoutMs: Option[Int] = None): HttpAnswer =
    sendJson("PUT", url, json, headers, query, timeoutMs)

  def patch[T: Writer](url: String, json: T, headers: Map[String, String] = Map.empty, query: Map[String, String] = Map.empty, timeoutMs: Option[Int] = None): HttpAnswer =
    sendJson("PATCH", url, json, headers, query, timeoutMs)

  def delete(url: String, headers: Map[String, String] = Map.empty, query: Map[String, String] = Map.empty, timeoutMs: Option[Int] = None): HttpAnswer =
    send("DELETE", url, None, headers, query, timeoutMs, false)

  /** Sends anything, such as a form or a file. */
  def send(method: String, url: String, body: Option[Array[Byte]], headers: Map[String, String] = Map.empty, query: Map[String, String] = Map.empty, timeoutMs: Option[Int] = None, binary: Boolean = false): HttpAnswer =
    val request = ujson.Obj("method" -> method, "url" -> withQuery(url, query), "headers" -> ujson.Obj.from(headers.view.mapValues(ujson.Str(_))), "base64" -> binary)
    body.foreach(bytes => request("bodyBase64") = Base64.getEncoder.encodeToString(bytes))
    timeoutMs.foreach(ms => request("timeoutMs") = ms)
    val answer = host.ask("http", request, changes = !Set("GET", "HEAD", "OPTIONS").contains(method.toUpperCase))
    HttpAnswer(answer("status").num.toInt, answer("headers").obj.view.mapValues(_.str).toMap, answer("body").str)

  private def sendJson[T: Writer](method: String, url: String, json: T, headers: Map[String, String], query: Map[String, String], timeoutMs: Option[Int]): HttpAnswer =
    val typed = if headers.keysIterator.exists(_.equalsIgnoreCase("content-type")) then headers else headers + ("content-type" -> "application/json")
    send(method, url, Some(Json.write(json).getBytes("UTF-8")), typed, query, timeoutMs)

  private def withQuery(url: String, query: Map[String, String]): String =
    if query.isEmpty then url
    else
      val encode = (text: String) => java.net.URLEncoder.encode(text, "UTF-8").replace("+", "%20")
      query.map((name, value) => s"${encode(name)}=${encode(value)}").mkString(url + (if url.contains("?") then "&" else "?"), "&", "")

/** Calls Camunda's REST API with the permissions of this version. Paths are those of Camunda's documentation, without `/v2`. */
final class Camunda private[zeebeorch] (host: Host):

  def get(path: String): ujson.Value = host.ask("camunda", ujson.Obj("method" -> "GET", "path" -> path))

  /** For searches, which are POST calls that change nothing. */
  def search(path: String, body: ujson.Value = ujson.Obj()): ujson.Value = host.ask("camunda", ujson.Obj("method" -> "POST", "path" -> path, "body" -> body, "search" -> true))

  def post(path: String, body: ujson.Value = ujson.Obj(), idempotencyKey: Option[String] = None): ujson.Value = command("POST", path, body, idempotencyKey)

  def put(path: String, body: ujson.Value = ujson.Obj(), idempotencyKey: Option[String] = None): ujson.Value = command("PUT", path, body, idempotencyKey)

  def patch(path: String, body: ujson.Value = ujson.Obj(), idempotencyKey: Option[String] = None): ujson.Value = command("PATCH", path, body, idempotencyKey)

  def delete(path: String, idempotencyKey: Option[String] = None): ujson.Value = command("DELETE", path, ujson.Null, idempotencyKey)

  private def command(method: String, path: String, body: ujson.Value, idempotencyKey: Option[String]): ujson.Value =
    val request = ujson.Obj("method" -> method, "path" -> path, "body" -> body)
    idempotencyKey.foreach(key => request("idempotencyKey") = key)
    host.ask("camunda", request, changes = true)

/** Writes to the log. Secret values are hidden there. */
final class Log private[zeebeorch] (host: Host):

  def debug(message: String, data: ujson.Value = ujson.Null): Unit = write("DEBUG", message, data)
  def info(message: String, data: ujson.Value = ujson.Null): Unit = write("INFO", message, data)
  def warn(message: String, data: ujson.Value = ujson.Null): Unit = write("WARN", message, data)
  def error(message: String, data: ujson.Value = ujson.Null): Unit = write("ERROR", message, data)

  private def write(level: String, message: String, data: ujson.Value): Unit = host.ask("log", ujson.Obj("level" -> level, "message" -> message, "data" -> data))
