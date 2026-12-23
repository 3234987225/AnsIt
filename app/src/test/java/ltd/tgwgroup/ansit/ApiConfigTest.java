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
        assertThrows(ApiConfig.Invalid.class, () -> ApiConfig.parseHeaders("Accept-Encoding: gzip"));
        assertThrows(ApiConfig.Invalid.class, () -> ApiConfig.parseHeaders("ACCEPT-ENCODING: gzip"));
        assertThrows(ApiConfig.Invalid.class, () -> ApiConfig.parseHeaders("accept-encoding: identity"));
        assertThrows(ApiConfig.Invalid.class, () -> ApiConfig.parseHeaders("X-Test: bad\rvalue"));
        assertThrows(ApiConfig.Invalid.class, () -> ApiConfig.parseHeaders("X-Test: " + "a".repeat(1025)));
    }
    @Test public void detectsCredentialsFromCustomAuthenticationHeaders() throws Exception {
        ApiConfig config = new ApiConfig("https://example.com", "base-key", "vision",
            ApiConfig.parseHeaders("AUTHORIZATION: Bearer custom-token\nX-API-Key: custom-api-key"));
        assertTrue(config.containsCredential("query base-key"));
        assertTrue(config.containsCredential("query custom-token"));
        assertTrue(config.containsCredential("query Bearer custom-token"));
        assertTrue(config.containsCredential("query custom-api-key"));
        assertFalse(config.containsCredential("ordinary query"));
    }
    @Test public void maximumHeadersFitTheSharedFileLimitAndCanBeReadBack() throws Exception {
        LinkedHashMap<String, String> headers = new LinkedHashMap<>();
        for (int i = 0; i < 16; i++) headers.put("X-Custom-" + i, "a".repeat(1024));
        ApiConfig config = new ApiConfig("https://example.com", "test-only-key", "vision", headers);
        assertTrue(config.json().toString().getBytes(StandardCharsets.UTF_8).length <= ApiConfig.MAX_FILE_BYTES);
        File file = File.createTempFile("api-config", ".json");
        file.deleteOnExit();
        Files.write(file.toPath(), config.json().toString().getBytes(StandardCharsets.UTF_8));
        assertEquals(headers, ApiConfig.read(file).headers);
    }
    @Test public void serializedSizeBoundaryIsEnforcedBeforeSaving() throws Exception {
        String address = "https://example.com", model = "vision";
        int base = new ApiConfig(address, "k", model).json().toString().getBytes(StandardCharsets.UTF_8).length;
        String atLimit = "k".repeat(ApiConfig.MAX_FILE_BYTES - base + 1);
        ApiConfig accepted = new ApiConfig(address, atLimit, model);
        assertEquals(ApiConfig.MAX_FILE_BYTES, accepted.json().toString().getBytes(StandardCharsets.UTF_8).length);
        assertThrows(ApiConfig.Invalid.class, () -> new ApiConfig(address, atLimit + "k", model));
    }
    @Test public void jsonEscapingCountsTowardTheFileLimit() throws Exception {
        LinkedHashMap<String, String> plain = new LinkedHashMap<>(), escaped = new LinkedHashMap<>();
        for (int i = 0; i < 16; i++) {
            plain.put("X-Custom-" + i, "a".repeat(1024));
            escaped.put("X-Custom-" + i, "\"".repeat(1024));
        }
        int plainBytes = new ApiConfig("https://example.com", "k", "vision", plain).json().toString().getBytes(StandardCharsets.UTF_8).length;
        int escapedBytes = new ApiConfig("https://example.com", "k", "vision", escaped).json().toString().getBytes(StandardCharsets.UTF_8).length;
        assertTrue(escapedBytes > plainBytes + 16_000);
    }
    @Test public void oversizedConfigIsRejectedWithoutTouchingTheSavedFile() throws Exception {
        File file = File.createTempFile("api-config", ".json");
        file.deleteOnExit();
        Files.write(file.toPath(), new ApiConfig("https://example.com", "saved-key", "vision").json().toString().getBytes(StandardCharsets.UTF_8));
        String address = "https://example.com", model = "vision";
        int base = new ApiConfig(address, "k", model).json().toString().getBytes(StandardCharsets.UTF_8).length;
        String tooLongKey = "k".repeat(ApiConfig.MAX_FILE_BYTES - base + 2);
        assertThrows(ApiConfig.Invalid.class, () -> new ApiConfig(address, tooLongKey, model));
        assertEquals("saved-key", ApiConfig.read(file).key);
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
