package cn.qixin.sync;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

final class AiApi {
    static final String DEFAULT_ADDRESS = "https://api.openai.com/v1";
    static final int MAX_REQUEST_BYTES = 14 * 1024 * 1024;

    static class Access {
        final URI endpoint;
        final String key;

        Access(String address, String key) {
            this.endpoint = chatEndpoint(address);
            this.key = key.trim();
            if (!this.key.matches("[!-~]{1,4096}")) throw new IllegalArgumentException("请填写有效的 API 密钥");
        }

        String destination() {
            return endpoint.getHost().toLowerCase(Locale.ROOT) +
                    (endpoint.getPort() >= 0 ? ":" + endpoint.getPort() : "");
        }

        URI modelsEndpoint() {
            String chat = endpoint.toASCIIString();
            return URI.create(chat.substring(0, chat.length() - "/chat/completions".length()) + "/models");
        }
    }

    static final class Config extends Access {
        final String model;

        Config(String address, String model, String key) {
            super(address, key);
            this.model = model.trim();
            if (this.model.isEmpty() || this.model.length() > 200 || this.model.chars().anyMatch(Character::isISOControl))
                throw new IllegalArgumentException("请填写有效的模型名称");
        }
    }

    static URI chatEndpoint(String address) {
        try {
            URI root = URI.create(address.trim());
            if (!"https".equalsIgnoreCase(root.getScheme()) || root.getHost() == null ||
                    root.getRawUserInfo() != null || root.getRawQuery() != null || root.getRawFragment() != null)
                throw new IllegalArgumentException();
            String clean = root.toASCIIString().replaceFirst("/+$", "");
            return URI.create(clean.endsWith("/chat/completions") ? clean : clean + "/chat/completions");
        } catch (IllegalArgumentException error) {
            throw new IllegalArgumentException("请输入 HTTPS API 地址，例如 https://api.openai.com/v1");
        }
    }

    static List<String> models(Access config) throws Exception {
        JSONObject result = request(config.modelsEndpoint(), config.key, null);
        JSONArray data = result.optJSONArray("data");
        if (data == null) throw new IOException("接口没有返回兼容的模型列表，可手动填写模型名称");
        Set<String> ids = new TreeSet<>(String.CASE_INSENSITIVE_ORDER.thenComparing(Comparator.naturalOrder()));
        for (int i = 0; i < data.length(); i++) {
            JSONObject item = data.optJSONObject(i);
            Object raw = item == null ? null : item.opt("id");
            if (!(raw instanceof String)) continue;
            String id = ((String) raw).trim();
            if (!id.isEmpty() && id.length() <= 200 && id.chars().noneMatch(Character::isISOControl)) ids.add(id);
        }
        return new ArrayList<>(ids);
    }

    static String reply(Config config, JSONArray messages) throws Exception {
        byte[] payload = new JSONObject().put("model", config.model).put("messages", messages)
                .put("stream", false).toString().getBytes(StandardCharsets.UTF_8);
        if (payload.length > MAX_REQUEST_BYTES) {
            throw new IllegalArgumentException("当前对话的附件和文字过多，请减少附件或开启新对话");
        }
        JSONObject result = request(config.endpoint, config.key, payload);
        JSONArray choices = result.optJSONArray("choices");
        JSONObject first = choices == null ? null : choices.optJSONObject(0);
        JSONObject message = first == null ? null : first.optJSONObject("message");
        Object content = message == null ? null : message.opt("content");
        if (message != null && message.isNull("content")) content = message.opt("refusal");
        if (!(content instanceof String) || ((String) content).trim().isEmpty())
            throw new IOException("接口返回了空回复，请检查模型和接口类型");
        return (String) content;
    }

    private static JSONObject request(URI endpoint, String key, byte[] payload) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) endpoint.toURL().openConnection();
        try {
            boolean discover = payload == null;
            connection.setConnectTimeout(12000);
            connection.setReadTimeout(discover ? 20000 : 65000);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestMethod(discover ? "GET" : "POST");
            connection.setRequestProperty("Authorization", "Bearer " + key);
            connection.setRequestProperty("Accept", "application/json");
            if (!discover) {
                connection.setRequestProperty("Content-Type", "application/json");
                connection.setFixedLengthStreamingMode(payload.length);
                connection.setDoOutput(true);
                try (OutputStream output = connection.getOutputStream()) { output.write(payload); }
            }
            int response = connection.getResponseCode();
            if (response < 200 || response >= 300) {
                if (discover && (response == 404 || response == 405 || response == 501))
                    throw new IOException("接口不提供模型列表（HTTP " + response + "），可手动填写模型名称");
                throw new IOException(errorMessage(response));
            }
            try (InputStream body = connection.getInputStream()) {
                return new JSONObject(new String(readLimited(body, 2 * 1024 * 1024), StandardCharsets.UTF_8));
            } catch (org.json.JSONException error) {
                throw new IOException("接口没有返回有效的 JSON");
            }
        } finally {
            connection.disconnect();
        }
    }

    static byte[] readLimited(InputStream input, int limit) throws IOException {
        ByteArrayOutputStream destination = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count;
        while ((count = input.read(buffer)) != -1) {
            if (count > limit - destination.size()) throw new IOException("内容超出大小限制");
            destination.write(buffer, 0, count);
        }
        return destination.toByteArray();
    }

    private static String errorMessage(int code) {
        if (code >= 300 && code < 400) return "接口返回了重定向，请填写最终的 HTTPS API 地址";
        switch (code) {
            case 400:
            case 415:
            case 422: return "接口拒绝了请求（HTTP " + code + "），请检查模型是否支持所选附件";
            case 401:
            case 403: return "接口鉴权失败（HTTP " + code + "），请检查 API 密钥和模型权限";
            case 404: return "未找到接口或模型（HTTP 404），请检查 API 地址和模型名";
            case 413: return "接口认为请求过大（HTTP 413），请减少附件或开启新对话";
            case 429: return "接口达到频率或额度限制（HTTP 429）";
            default: return "接口请求失败（HTTP " + code + "）";
        }
    }
}
