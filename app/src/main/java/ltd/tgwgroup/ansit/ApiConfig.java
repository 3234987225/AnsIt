package ltd.tgwgroup.ansit;

import java.io.File;
import java.net.URI;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.json.JSONObject;

final class ApiConfig {
    static final String FILE_NAME = "api-config.json";
    /** Shared read/write limit for the serialized settings file. */
    static final int MAX_FILE_BYTES = 64 * 1024;
    private static final int MAX_HEADERS = 16, MAX_NAME = 64, MAX_VALUE = 1024;
    private static final Pattern HEADER_NAME = Pattern.compile("[!#$%&'*+.^_`|~0-9A-Za-z-]+");
    private static final List<String> RESERVED_HEADERS = Arrays.asList(
        "host", "content-length", "connection", "transfer-encoding", "upgrade",
        "keep-alive", "proxy-connection", "te", "trailer", "accept-encoding");
    final String address, key, model, endpoint;
    final Map<String, String> headers;
    static final class Invalid extends Exception { Invalid(String message) { super(message); } }
    ApiConfig(String address, String key, String model) throws Invalid { this(address, key, model, Collections.emptyMap()); }
    ApiConfig(String address, String key, String model, Map<String, String> headers) throws Invalid {
        this.address = address.trim(); this.key = key.trim(); this.model = model.trim();
        if (this.address.isEmpty()) throw new Invalid("请填写接口地址");
        if (this.key.isEmpty() || this.key.chars().anyMatch(Character::isISOControl)) throw new Invalid("请填写有效的 API Key");
        if (this.model.isEmpty() || this.model.length() > 200 || this.model.chars().anyMatch(Character::isISOControl)) throw new Invalid("请填写模型名称");
        try {
            URI uri = new URI(this.address);
            if (!("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme())) || uri.getHost() == null
                || uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null) throw new Exception();
            String base = this.address.replaceAll("/+$", "");
            if (base.endsWith("/chat/completions")) endpoint = base;
            else endpoint = base + (uri.getPath() == null || uri.getPath().isEmpty() || uri.getPath().equals("/") ? "/v1/chat/completions" : "/chat/completions");
        } catch (Exception e) { throw new Invalid("地址须为 HTTP(S) 基础地址或完整 /chat/completions 地址，不含查询参数"); }
        this.headers = checkedHeaders(headers);
        if (serializedBytes() > MAX_FILE_BYTES) throw new Invalid("接口配置过大，请缩短自定义请求头或 API Key");
    }
    /** Accepts one "Name: Value" header per line; blank lines are ignored. */
    static Map<String, String> parseHeaders(String text) throws Invalid {
        if (text == null || text.trim().isEmpty()) return Collections.emptyMap();
        LinkedHashMap<String, String> values = new LinkedHashMap<>();
        for (String raw : text.split("\\r?\\n", -1)) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            int colon = line.indexOf(':');
            if (colon <= 0) throw new Invalid("请求头格式须为 Name: Value，每行一个");
            String name = line.substring(0, colon).trim(), value = line.substring(colon + 1).trim();
            if (values.containsKey(name)) throw new Invalid("请求头名称重复：" + name);
            values.put(name, value);
        }
        return checkedHeaders(values);
    }
    static String headerText(Map<String, String> headers) {
        StringBuilder text = new StringBuilder();
        for (Map.Entry<String, String> header : headers.entrySet()) {
            if (text.length() > 0) text.append('\n');
            text.append(header.getKey()).append(": ").append(header.getValue());
        }
        return text.toString();
    }
    private static Map<String, String> checkedHeaders(Map<String, String> source) throws Invalid {
        if (source == null || source.isEmpty()) return Collections.emptyMap();
        if (source.size() > MAX_HEADERS) throw new Invalid("自定义请求头最多 " + MAX_HEADERS + " 个");
        LinkedHashMap<String, String> values = new LinkedHashMap<>();
        Set<String> seen = new HashSet<>();
        for (Map.Entry<String, String> header : source.entrySet()) {
            String name = header.getKey() == null ? "" : header.getKey().trim();
            String value = header.getValue() == null ? "" : header.getValue().trim();
            if (name.isEmpty() || name.length() > MAX_NAME || !HEADER_NAME.matcher(name).matches())
                throw new Invalid("请求头名称无效" + (name.isEmpty() ? "" : "：" + name));
            String lower = name.toLowerCase(Locale.ROOT);
            if (!seen.add(lower)) throw new Invalid("请求头名称重复：" + name);
            if (RESERVED_HEADERS.contains(lower)) throw new Invalid("请求头「" + name + "」由接口自动设置，不能自定义");
            if (value.length() > MAX_VALUE || value.chars().anyMatch(Character::isISOControl))
                throw new Invalid("请求头「" + name + "」的值包含无效字符或过长");
            values.put(name, value);
        }
        return Collections.unmodifiableMap(values);
    }
    private int serializedBytes() throws Invalid {
        try { return json().toString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length; }
        catch (Exception failure) { throw new Invalid("接口配置无法保存"); }
    }
    /** True when text carries the API key or a credential from a custom authentication header. */
    boolean containsCredential(String text) {
        if (!key.isEmpty() && text.contains(key)) return true;
        for (Map.Entry<String, String> header : headers.entrySet()) {
            String name = header.getKey().toLowerCase(Locale.ROOT), value = header.getValue().trim();
            if (value.isEmpty() || !isCredentialHeader(name)) continue;
            if (text.contains(value)) return true;
            int space = value.indexOf(' ');
            if (space > 0 && space < value.length() - 1 && text.contains(value.substring(space + 1).trim())) return true;
        }
        return false;
    }
    private static boolean isCredentialHeader(String name) {
        return name.equals("authorization") || name.equals("proxy-authorization")
            || name.equals("x-api-key") || name.equals("api-key")
            || name.endsWith("-api-key") || name.contains("token") || name.contains("secret");
    }
    JSONObject json() throws Exception {
        JSONObject value = new JSONObject().put("address", address).put("key", key).put("model", model);
        if (!headers.isEmpty()) value.put("headers", new JSONObject(headers));
        return value;
    }
    static ApiConfig read(File file) throws Exception {
        if (!file.isFile()) throw new Invalid("请先在 AnsIt 保存地址、API Key 和模型名称");
        JSONObject json = PrivateSettings.read(file, MAX_FILE_BYTES);
        LinkedHashMap<String, String> headers = new LinkedHashMap<>();
        JSONObject savedHeaders = json.optJSONObject("headers");
        if (savedHeaders != null) for (Iterator<String> names = savedHeaders.keys(); names.hasNext();) {
            String name = names.next();
            headers.put(name, savedHeaders.optString(name, ""));
        }
        return new ApiConfig(json.getString("address"), json.getString("key"), json.getString("model"), headers);
    }
}
