package io.github.lrobles917.servercraft.server;

import java.util.List;
import java.util.Objects;

import io.github.lrobles917.servercraft.pack.ModReference;

/**
 * Why a server built here stopped before it was ready, and what would probably fix it (#43).
 *
 * @param fix         what to do with the mods
 * @param mods        the mods to do it with, at least one
 * @param explanation one or two sentences for the owner
 */
public record StartFailure(Fix fix, List<ModReference> mods, String explanation) {

    /** What to do with the mods a failed start points to. */
    public enum Fix {

        /** They break the server, so it goes without them. */
        LEAVE_OUT("Leave it out and start again"),

        /** They were left out, but another mod needs them. */
        PUT_BACK("Put it on the server and start again");

        private final String buttonText;

        Fix(final String buttonText) {
            this.buttonText = buttonText;
        }

        /**
         * @return what the button that does it says
         */
        public String getButtonText() {
            return buttonText;
        }
    }

    public StartFailure {
        Objects.requireNonNull(fix, "fix");
        mods = List.copyOf(mods);
        Objects.requireNonNull(explanation, "explanation");
    }
}
