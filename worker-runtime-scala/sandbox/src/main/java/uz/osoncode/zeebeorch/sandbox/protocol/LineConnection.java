package uz.osoncode.zeebeorch.sandbox.protocol;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import uz.osoncode.zeebeorch.sandbox.enums.LineKind;

/** Reads and writes lines. One thread may read while another writes. */
public final class LineConnection implements Closeable {

    /** Large enough for the variables of a job and for an archive, but not for filling the memory. */
    private static final int MAX_LINE = 64 * 1024 * 1024;
    private static final int BUFFER = 64 * 1024;

    private final InputStream in;
    private final OutputStream out;
    private final Closeable whole;

    public LineConnection(InputStream in, OutputStream out, Closeable whole) {
        this.in = new BufferedInputStream(in, BUFFER);
        this.out = out;
        this.whole = whole;
    }

    public static LineConnection of(SocketChannel channel) {
        return new LineConnection(new ChannelInput(channel), new ChannelOutput(channel), channel);
    }

    /**
     * @return the next line, or empty at the end.
     * @throws IOException also when the other side does not keep to the form.
     */
    public Optional<Line> read() throws IOException {
        int letter = in.read();
        if (letter < 0) {
            return Optional.empty();
        }
        LineKind kind = LineKind.of(letter).orElseThrow(() -> new IOException("a line of an unknown kind"));
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        for (int next = in.read(); next != '\n'; next = in.read()) {
            if (next < 0) {
                return Optional.empty();
            }
            if (body.size() >= MAX_LINE) {
                throw new IOException("a line is too long");
            }
            body.write(next);
        }
        return Optional.of(new Line(kind, body.toString(StandardCharsets.UTF_8)));
    }

    public synchronized void write(Line line) throws IOException {
        byte[] body = line.body().getBytes(StandardCharsets.UTF_8);
        byte[] bytes = new byte[body.length + 2];
        bytes[0] = (byte) line.kind().letter();
        System.arraycopy(body, 0, bytes, 1, body.length);
        bytes[bytes.length - 1] = '\n';
        out.write(bytes);
        out.flush();
    }

    @Override
    public void close() throws IOException {
        whole.close();
    }

    /** The streams of the JDK let reading block writing, so these go to the channel directly. */
    @RequiredArgsConstructor
    private static final class ChannelInput extends InputStream {

        private final SocketChannel channel;

        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            return read(one, 0, 1) < 0 ? -1 : one[0] & 0xff;
        }

        @Override
        public int read(byte[] target, int offset, int length) throws IOException {
            return channel.read(ByteBuffer.wrap(target, offset, length));
        }
    }

    @RequiredArgsConstructor
    private static final class ChannelOutput extends OutputStream {

        private final SocketChannel channel;

        @Override
        public void write(int value) throws IOException {
            write(new byte[] {(byte) value});
        }

        @Override
        public void write(byte[] source, int offset, int length) throws IOException {
            ByteBuffer bytes = ByteBuffer.wrap(source, offset, length);
            while (bytes.hasRemaining()) {
                channel.write(bytes);
            }
        }
    }
}
