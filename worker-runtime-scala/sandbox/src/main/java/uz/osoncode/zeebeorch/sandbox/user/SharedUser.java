package uz.osoncode.zeebeorch.sandbox.user;

import java.nio.file.Path;
import java.util.List;

/** For tests and development outside of a container. Guest programs could look into each other. */
public class SharedUser implements GuestUsers {

    @Override
    public GuestUser take() {
        return new GuestUser() {

            @Override
            public List<String> prefix() {
                return List.of();
            }

            @Override
            public void share(Path path, boolean writable) {
                // it is the same user
            }

            @Override
            public void empty(Path folder) {
                // the sandbox can delete everything itself
            }

            @Override
            public boolean stopAll() {
                // the session stops the program itself
                return true;
            }

            @Override
            public void close() {
                // nothing to hand back
            }
        };
    }
}
