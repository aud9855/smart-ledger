package com.smartledger.app.autorecord;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.AtomicFile;
import android.util.Log;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * 자동 등록 설정과 처리 기록.
 * 기록에는 알림 원문이 들어가므로 클라우드 백업에서 빠지는 폴더(noBackupFilesDir)에만 저장한다.
 */
final class AutoRecordStore {

    static final String STATUS_PENDING = "pending";
    static final String STATUS_SAVED = "saved";
    static final String STATUS_DUPLICATE = "duplicate";
    static final String STATUS_FAILED = "failed";

    /** 앱 연결 값: 문구를 보고 계좌를 판별 (문자·카카오톡) */
    static final String ACCOUNT_AUTO = "auto";
    /** 삼성 월렛 결제를 넣을 계좌와, 그 계좌 잔액이 모자랄 때 대신 넣을 계좌 */
    static final String WALLET_ACCOUNT = "우체국";
    static final String WALLET_FALLBACK_ACCOUNT = "신한";

    private static final String TAG = "AutoRecord";
    private static final String PREFS = "auto_record";
    private static final String KEY_ENABLED = "enabled";
    private static final String KEY_APPS = "apps";
    private static final String KEY_TRANSFER_WORDS = "transferWords";
    private static final String KEY_URL = "supabaseUrl";
    private static final String KEY_API_KEY = "supabaseKey";
    private static final String KEY_LAST_HANDLED = "lastHandledAt";
    private static final String KEY_WALLET_ADOPTED = "walletBacklogAdopted";
    private static final String DEFAULT_TRANSFER_WORDS = "[\"카카오페이\",\"신한은행\",\"우체국예금\"]";

    private static final int MAX_LOG = 100;
    /** DB 중복 방지 트리거와 같은 간격 */
    private static final long DUPLICATE_WINDOW_MS = 3 * 60 * 1000L;

    private static final Object LOCK = new Object();

    private final SharedPreferences prefs;
    private final AtomicFile logFile;

    AutoRecordStore(Context context) {
        Context app = context.getApplicationContext();
        prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        logFile = new AtomicFile(new File(app.getNoBackupFilesDir(), "auto_record_log.json"));
    }

    // ---------- 설정 ----------

    boolean isEnabled() {
        return prefs.getBoolean(KEY_ENABLED, false);
    }

    String getUrl() {
        return prefs.getString(KEY_URL, "");
    }

    String getApiKey() {
        return prefs.getString(KEY_API_KEY, "");
    }

    void setConnection(String url, String apiKey) {
        prefs.edit().putString(KEY_URL, url).putString(KEY_API_KEY, apiKey).apply();
    }

    /** [{packageName, label, account}] */
    JSONArray getApps() {
        return parseArray(prefs.getString(KEY_APPS, "[]"));
    }

    JSONArray getTransferWordsJson() {
        return parseArray(prefs.getString(KEY_TRANSFER_WORDS, DEFAULT_TRANSFER_WORDS));
    }

    List<String> getTransferWords() {
        JSONArray array = getTransferWordsJson();
        List<String> words = new ArrayList<>();
        for (int i = 0; i < array.length(); i++) words.add(array.optString(i));
        return words;
    }

    void saveSettings(boolean enabled, JSONArray apps, JSONArray transferWords) {
        SharedPreferences.Editor editor = prefs
            .edit()
            .putBoolean(KEY_ENABLED, enabled)
            .putString(KEY_APPS, apps.toString())
            .putString(KEY_TRANSFER_WORDS, transferWords.toString());
        // 켜기 전에 이미 떠 있던 알림은 등록하지 않는다
        if (enabled && !isEnabled()) editor.putLong(KEY_LAST_HANDLED, System.currentTimeMillis());
        editor.apply();
    }

