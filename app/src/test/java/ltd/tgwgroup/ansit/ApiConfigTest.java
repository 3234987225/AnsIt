package ltd.tgwgroup.ansit;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Map;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class ApiConfigTest {
    @Test public void parsesAndFormatsHeaderLines() throws Exception {
        Map<String, String> headers = ApiConfig.parseHeaders("  X-Title :  AnsIt  \r\n\r\nHTTP-Referer: https://example.com\nX-Empty:");
        assertEquals("AnsIt", headers.get("X-Title"));
        assertEquals("https://example.com", headers.get("HTTP-Referer"));
        assertEquals("", headers.get("X-Empty"));
        assertEquals("X-Title: AnsIt\nHTTP-Referer: https://example.com\nX-Empty: ", ApiConfig.headerText(headers));
        assertTrue(ApiConfig.parseHeaders(" \n ").isEmpty());
    }
    @Test public void rejectsMalformedOrUnsafeHeaders() {
        assertThrows(ApiConfig.Invalid.class, () -> ApiConfig.parseHeaders("no colon here"));
        assertThrows(ApiConfig.Invalid.class, () -> ApiConfig.parseHeaders("Bad Name: value"));
        assertThrows(ApiConfig.Invalid.class, () -> ApiConfig.parseHeaders("X-Test: one\nX-Test: two"));
        assertThrows(ApiConfig.Invalid.class, () -> ApiConfig.parseHeaders("X-Test: one\nx-test: two"));
        assertThrows(ApiConfig.Invalid.class, () -> ApiConfig.parseHeaders("Host: example.com"));
        assertThrows(ApiConfig.Invalid.class, () -> ApiConfig.parseHeaders("Content-Length: 12"));
        assertThrows(ApiConfig.Invalid.class, () -> ApiConfig.parseHeaders("X-Test: bad\rvalue"));
        assertThrows(ApiConfig.Invalid.class, () -> ApiConfig.parseHeaders("X-Test: " + "a".repeat(1025)));
    }
    @Test public void jsonRoundTripKeepsHeaders() throws Exception {
        File file = File.createTempFile("api-config", ".json");
        file.deleteOnExit();
        LinkedHashMap<String, String> headers = new LinkedHashMap<>();
        headers.put("X-Title", "AnsIt");
        headers.put("HTTP-Referer", "https://example.com");
        ApiConfig config = new ApiConfig("https://example.com/v1", "test-only-key", "vision", headers);
        Files.write(file.toPath(), config.json().toString().getBytes(StandardCharsets.UTF_8));
        ApiConfig saved = ApiConfig.read(file);
        assertEquals(headers, saved.headers);
        assertEquals("https://example.com/v1/chat/completions", saved.endpoint);
        assertEquals("X-Title: AnsIt\nHTTP-Referer: https://example.com", ApiConfig.headerText(saved.headers));
    }
    @Test public void legacyConfigWithoutHeadersStillLoads() throws Exception {
        File file = File.createTempFile("api-config", ".json");
        file.deleteOnExit();
        JSONObject legacy = new JSONObject().put("address", "https://example.com").put("key", "test-only-key").put("model", "vision");
        Files.write(file.toPath(), legacy.toString().getBytes(StandardCharsets.UTF_8));
        assertTrue(ApiConfig.read(file).headers.isEmpty());
    }
}
