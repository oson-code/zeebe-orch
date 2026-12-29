package zeebeorch.compiler

import java.io.{ByteArrayOutputStream, FileDescriptor, FileOutputStream, InputStream, OutputStream, PrintStream}
import java.nio.file.{Files, Path}
import java.util.Base64
import zeebeorch.internal.{LineKind, Lines}

/** Compiles one worker. Each worker gets a new program, because macros of its author run in here. */
object Main:

  def main(args: Array[String]): Unit =
    val lines = Lines(System.in, FileOutputStream(FileDescriptor.out))
    System.setIn(InputStream.nullInputStream())
    val quiet = PrintStream(OutputStream.nullOutputStream())
    System.setOut(quiet)
    System.setErr(quiet)
    lines.write(LineKind.Ready, "")
    val source = ujson.read(lines.read(LineKind.Job))("source").str
    val result = Compiler(Path.of("").toAbsolutePath).compile(source)
    lines.write(LineKind.Done, ujson.write(ujson.Obj(
      "artifact" -> result.archive.fold(ujson.Null)(bytes => ujson.Str(Base64.getEncoder.encodeToString(bytes))), "log" -> result.log
    )))
    Runtime.getRuntime.halt(0)
