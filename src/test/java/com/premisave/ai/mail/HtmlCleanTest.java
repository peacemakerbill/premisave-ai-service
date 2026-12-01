package com.premisave.ai.mail;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HtmlCleanTest {

    private static void assertSafe(String html) {
        String out = HtmlClean.clean(html).toLowerCase();
        for (String bad : new String[] {"<script", "<img", "<iframe", "onerror", "onclick", "onload", "javascript:", "vbscript:", "data:text", "<style", "<form", "<object", "<svg"}) {
            assertFalse(out.contains(bad), bad + " survived in " + out + " from " + html);
        }
    }

    @Test
    void scriptsStylesAndFramesAreRemovedWithTheirContent() {
        String out = HtmlClean.clean("<p>Hello</p><script>alert(1)</script><style>p{display:none}</style><iframe src=\"https://evil\">x</iframe><form action=\"https://evil\"><input></form><p>Bye</p>");
        assertTrue(out.contains("Hello") && out.contains("Bye"), out);
        assertFalse(out.contains("alert") || out.contains("display:none") || out.contains("evil"), out);
        assertSafe(out);
    }

    @Test
    void eventHandlersAndStyleAttributesFromTheModelAreDropped() {
        String out = HtmlClean.clean("<p onclick=\"steal()\" style=\"position:fixed\" class=\"x\">Hi</p><b onmouseover=\"x()\">bold</b><img src=x onerror=alert(1)>");
        assertFalse(out.contains("steal") || out.contains("position:fixed") || out.contains("onmouseover") || out.contains("onerror") || out.contains("<img"), out);
        assertTrue(out.contains("Hi") && out.contains("<b>bold</b>"), out);
    }

    @Test
    void onlyWebAndMailLinksSurvive() {
        String ok = HtmlClean.clean("<a href=\"https://premisave.com/a?x=1&amp;y=2\">site</a> <a href='mailto:a@b.co'>mail</a> <a href=http://x.co/p>plain</a>");
        assertTrue(ok.contains("href=\"https://premisave.com/a?x=1&amp;y=2\"") && ok.contains("href=\"mailto:a@b.co\"") && ok.contains("href=\"http://x.co/p\""), ok);
        assertTrue(ok.contains("rel=\"noopener noreferrer\""), ok);
        for (String bad : new String[] {"<a href=\"javascript:alert(1)\">x</a>", "<a href=\" JaVaScRiPt:alert(1)\">x</a>", "<a href=\"java&#115;cript:alert(1)\">x</a>", "<a href=\"java\nscript:alert(1)\">x</a>",
                "<a href=\"data:text/html;base64,PHNjcmlwdD4=\">x</a>", "<a href=\"//evil.com\">x</a>", "<a href=\"vbscript:x\">x</a>", "<a href=\"https://a b.com\">x</a>", "<a>x</a>"}) {
            String out = HtmlClean.clean(bad);
            assertFalse(out.contains("href"), bad + " kept a link: " + out);
            assertTrue(out.contains("x"), out);
        }
    }

    @Test
    void brokenAndNestedMarkupCannotRebuildATag() {
        assertSafe("<scr<script>ipt>alert(1)</scr</script>ipt>");
        assertSafe("<<script>script>alert(1)<</script>/script>");
        assertSafe("<img/src=x onerror=alert(1)//>");
        assertSafe("<svg><script>alert(1)</script></svg>");
        assertSafe("<p <script>alert(1)</script>>x</p>");
        String out = HtmlClean.clean("<p>a < b and c > d & e</p>");
        assertTrue(out.contains("a &lt; b and c &gt; d &amp; e"), out);
    }

    @Test
    void openTagsAreClosedAndStrayClosersIgnored() {
        assertEquals(HtmlClean.clean("<b>bold</b>").replace(" style=\"\"", ""), HtmlClean.clean("<b>bold"));
        String out = HtmlClean.clean("</b></p>text<ul><li>one<li>two</ul>");
        assertFalse(out.startsWith("</"), out);
        assertTrue(out.contains("text") && out.contains("one") && out.contains("two"), out);
    }

    @Test
    void plainTextIsEscapedParagraphedAndLinked() {
        String out = HtmlClean.paragraphs("Hi <b>Joe</b> & co,\n\nSee https://premisave.com/pay?a=1&b=2. Then javascript:alert(1)\nNew line");
        assertFalse(out.contains("<b>Joe") || out.contains("javascript:alert(1)\"") , out);
        assertTrue(out.contains("&lt;b&gt;Joe&lt;/b&gt; &amp; co,"), out);
        assertTrue(out.contains("href=\"https://premisave.com/pay?a=1&amp;b=2\""), out);
        assertTrue(out.contains("</a>."), "the full stop stays outside the link: " + out);
        assertEquals(2, out.split("<p ", -1).length - 1);
        assertTrue(out.contains("<br>New line"), out);
        assertEquals("", HtmlClean.paragraphs("   \n  "));
    }

    @Test
    void htmlBecomesReadablePlainText() {
        String text = HtmlClean.toText("<h2>Title</h2><p>One &amp; two</p><ul><li>a</li><li>b</li></ul><script>x()</script><p>End<br>line</p>");
        assertTrue(text.contains("Title") && text.contains("One & two") && text.contains("- a") && text.contains("- b") && text.contains("End\nline"), text);
        assertFalse(text.contains("<") || text.contains("x()"), text);
    }

    @Test
    void controlCharactersAreRemoved() {
        assertFalse(HtmlClean.paragraphs("a\u0000b\u001bc").matches("(?s).*[\\u0000\\u001b].*"));
        assertTrue(HtmlClean.paragraphs("tab\there").contains("tab\there"));
    }
}
