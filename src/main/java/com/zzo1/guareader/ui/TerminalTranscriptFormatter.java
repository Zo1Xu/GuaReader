package com.zzo1.guareader.ui;

import com.zzo1.guareader.service.ReaderSnapshot;

public final class TerminalTranscriptFormatter {
    private TerminalTranscriptFormatter() {
    }

    public static String format(ReaderSnapshot snapshot) {
        return "> Task :compileJava\n"
                + "> Task :processResources\n\n"
                + snapshot.content().strip()
                + "\n\n> Task :classes\n"
                + "BUILD SUCCESSFUL in 3s\n"
                + "3 actionable tasks: 3 executed";
    }
}
