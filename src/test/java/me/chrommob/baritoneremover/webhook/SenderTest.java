package me.chrommob.baritoneremover.webhook;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class SenderTest {
    @Test
    public void escapesJsonControlCharsAndBuildsPayload() {
        String escaped = Sender.escapeJson("say \"hi\" \\ line1\nline2\t\b\f\r\u0007");
        assertEquals("say \\\"hi\\\" \\\\ line1\\nline2\\t\\b\\f\\r\\u0007", escaped);
        assertEquals("{\"content\":\"Alert: \\\"TestBot\\\"\"}",
                Sender.buildJsonPayload("Alert: \"TestBot\""));
    }
}
