package com.premisave.ai.mail;

import com.premisave.ai.mail.EmailTemplates.Rendered;
import com.premisave.ai.mail.EmailTemplates.Row;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EmailTemplatesTest {

    private final EmailTemplates templates = new EmailTemplates("help@premisave.test");

    @Test
    void valuesAreEscapedInHtmlAndLeftAloneInText() {
        Rendered r = templates.render("mail-test", Map.of("name", "<b>Eve</b> & \"co\""), List.of());
        assertFalse(r.html().contains("<b>Eve</b>"), "the name must not become markup");
        assertTrue(r.html().contains("&lt;b&gt;Eve&lt;/b&gt; &amp; &quot;co&quot;"), r.html());
        assertTrue(r.text().contains("Hi <b>Eve</b> & \"co\","), r.text());
        assertFalse(r.text().contains("&lt;") || r.text().contains("<td"), r.text());
    }

    @Test
    void aValueThatLooksLikeAPlaceholderIsNotExpanded() {
        Rendered r = templates.render("mail-test", Map.of("name", "{{supportEmail}} {{{body}}}"), List.of());
        assertTrue(r.html().contains("{{supportEmail}} {{{body}}}") || r.html().contains("{{supportEmail}} {{{body}}}".replace("{", "&#123;")), "inserted values are never scanned again");
        assertEquals(1, count(r.text(), "help@premisave.test"), r.text());
    }

    @Test
    void theLayoutCarriesTheBrandThePreheaderAndTheSupportAddress() {
        Rendered r = templates.render("mail-test", Map.of("name", "Eve", "preheader", "It works"), List.of());
        assertTrue(r.html().contains("premisave") && r.html().contains(">AI<") && r.html().contains("It works"), r.html());
        assertTrue(r.html().contains("mailto:help@premisave.test") && r.html().contains("prefers-color-scheme:dark"), r.html());
        assertTrue(r.html().contains("viewport") && r.html().contains("max-width:620px"), "it must work on a phone");
        assertTrue(r.text().startsWith("PREMISAVE AI") && r.text().contains("help@premisave.test") && r.text().endsWith("\n"), r.text());
        assertFalse(r.html().contains("{{") || r.text().contains("{{"), "every placeholder is filled or emptied");
    }

    @Test
    void conditionalBlocksAppearOnlyWithAValue() {
        Rendered with = templates.render("receipt", Map.of("title", "T", "name", "N", "intro", "I", "whyLine", "Because."), List.of());
        Rendered without = templates.render("receipt", Map.of("title", "T", "name", "N", "intro", "I"), List.of());
        assertTrue(with.html().contains("Because.") && with.text().contains("Because."));
        assertFalse(without.html().contains("Because."));
    }

    @Test
    void detailRowsAreEscapedAndEmptyOnesSkipped() {
        Rendered r = templates.render("receipt", Map.of("title", "T", "name", "N", "intro", "I"),
                List.of(new Row("Note", "<script>x()</script>"), new Row("Empty", " "), new Row("Amount", "500")));
        assertFalse(r.html().contains("<script>"), r.html());
        assertTrue(r.html().contains("&lt;script&gt;x()&lt;/script&gt;") && r.html().contains("500") && !r.html().contains("Empty"), r.html());
        assertTrue(r.text().contains("Note: <script>x()</script>") && r.text().contains("Amount: 500") && !r.text().contains("Empty"), r.text());
    }

    @Test
    void anUnknownTemplateIsReportedNotSilentlyEmpty() {
        assertThrows(IllegalStateException.class, () -> templates.render("no-such-template", Map.of(), List.of()));
    }

    private static int count(String text, String part) {
        return text.split(java.util.regex.Pattern.quote(part), -1).length - 1;
    }
}
