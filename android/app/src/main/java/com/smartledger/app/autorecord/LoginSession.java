package com.smartledger.app.autorecord;

import android.content.Context;
import android.util.AtomicFile;
import android.util.Log;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * 알림 서비스 전용 로그인 세션 (비밀번호는 저장하지 않고 토큰만 보관).
 * 갱신 토큰은 한 번 쓰면 바뀌므로 모든 접근을 하나의 잠금으로 순서대로 처리한다.
 */
final class LoginSession {

    /** 다시 로그인해야만 해결되는 상태 */
    static final class LoginRequiredException extends Exception {

        private static final long serialVersionUID = 1L;
    }

    private static final String TAG = "AutoRecord";
    private static final long EXPIRY_MARGIN_SEC = 60;
    private static final Object LOCK = new Object();

    private final AutoRecordStore store;
    private final AtomicFile file;

    LoginSession(Context context) {
        store = new AutoRecordStore(context);
        file = new AtomicFile(
            new File(context.getApplicationContext().getNoBackupFilesDir(), "auto_record_session.json")
        );
    }

    boolean exists() {
        return file.getBaseFile().exists();
    }

    /** @param expiresAt 접근 토큰 만료 시각 (유닉스 초) */
    void save(String accessToken, String refreshToken, long expiresAt) throws IOException {
        synchronized (LOCK) {
            JSONObject json = new JSONObject();
            try {
                json.put("accessToken", accessToken).put("refreshToken", refreshToken).put("expiresAt", expiresAt);
            } catch (JSONException e) {
                throw new IOException(e);
            }
            FileOutputStream out = file.startWrite();
            try {
                out.write(json.toString().getBytes(StandardCharsets.UTF_8));
                file.finishWrite(out);
            } catch (IOException e) {
                file.failWrite(out);
                throw e;
            }
        }
    }

    /** 유효한 접근 토큰. 만료가 가까우면 갱신한다 */
    String getAccessToken() throws IOException, LoginRequiredException {
        synchronized (LOCK) {
            JSONObject session = read();
            long now = System.currentTimeMillis() / 1000;
            if (session.optLong("expiresAt") - EXPIRY_MARGIN_SEC > now) return session.optString("accessToken");
            return refresh(session.optString("refreshToken"));
        }
    }

    /** 서버가 접근 토큰을 거부했을 때: 다른 작업이 이미 갱신했으면 그 토큰을, 아니면 새로 갱신해 돌려준다 */
    String replaceRejectedToken(String rejected) throws IOException, LoginRequiredException {
        synchronized (LOCK) {
            JSONObject session = read();
            String current = session.optString("accessToken");
            return current.equals(rejected) ? refresh(session.optString("refreshToken")) : current;
        }
    }

    /** 이 기기에서 세션을 지우고 서버에서도 무효로 만든다 (오프라인이면 기기에서만 지움) */
    void signOut() {
        synchronized (LOCK) {
            try {
                String token = getAccessToken();
                SupabaseHttp.post(
                    store.getUrl(), "/auth/v1/logout?scope=local", store.getApiKey(), token, new JSONObject()
                );
            } catch (IOException | LoginRequiredException e) {
                Log.w(TAG, "서버 로그아웃 생략: " + e.getClass().getSimpleName());
            }
            file.delete();
        }
    }

    private String refresh(String refreshToken) throws IOException, LoginRequiredException {
        try {
            SupabaseHttp.Response response = SupabaseHttp.post(
                store.getUrl(),
                "/auth/v1/token?grant_type=refresh_token",
                store.getApiKey(),
                null,
                new JSONObject().put("refresh_token", refreshToken)
            );
            if (response.isTemporaryError()) throw new IOException("HTTP " + response.code);
            if (!response.isSuccess()) {
                Log.w(TAG, "로그인이 만료됨: HTTP " + response.code);
                file.delete();
                throw new LoginRequiredException();
            }
            JSONObject body = new JSONObject(response.body);
            String accessToken = body.getString("access_token");
            long expiresAt = System.currentTimeMillis() / 1000 + body.getLong("expires_in");
            save(accessToken, body.getString("refresh_token"), expiresAt);
            return accessToken;
        } catch (JSONException e) {
            throw new IOException(e);
        }
    }

    private JSONObject read() throws IOException, LoginRequiredException {
        if (!exists()) throw new LoginRequiredException();
        try {
            return new JSONObject(new String(file.readFully(), StandardCharsets.UTF_8));
        } catch (JSONException e) {
            file.delete();
            throw new LoginRequiredException();
        }
    }
}
