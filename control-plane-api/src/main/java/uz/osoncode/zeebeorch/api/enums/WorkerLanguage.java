package uz.osoncode.zeebeorch.api.enums;

/** Languages of workers written in the UI. */
public enum WorkerLanguage {
    /** A module, bundled with the libraries it imports. */
    JAVASCRIPT,
    /** An object that extends {@code Worker}, compiled together with the Maven artifacts it uses. */
    SCALA
}
