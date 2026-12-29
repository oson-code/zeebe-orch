package zeebeorch.internal

import java.io.{ByteArrayOutputStream, OutputStream}
import zeebeorch.HostError

/** Turns what the code prints into log lines. */
private[zeebeorch] final class LogStream(host: Host, level: String) extends OutputStream:

  private val line = ByteArrayOutputStream()

  override def write(byte: Int): Unit = synchronized:
    if byte == '\n' then send() else line.write(byte)

  private def send(): Unit =
    val text = line.toString("UTF-8")
    line.reset()
    try host.ask("log", ujson.Obj("level" -> level, "message" -> text))
    // printed outside of a job; there is nobody to tell
    catch case _: HostError => ()