    /** @return 연결된 앱 설정, 등록하지 않은 앱이면 null */
    JSONObject findApp(String packageName) {
        JSONArray apps = getApps();
        for (int i = 0; i < apps.length(); i++) {
            JSONObject app = apps.optJSONObject(i);
            if (app != null && packageName.equals(app.optString("packageName"))) return app;
        }
        return null;
    }

    long getLastHandledAt() {
        return prefs.getLong(KEY_LAST_HANDLED, 0);
    }

    void markHandled(long postedAt) {
        if (postedAt > getLastHandledAt()) prefs.edit().putLong(KEY_LAST_HANDLED, postedAt).apply();
    }

    // ---------- 기록 (최신순) ----------

    JSONArray getLog() {
        synchronized (LOCK) {
            return readLog();
        }
    }

    /**
     * 같은 알림이 잠깐 사이 다시 뜬 경우(앱이 알림을 갱신)는 추가하지 않는다.
     * 다른 앱이 같은 결제를 이미 알렸으면 중복으로 표시해 보내지 않는다.
     */
    boolean addEntry(JSONObject entry) {
        synchronized (LOCK) {
            JSONArray log = readLog();
            for (int i = 0; i < log.length(); i++) {
                if (isRepost(log.optJSONObject(i), entry)) return false;
            }
            for (int i = 0; i < log.length(); i++) {
                JSONObject old = log.optJSONObject(i);
                if (isSamePaymentFromOtherApp(old, entry)) {
                    setStatus(entry, STATUS_DUPLICATE, old.optString("appLabel") + " 알림과 같은 거래");
                    break;
                }
            }
            JSONArray next = new JSONArray();
            next.put(entry);
            for (int i = 0; i < log.length(); i++) {
                JSONObject old = log.optJSONObject(i);
                // 아직 전송하지 못한 거래는 개수 제한과 관계없이 남긴다
                if (i < MAX_LOG - 1 || STATUS_PENDING.equals(old.optString("status"))) next.put(old);
            }
            return writeLog(next);
        }
    }

    List<JSONObject> getPendingOldestFirst() {
        JSONArray log = getLog();
        List<JSONObject> pending = new ArrayList<>();
        for (int i = log.length() - 1; i >= 0; i--) {
            JSONObject entry = log.optJSONObject(i);
            if (STATUS_PENDING.equals(entry.optString("status"))) pending.add(entry);
        }
        return pending;
    }

    void updateStatus(String id, String status, String detail) {
        synchronized (LOCK) {
            JSONArray log = readLog();
            for (int i = 0; i < log.length(); i++) {
                JSONObject entry = log.optJSONObject(i);
                if (id.equals(entry.optString("id"))) setStatus(entry, status, detail);
            }
            writeLog(log);
        }
    }

    /** 보낸 계좌가 처음과 달라졌을 때 (잔액 부족으로 다른 계좌) 기록도 고친다 */
    void updateAccount(String id, String account) {
        synchronized (LOCK) {
            JSONArray log = readLog();
            for (int i = 0; i < log.length(); i++) {
                JSONObject entry = log.optJSONObject(i);
                if (!id.equals(entry.optString("id"))) continue;
                try {
                    entry.put("account", account);
                } catch (JSONException e) {
                    throw new IllegalStateException(e);
                }
            }
            writeLog(log);
        }
    }

    /**
     * 계좌를 몰라 등록하지 못했던 삼성 월렛 결제를 우체국 거래로 한 번만 다시 보낸다.
     * 그때의 잔액은 알 수 없으므로 신한으로 바꾸지 않는다 (필요하면 앱에서 직접 고친다).
     */
    void adoptUnknownWalletPayments(String walletPackage) {
        synchronized (LOCK) {
            if (prefs.getBoolean(KEY_WALLET_ADOPTED, false)) return;
            JSONArray log = readLog();
            for (int i = 0; i < log.length(); i++) {
                JSONObject entry = log.optJSONObject(i);
                boolean isMissed =
                    walletPackage.equals(entry.optString("packageName")) &&
                    "unknown".equals(entry.optString("status")) &&
                    entry.optInt("amount") > 0 &&
                    !entry.optString("category").isEmpty();
                if (!isMissed) continue;
                try {
                    entry.put("account", WALLET_ACCOUNT).put("fallbackAccount", "");
                } catch (JSONException e) {
                    throw new IllegalStateException(e);
                }
                setStatus(entry, STATUS_PENDING, "");
            }
            if (writeLog(log)) prefs.edit().putBoolean(KEY_WALLET_ADOPTED, true).apply();
        }
    }

