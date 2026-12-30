package com.smartledger.app.autorecord;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;

/** Supabase REST/Auth API 호출 */
final class SupabaseHttp {

    static final class Response {
        final int code;
        final String body;

        Response(int code, String body) {
            this.code = code;
            this.body = body;
        }

        boolean isSuccess() {
            return code >= 200 && code < 300;
        }

        /** 잠시 뒤 다시 보내면 성공할 수 있는 오류 */
        boolean isTemporaryError() {
            return code == 408 || code == 429 || code >= 500;
        }
    }

    private static final int TIMEOUT_MS = 10_000;

    private SupabaseHttp() {}

    /** @param accessToken 로그인 토큰, 로그인 전이면 null */
    static Response post(String baseUrl, String path, String apiKey, String accessToken, JSONObject body)
        throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(
            baseUrl.replaceAll("/+$", "") + path
        ).openConnection();
        try {
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(TIMEOUT_MS);
            connection.setReadTimeout(TIMEOUT_MS);
            connection.setDoOutput(true);
            connection.setRequestProperty("apikey", apiKey);
            if (accessToken != null) {
                connection.setRequestProperty("Authorization", "Bearer " + accessToken);
            }
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setRequestProperty("Prefer", "return=representation");
            try (OutputStream out = connection.getOutputStream()) {
                out.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }
            int code = connection.getResponseCode();
            boolean success = code >= 200 && code < 300;
            return new Response(code, success ? readAll(connection.getInputStream()) : "");
        } finally {
            connection.disconnect();
        }
    }

    static Response get(String baseUrl, String path, String apiKey, String accessToken) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(
            baseUrl.replaceAll("/+$", "") + path
        ).openConnection();
        try {
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(TIMEOUT_MS);
            connection.setReadTimeout(TIMEOUT_MS);
            connection.setRequestProperty("apikey", apiKey);
            if (accessToken != null) {
                connection.setRequestProperty("Authorization", "Bearer " + accessToken);
            }
            int code = connection.getResponseCode();
            boolean success = code >= 200 && code < 300;
            return new Response(code, success ? readAll(connection.getInputStream()) : "");
        } finally {
            connection.disconnect();
        }
    }

    private static String readAll(InputStream in) throws IOException {
        try (InputStream input = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int read;
            while ((read = input.read(buffer)) != -1) out.write(buffer, 0, read);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
