package zeebeorch.internal

import java.io.{EOFException, FileDescriptor, FileOutputStream, InputStream, PrintStream, PrintWriter, StringWriter}
import java.lang.reflect.InvocationTargetException
import scala.util.control.NonFatal
import zeebeorch.*

/** The program that runs one version, one job after the other. */
private[zeebeorch] object Main:

  /** Names the worker class in the archive. */
  val WorkerFile = "META-INF/zeebe-orch-worker"

  private val MaxStack = 4000

  def main(args: Array[String]): Unit =
    val lines = Lines(System.in, FileOutputStream(FileDescriptor.out))
    val host = Host(lines)
    // printing must not disturb the conversation with the sandbox
    System.setIn(InputStream.nullInputStream())
    System.setOut(PrintStream(LogStream(host, "INFO"), true, "UTF-8"))
    System.setErr(PrintStream(LogStream(host, "ERROR"), true, "UTF-8"))
    load() match
      case Left(problem) => lines.write(LineKind.Broken, ujson.write(ujson.Str(problem)))
      case Right(worker) =>
        lines.write(LineKind.Ready, "")
        try while true do lines.write(LineKind.Done, run(worker, host, ujson.read(lines.read(LineKind.Job))).json)
        catch case _: EOFException => ()
    // threads that the code left behind must not keep the program alive
    Runtime.getRuntime.halt(0)

  private def load(): Either[String, Worker] =
    try
      val loader = getClass.getClassLoader
      val name = String(loader.getResourceAsStream(WorkerFile).readAllBytes(), "UTF-8").trim
      val found = Class.forName(name, true, loader)
      Right((if name.endsWith("$") then found.getField("MODULE$").get(null) else found.getConstructor().newInstance()).asInstanceOf[Worker])
    catch
      case error: (ExceptionInInitializerError | InvocationTargetException) if error.getCause != null => Left(s"the worker cannot be created: ${stackOf(error.getCause)}")
      case error: (LinkageError | Exception) => Left(s"the worker cannot be created: ${stackOf(error)}")

  private def run(worker: Worker, host: Host, request: ujson.Value): Answer =
    host.begin()
    try
      val job = Job(request("job"), request("variables").str)
      val answer = worker.handle(job, Ctx(host, request("secrets").obj.view.mapValues(_.str).toMap))
      if answer == null then complete() else answer
    catch
      case error: BpmnError => bpmnError(error.code, error.getMessage, error.variables)
      case error: OutcomeUnknown => Answer.unknown(error.getMessage)
      case error: HostError if error.outcomeUnknown => Answer.unknown(error.getMessage)
      // code that did not deal with a call that may have happened must not simply run again
      case error: (LinkageError | StackOverflowError | NotImplementedError) => failed(host, error)
      case NonFatal(error) => failed(host, error)
    finally host.end()

  private def failed(host: Host, error: Throwable): Answer =
    host.inDoubt match
      case Some(doubt) => Answer.unknown(s"$doubt. Then the code failed: $error")
      case None => fail(stackOf(error))

  private def stackOf(error: Throwable): String =
    val text = StringWriter()
    error.printStackTrace(PrintWriter(text, true))
    text.toString.take(MaxStack)
