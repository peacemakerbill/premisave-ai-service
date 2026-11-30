package com.premisave.ai.config;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

class DotEnvTest {

    private static Map<String, String> parse(String... lines) {
        return DotEnv.parse(List.of(lines));
    }

    @Test
    void plainAndQuotedValuesGiveTheSamePassword() {
        assertEquals("abcd efgh ijkl mnop", parse("MAIL_PASSWORD=abcd efgh ijkl mnop").get("MAIL_PASSWORD"));
        assertEquals("abcd efgh ijkl mnop", parse("MAIL_PASSWORD=\"abcd efgh ijkl mnop\"").get("MAIL_PASSWORD"));
        assertEquals("abcd efgh ijkl mnop", parse("MAIL_PASSWORD='abcd efgh ijkl mnop'").get("MAIL_PASSWORD"));
        assertEquals("abcd efgh ijkl mnop", parse("MAIL_PASSWORD = \"abcd efgh ijkl mnop\"  ").get("MAIL_PASSWORD"));
    }

    @Test
    void specialCharactersSurviveInsideQuotes() {
        assertEquals("p#ss $word!", parse("A=\"p#ss $word!\"").get("A"));
        assertEquals("p#ss $word!", parse("A='p#ss $word!'").get("A"));
        assertEquals("a\\b", parse("A='a\\b'").get("A"));
        assertEquals("a\\nb", parse("A=\"a\\nb\"").get("A"));
        assertEquals("say \"hi\" \\", parse("A=\"say \\\"hi\\\" \\\\\"").get("A"));
        assertEquals("a=b=c", parse("A=a=b=c").get("A"));
    }

    @Test
    void commentsAndExportAreHandled() {
        Map<String, String> m = parse("# a comment", "", "export A=1", "B=two # trailing note", "C=\"three\" # after quotes", "D=x#y");
        assertEquals("1", m.get("A"));
        assertEquals("two", m.get("B"));
        assertEquals("three", m.get("C"));
        assertEquals("x#y", m.get("D"));
        assertEquals(4, m.size());
    }

    @Test
    void emptyValuesAndBadLinesAreSkipped() {
        Map<String, String> m = parse("MAIL_PASSWORD=", "E=\"\"", "no equals here", "=novalue", "1BAD=x", "GOOD=1");
        assertFalse(m.containsKey("MAIL_PASSWORD"));
        assertFalse(m.containsKey("E"));
        assertEquals(1, m.size());
        assertEquals("1", m.get("GOOD"));
    }

    @Test
    void aByteOrderMarkOnTheFirstLineIsIgnored() {
        assertEquals("1", parse("﻿FIRST=1").get("FIRST"));
    }

    @Test
    void theEnvironmentWinsOverTheFile() {
        String key = "DOTENV_TEST_KEY_" + System.nanoTime();
        try {
            DotEnv.apply(Map.of(key, "file"), Map.of(key, "environment"));
            assertNull(System.getProperty(key));
            DotEnv.apply(Map.of(key, "file"), Map.of());
            assertEquals("file", System.getProperty(key));
        } finally {
            System.clearProperty(key);
        }
    }

    @Test
    void quotedEnvironmentValuesAreCleaned() {
        String key = "DOTENV_TEST_QUOTED_" + System.nanoTime();
        try {
            DotEnv.cleanQuotedEnvironment(Map.of(key, "\"abcd efgh\""));
            assertEquals("abcd efgh", System.getProperty(key));
        } finally {
            System.clearProperty(key);
        }
    }
}
