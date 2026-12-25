// SPDX-License-Identifier: GPL-2.0-or-later
package com.catonix.tekken7;

import java.util.Locale;

/** The one game this build of the launcher is made for. Only names live here, no game data. */
final class Game {
    /** Shown in the launcher. */
    static final String NAME = "Soulcalibur VI";
    /** Start of file names this app writes, such as the log zip. */
    static final String FILE = "Soulcalibur6";
    /** param.sfo TITLE, upper case without spaces, contains this for the expected game. */
    static final String TITLE_KEY = "SOULCALIBUR";

    private Game() {}

    static boolean matches(String title) {
        return title != null && title.toUpperCase(Locale.ROOT).replace(" ", "").contains(TITLE_KEY);
    }
}
