package uz.osoncode.zeebeorch.sandbox.protocol;

import uz.osoncode.zeebeorch.sandbox.enums.EndReason;

/** How a guest program ended. */
public record End(EndReason reason, String message) {
}
