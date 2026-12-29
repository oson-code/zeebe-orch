package uz.osoncode.zeebeorch.sandbox.user;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/** Gives each guest program a Linux user of its own, so that none can look into another. */
public interface GuestUsers {

    /** @throws IllegalStateException when all are in use. */
    GuestUser take();

    /** The user of one guest program. */
    interface GuestUser extends AutoCloseable {

        /** @return what to put before a command to run it as this user. */
        List<String> prefix();

        /** Lets this user read a file or folder of the sandbox, but nobody else. */
        void share(Path path, boolean writable) throws IOException;

        /** Deletes what this user wrote into a folder. */
        void empty(Path folder);

        /** Stops everything this user runs, and returns whether nothing is left. */
        boolean stopAll();

        /** Stops what is left and hands the user back. */
        @Override
        void close();
    }
}
