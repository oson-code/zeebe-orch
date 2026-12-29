package uz.osoncode.zeebeorch.zeebe.job;

import uz.osoncode.zeebeorch.ledger.enums.SettleOutcome;

/**
 * Zeebe's reaction to a command.
 *
 * @param outcome the reaction.
 * @param error   Zeebe's explanation, or null.
 */
public record SettleReply(SettleOutcome outcome, String error) {

    public static final SettleReply ACCEPTED = new SettleReply(SettleOutcome.ACCEPTED, null);
}
