package uz.osoncode.zeebeorch.runtime.scala.library;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * A third-party library.
 *
 * @param name     its file name, such as {@code cats-core_3-2.13.0.jar}.
 * @param checksum the SHA-256 of its content.
 */
public record Library(String name, String checksum, byte[] content) {

    static Library of(String name, byte[] content) {
        try {
            return new Library(name, HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content)), content);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("every Java runtime has SHA-256", e);
        }
    }

    @Override
    public String toString() {
        return name;
    }
}
