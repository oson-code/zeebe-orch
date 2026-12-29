package zeebeorch.compiler

import dotty.tools.dotc.Driver
import dotty.tools.dotc.core.Contexts.Context
import dotty.tools.dotc.interfaces.Diagnostic
import dotty.tools.dotc.reporting.{Diagnostic as Message, MessageRendering, Reporter}
import java.io.{ByteArrayInputStream, ByteArrayOutputStream}
import java.net.URLClassLoader
import java.nio.file.{Files, Path}
import java.util.jar.{JarEntry, JarInputStream, JarOutputStream}
import scala.collection.mutable
import zeebeorch.Worker

/** @param archive the compiled worker, or nothing after a failure. */
final case class Compiled(archive: Option[Array[Byte]], log: String)

/** Compiles the code of a worker in a folder. */
final class Compiler(folder: Path):

  private val WorkerFile = "META-INF/zeebe-orch-worker"

  def compile(source: String): Compiled =
    val file = folder.resolve("Worker.scala")
    val output = folder.resolve("worker.jar")
    Files.writeString(file, source)
    val messages = Messages()
    val result = Driver().process(Array("-classpath", System.getProperty("java.class.path"), "-d", output.toString, "-color:never", "-deprecation", "-feature", file.toString), messages, null)
    if result.hasErrors then Compiled(None, messages.text)
    else
      workersIn(output) match
        case Seq(worker) => Compiled(Some(withWorker(Files.readAllBytes(output), worker)), messages.text)
        case Seq() => Compiled(None, "There is no worker in the code. Write: object MyWorker extends Worker")
        case several => Compiled(None, several.map(_.stripSuffix("$")).sorted.mkString("The code has more than one worker, but a version runs only one: ", ", ", ""))

  private def workersIn(archive: Path): Seq[String] =
    val loader = URLClassLoader(Array(archive.toUri.toURL), getClass.getClassLoader)
    val names = entriesOf(Files.readAllBytes(archive)).map(_._1).filter(_.endsWith(".class")).map(_.stripSuffix(".class").replace('/', '.'))
    // looked at without running anything in them
    try names.filter(name => isWorker(Class.forName(name, false, loader)))
    finally loader.close()

  private def isWorker(found: Class[?]): Boolean =
    classOf[Worker].isAssignableFrom(found) && !java.lang.reflect.Modifier.isAbstract(found.getModifiers) &&
      (found.getName.endsWith("$") && found.getFields.exists(_.getName == "MODULE$") || found.getConstructors.exists(_.getParameterCount == 0))

  private def withWorker(archive: Array[Byte], worker: String): Array[Byte] =
    val bytes = ByteArrayOutputStream()
    val out = JarOutputStream(bytes)
    for (name, content) <- entriesOf(archive) :+ (WorkerFile -> worker.getBytes("UTF-8")) do
      out.putNextEntry(JarEntry(name))
      out.write(content)
      out.closeEntry()
    out.close()
    bytes.toByteArray

  private def entriesOf(archive: Array[Byte]): Seq[(String, Array[Byte])] =
    val in = JarInputStream(ByteArrayInputStream(archive))
    Iterator.continually(in.getNextJarEntry).takeWhile(_ != null).filterNot(_.isDirectory).map(entry => entry.getName -> in.readAllBytes()).toSeq

/** Collects the compiler's messages as text. */
private final class Messages extends Reporter, MessageRendering:

  private val lines = mutable.ListBuffer.empty[String]

  def text: String = lines.mkString("\n")

  override def doReport(message: Message)(using Context): Unit =
    val level = message.level match
      case Diagnostic.ERROR => "error"
      case Diagnostic.WARNING => "warning"
      case _ => "note"
    val place = if message.pos.exists then s"Worker.scala:${message.pos.line + 1}:${message.pos.column + 1}: " else ""
    val shown = if message.pos.exists then s"\n    ${message.pos.lineContent.stripTrailing}\n    ${" " * message.pos.column}^" else ""
    lines += s"$place$level: ${message.message}$shown"
