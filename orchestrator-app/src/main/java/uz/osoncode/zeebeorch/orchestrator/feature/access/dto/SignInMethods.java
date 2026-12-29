package uz.osoncode.zeebeorch.orchestrator.feature.access.dto;

/**
 * What the sign-in page offers.
 *
 * @param basic    whether to show the user name and password form.
 * @param oidcUrl  where the single sign-on button leads, or null.
 * @param oidcName its text, or null.
 */
public record SignInMethods(boolean basic, String oidcUrl, String oidcName) {
}
