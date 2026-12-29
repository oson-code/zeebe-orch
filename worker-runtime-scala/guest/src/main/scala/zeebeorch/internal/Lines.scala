package zeebeorch.internal

import java.io.{BufferedInputStream, ByteArrayOutputStream, EOFException, InputStream, OutputStream}
import java.nio.charset.StandardCharsets.UTF_8

/** What a line is about. Its first letter says so. The sandbox knows the same letters. */
private[zeebeorch] enum LineKind(val letter: Char):
  case Job extends LineKind('J')
  case Reply extends LineKind('R')
  case Ready extends LineKind('K')
  case Broken extends LineKind('F')
  case Call extends LineKind('C')
  case Done extends LineKind('D')

/** Lines of JSON between this program and the sandbox. */
private[zeebeorch] final class Lines(in: InputStream, out: OutputStream):

  private val source = BufferedInputStream(in, 65536)

  /** Reads the next line, which has to be of this kind. */
  def read(kind: LineKind): String =
    val line = ByteArrayOutputStream()
    var next = source.read()
    while next != '\n' do
      if next < 0 then throw EOFException()
      line.write(next)
      next = source.read()
    val text = line.toString(UTF_8)
    if text.isEmpty || text.head != kind.letter then throw IllegalStateException("the sandbox sent something unexpected")
    text.tail

  def write(kind: LineKind, body: String): Unit = synchronized:
    out.write(s"${kind.letter}$body\n".getBytes(UTF_8))
    out.flush()
