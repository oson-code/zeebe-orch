package uz.osoncode.zeebeorch.sandbox.protocol;

import java.text.MessageFormat;
import uz.osoncode.zeebeorch.sandbox.enums.LineKind;

/**
 * One line.
 *
 * @param body JSON, or empty.
 */
public record Line(LineKind kind, String body) {

    @Override
    public String toString() {
        return MessageFormat.format("Line[{0}]", kind);
    }
}