    void retryFailed() {
        synchronized (LOCK) {
            JSONArray log = readLog();
            for (int i = 0; i < log.length(); i++) {
                JSONObject entry = log.optJSONObject(i);
                if (STATUS_FAILED.equals(entry.optString("status"))) setStatus(entry, STATUS_PENDING, "");
            }
            writeLog(log);
        }
    }

    /** 전송 대기 중인 거래는 남기고 나머지 기록을 지운다 */
    void clearLog() {
        synchronized (LOCK) {
            JSONArray log = readLog();
            JSONArray kept = new JSONArray();
            for (int i = 0; i < log.length(); i++) {
                JSONObject entry = log.optJSONObject(i);
                if (STATUS_PENDING.equals(entry.optString("status"))) kept.put(entry);
            }
            writeLog(kept);
        }
    }

    private static void setStatus(JSONObject entry, String status, String detail) {
        try {
            entry.put("status", status).put("detail", detail);
        } catch (JSONException e) {
            throw new IllegalStateException(e); // 문자열 값에서는 발생하지 않음
        }
    }

    private static boolean isRepost(JSONObject old, JSONObject entry) {
        return (
            old.optString("packageName").equals(entry.optString("packageName")) &&
            old.optString("title").equals(entry.optString("title")) &&
            old.optString("text").equals(entry.optString("text")) &&
            Math.abs(old.optLong("postedAt") - entry.optLong("postedAt")) < DUPLICATE_WINDOW_MS
        );
    }

    /** 앱마다 상호명을 다르게 적으므로 금액과 시각만 비교한다 (상호명이 비슷한 경우만 거르는 DB 트리거를 보완) */
    private static boolean isSamePaymentFromOtherApp(JSONObject old, JSONObject entry) {
        String oldStatus = old.optString("status");
        boolean isOldRecorded =
            STATUS_PENDING.equals(oldStatus) || STATUS_SAVED.equals(oldStatus) || STATUS_DUPLICATE.equals(oldStatus);
        return (
            STATUS_PENDING.equals(entry.optString("status")) &&
            isOldRecorded &&
            !old.optString("packageName").equals(entry.optString("packageName")) &&
            old.optString("type").equals(entry.optString("type")) &&
            old.optInt("amount") == entry.optInt("amount") &&
            Math.abs(old.optLong("postedAt") - entry.optLong("postedAt")) < DUPLICATE_WINDOW_MS
        );
    }

    private JSONArray readLog() {
        try {
            return parseArray(new String(logFile.readFully(), StandardCharsets.UTF_8));
        } catch (FileNotFoundException e) {
            return new JSONArray();
        } catch (IOException e) {
            Log.e(TAG, "기록을 읽지 못함", e);
            return new JSONArray();
        }
    }

    private boolean writeLog(JSONArray log) {
        FileOutputStream out = null;
        try {
            out = logFile.startWrite();
            out.write(log.toString().getBytes(StandardCharsets.UTF_8));
            logFile.finishWrite(out);
            return true;
        } catch (IOException e) {
            Log.e(TAG, "기록을 저장하지 못함", e);
            if (out != null) logFile.failWrite(out);
            return false;
        }
    }

    private static JSONArray parseArray(String json) {
        try {
            return new JSONArray(json);
        } catch (JSONException e) {
            Log.e(TAG, "저장된 값을 해석하지 못함", e);
            return new JSONArray();
        }
    }
}
