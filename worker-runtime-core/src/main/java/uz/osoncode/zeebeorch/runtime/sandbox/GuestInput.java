package uz.osoncode.zeebeorch.runtime.sandbox;

/**
 * What the code of a worker gets.
 *
 * @param jobJson     the job.
 * @param secretsJson secret values by name. Never log this.
 */
public record GuestInput(String jobJson, String secretsJson) {

    @Override
    public String toString() {
        return "GuestInput[...]";
    }
}
