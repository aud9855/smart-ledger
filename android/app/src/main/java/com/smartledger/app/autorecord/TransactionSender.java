package com.smartledger.app.autorecord;

import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.util.Log;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** 전송 대기 중인 거래를 Supabase에 저장한다. 네트워크가 없으면 대기로 남기고 나중에 다시 보낸다. */
final class TransactionSender {

    private static final String TAG = "AutoRecord";
    private static final int JOB_ID = 4201;
    private static final Object SEND_LOCK = new Object();

    private TransactionSender() {}

    /** 지금 보내 보고, 남은 게 있으면 네트워크가 연결될 때 다시 시도하도록 예약한다 */
    static void sendOrSchedule(Context context) {
        if (!flush(context)) scheduleRetry(context);
    }

    /**
     * @return 나중에 자동으로 다시 시도할 필요가 없으면 true.
     *         로그인이 필요한 경우도 true: 거래는 대기로 남고, 앱에서 로그인하면 전송된다.
     */
    static boolean flush(Context context) {
        synchronized (SEND_LOCK) {
            AutoRecordStore store = new AutoRecordStore(context);
            LoginSession session = new LoginSession(context);

            for (JSONObject entry : store.getPendingOldestFirst()) {
                try {
                    send(store, session, entry);
                } catch (LoginSession.LoginRequiredException e) {
                    return true;
                } catch (IOException e) {
                    Log.w(TAG, "전송 실패, 나중에 다시 시도: " + e.getClass().getSimpleName());
                    return false;
                } catch (JSONException e) {
                    store.updateStatus(entry.optString("id"), AutoRecordStore.STATUS_FAILED, "응답 해석 실패");
                }
            }
            return true;
        }
    }

    private static void send(AutoRecordStore store, LoginSession session, JSONObject entry)
        throws IOException, JSONException, LoginSession.LoginRequiredException {
        String id = entry.getString("id");
        JSONObject body = new JSONObject()
            // 응답을 못 받아 다시 보내도 두 번 저장되지 않도록 id를 미리 정해 보낸다
            .put("id", id)
            .put("type", entry.getString("type"))
            .put("amount", entry.getInt("amount"))
            .put("category_name", entry.getString("category"))
            .put("payment_method", entry.getString("account"))
            .put("memo", entry.getString("memo"))
            .put("transacted_at", toIsoUtc(entry.getLong("postedAt")));

        String token = session.getAccessToken();
        SupabaseHttp.Response response = insert(store, token, body);
        if (response.code == HttpURLConnection.HTTP_UNAUTHORIZED) {
            response = insert(store, session.replaceRejectedToken(token), body);
        }

        if (response.isSuccess()) {
            // 중복 방지 트리거가 저장을 취소하면 빈 배열이 온다
            boolean saved = new JSONArray(response.body).length() > 0;
            store.updateStatus(id, saved ? AutoRecordStore.STATUS_SAVED : AutoRecordStore.STATUS_DUPLICATE, "");
        } else if (response.code == HttpURLConnection.HTTP_CONFLICT) {
            store.updateStatus(id, AutoRecordStore.STATUS_SAVED, "");
        } else if (response.isTemporaryError()) {
            throw new IOException("HTTP " + response.code);
        } else {
            store.updateStatus(id, AutoRecordStore.STATUS_FAILED, "HTTP " + response.code);
        }
    }

    private static SupabaseHttp.Response insert(AutoRecordStore store, String token, JSONObject body)
        throws IOException {
        return SupabaseHttp.post(
            store.getUrl(), "/rest/v1/transactions?select=id", store.getApiKey(), token, body
        );
    }

    private static void scheduleRetry(Context context) {
        JobInfo job = new JobInfo.Builder(JOB_ID, new ComponentName(context, RetryJobService.class))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setBackoffCriteria(30_000, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
            .build();
        context.getSystemService(JobScheduler.class).schedule(job);
    }

    private static String toIsoUtc(long millis) {
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));
        return format.format(new Date(millis));
    }
}
