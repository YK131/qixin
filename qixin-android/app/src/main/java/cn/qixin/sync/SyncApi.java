package cn.qixin.sync;

import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;

final class SyncApi {
    final String origin;

    static final class Failure extends IOException {
        final int status;
        Failure(int status, String message) {
            super(message);
            this.status = status;
        }
    }

    SyncApi(String origin) {
        String clean = origin.trim();
        URI address = URI.create(clean);
        if (!"https".equals(address.getScheme()) || address.getHost() == null
                || address.getUserInfo() != null || address.getQuery() != null
                || address.getFragment() != null || (!address.getPath().isEmpty()
                && !address.getPath().equals("/"))) {
            throw new IllegalArgumentException("请输入同步服务的 HTTPS 根地址");
        }
        this.origin = clean.endsWith("/") ? clean.substring(0, clean.length() - 1) : clean;
    }

    JSONObject post(String path, JSONObject data, String token) throws Exception {
        return request(path, data, token);
    }

    void checkConnection() throws Exception {
        JSONObject status = request("/healthz", null, "");
        if (!"ok".equals(status.optString("status")) || !"qixin-sync".equals(status.optString("service"))) {
            throw new IOException("该地址没有运行栖心同步服务");
        }
    }

    private JSONObject request(String path, JSONObject data, String token) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) URI.create(origin + path).toURL().openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(12000);
        connection.setReadTimeout(20000);
        if (!token.isEmpty()) connection.setRequestProperty("Authorization", "Bearer " + token);
        try {
            if (data != null) {
                connection.setRequestMethod("POST");
                connection.setRequestProperty("Content-Type", "application/json");
                byte[] body = data.toString().getBytes(StandardCharsets.UTF_8);
                connection.setFixedLengthStreamingMode(body.length);
                connection.setDoOutput(true);
                try (java.io.OutputStream output = connection.getOutputStream()) {
                    output.write(body);
                }
            }
            int status = connection.getResponseCode();
            boolean valid = status >= 200 && status < 300;
            InputStream response = valid ? connection.getInputStream() : connection.getErrorStream();
            if (response == null) throw new Failure(status, "同步服务暂不可用（HTTP " + status + "）");
            try (InputStream input = response; ByteArrayOutputStream buffer = new ByteArrayOutputStream()) {
                byte[] chunk = new byte[8192];
                int count;
                while ((count = input.read(chunk)) != -1) {
                    if (buffer.size() + count > 5 * 1024 * 1024) throw new IOException("同步响应过大");
                    buffer.write(chunk, 0, count);
                }
                JSONObject result;
                try {
                    result = new JSONObject(buffer.toString("UTF-8"));
                } catch (Exception error) {
                    throw new Failure(status, "同步服务响应异常（HTTP " + status + "）");
                }
                if (!valid) throw new Failure(status, result.optString("error", "同步请求失败"));
                return result;
            }
        } finally {
            connection.disconnect();
        }
    }
}
