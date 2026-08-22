package com.zzo1.guareader.ui;

import com.zzo1.guareader.service.ReaderSnapshot;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

class TerminalTranscriptFormatterTest {
    @Test
    void mixesReadingTextIntoGradleOutput() {
        ReaderSnapshot snapshot = new ReaderSnapshot(
                true,
                false,
                "测试书",
                "第一章",
                "夜已经很深了，他推开门的时候，\n屋子里面没有任何声音。",
                2,
                10,
                20.0,
                null
        );

        String transcript = TerminalTranscriptFormatter.format(snapshot);

        assertTrue(transcript.startsWith("> Task :compileJava\n> Task :processResources"));
        assertTrue(transcript.contains("夜已经很深了，他推开门的时候"));
        assertTrue(transcript.endsWith("3 actionable tasks: 3 executed"));
        assertTrue(transcript.indexOf("夜已经很深了") < transcript.indexOf("BUILD SUCCESSFUL"));
    }
}
