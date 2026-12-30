package com.smartledger.app.autorecord;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.job.JobScheduler;
import android.content.Context;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** 로그인 세션 갱신과 거래 전송을 가짜 Supabase 서버로 확인한다 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, manifest = Config.NONE)
public class TransactionSenderTest {

    private static final String API_KEY = "test-key";
    private static final long POSTED_AT = 1796988498545L; // 2026-12-11T11:28:18.545Z

    /** 갱신할 때마다 토큰이 바뀌고 예전 토큰은 거부하는 가짜 서버 */
    private static final class FakeSupabase extends Dispatcher {

        String accessToken = "access-1";
        String refreshToken = "refresh-1";
        int refreshCount = 0;
        int insertCount = 0;
        int logoutCount = 0;
        int forcedInsertCode = 0;
        int forcedRefreshCode = 0;
        boolean dropAsDuplicate = false;
        Long postBalance = null; // null이면 계좌 없음
        int balanceReads = 0;
        final Set<String> savedIds = new HashSet<>();
        JSONObject lastInsert;

        @Override
        public MockResponse dispatch(RecordedRequest request) {
            try {
                String path = request.getPath();
                if (!API_KEY.equals(request.getHeader("apikey"))) return respond(401, "{}");
                if (path.startsWith("/auth/v1/token?grant_type=refresh_token")) return refresh(request);
                if (path.equals("/auth/v1/logout?scope=local")) {
                    logoutCount++;
                    return respond(isAuthorized(request) ? 204 : 401, "");
                }
                if (path.startsWith("/rest/v1/transactions")) return insert(request);
                if (path.startsWith("/rest/v1/account_balances")) return balance(request);
                return respond(404, "{}");
            } catch (JSONException e) {
                return respond(400, "{}");
            }
        }

        private MockResponse refresh(RecordedRequest request) throws JSONException {
            refreshCount++;
            if (forcedRefreshCode != 0) return respond(forcedRefreshCode, "{}");
            JSONObject body = new JSONObject(request.getBody().readUtf8());
            if (!refreshToken.equals(body.getString("refresh_token"))) return respond(400, "{}");
            accessToken = "access-" + UUID.randomUUID();
            refreshToken = "refresh-" + UUID.randomUUID();
            return respond(
                200,
                new JSONObject()
                    .put("access_token", accessToken)
                    .put("refresh_token", refreshToken)
                    .put("expires_in", 3600)
                    .toString()
            );
        }

        private MockResponse insert(RecordedRequest request) throws JSONException {
            insertCount++;
            if (forcedInsertCode != 0) return respond(forcedInsertCode, "{}");
            if (!isAuthorized(request)) return respond(401, "{}");
            lastInsert = new JSONObject(request.getBody().readUtf8());
            if (dropAsDuplicate) return respond(201, "[]");
            if (!savedIds.add(lastInsert.getString("id"))) return respond(409, "{}");
            return respond(201, "[{\"id\":\"" + lastInsert.getString("id") + "\"}]");
        }

        private MockResponse balance(RecordedRequest request) {
            balanceReads++;
            if (!isAuthorized(request)) return respond(401, "{}");
            if (!request.getPath().contains("name=eq.%EC%9A%B0%EC%B2%B4%EA%B5%AD")) return respond(400, "{}");
            return respond(200, postBalance == null ? "[]" : "[{\"balance\":" + postBalance + "}]");
        }

        private boolean isAuthorized(RecordedRequest request) {
            return ("Bearer " + accessToken).equals(request.getHeader("Authorization"));
        }

        private static MockResponse respond(int code, String body) {
            MockResponse response = new MockResponse().setResponseCode(code);
            return body.isEmpty() ? response : response.setBody(body);
        }
    }

    private final FakeSupabase supabase = new FakeSupabase();
    private MockWebServer server;
    private Context context;
    private AutoRecordStore store;
    private LoginSession session;

    @Before
    public void setUp() throws Exception {
        server = new MockWebServer();
        server.setDispatcher(supabase);
        server.start();
        context = RuntimeEnvironment.getApplication();
        store = new AutoRecordStore(context);
        store.setConnection(server.url("/").toString(), API_KEY);
        session = new LoginSession(context);
    }

    @After
    public void tearDown() throws Exception {
        server.shutdown();
    }

    private static long nowSec() {
        return System.currentTimeMillis() / 1000;
    }

    private void logIn() throws Exception {
        session.save(supabase.accessToken, supabase.refreshToken, nowSec() + 3600);
    }

    private void logInWithExpiredAccessToken() throws Exception {
        session.save("expired", supabase.refreshToken, nowSec() - 10);
    }

    private String addPending(String memo) throws Exception {
        String id = UUID.randomUUID().toString();
        store.addEntry(
            new JSONObject()
                .put("id", id)
                .put("postedAt", POSTED_AT)
                .put("packageName", "bank")
                .put("title", memo)
                .put("text", memo)
                .put("account", "신한")
                .put("type", "expense")
                .put("amount", 1000)
                .put("memo", memo)
                .put("category", "기타지출")
                .put("status", AutoRecordStore.STATUS_PENDING)
                .put("detail", "")
        );
        return id;
    }

    private String addWalletPayment(int amount) throws Exception {
        String id = UUID.randomUUID().toString();
        store.addEntry(
            new JSONObject()
                .put("id", id)
                .put("postedAt", POSTED_AT + amount)
                .put("packageName", "com.samsung.android.spay")
                .put("title", "결제 " + amount)
                .put("text", "편의점")
                .put("account", AutoRecordStore.WALLET_ACCOUNT)
                .put("fallbackAccount", AutoRecordStore.WALLET_FALLBACK_ACCOUNT)
                .put("type", "expense")
                .put("amount", amount)
                .put("memo", "편의점")
                .put("category", "기타지출")
                .put("status", AutoRecordStore.STATUS_PENDING)
                .put("detail", "")
        );
        return id;
    }

    private String fieldOf(String id, String field) {
        JSONArray log = store.getLog();
        for (int i = 0; i < log.length(); i++) {
            if (id.equals(log.optJSONObject(i).optString("id"))) return log.optJSONObject(i).optString(field);
        }
        return null;
    }

    @Test
    public void walletPaymentUsesPostOfficeUntilBalanceRunsShort() throws Exception {
        logIn();
        supabase.postBalance = 5000L;
        String enough = addWalletPayment(5000);
        TransactionSender.flush(context);
        assertEquals("saved", statusOf(enough));
        assertEquals("우체국", supabase.lastInsert.getString("payment_method"));
        assertEquals("우체국", fieldOf(enough, "account"));

        supabase.postBalance = 5999L;
        String shortOf = addWalletPayment(6000);
        TransactionSender.flush(context);
        assertEquals("saved", statusOf(shortOf));
        assertEquals("신한", supabase.lastInsert.getString("payment_method"));
        assertEquals("신한", fieldOf(shortOf, "account"));
        assertTrue(fieldOf(shortOf, "detail").contains("잔액"));

        // 가계부에 우체국 계좌가 없으면 그대로 우체국
        supabase.postBalance = null;
        String noAccount = addWalletPayment(7000);
        TransactionSender.flush(context);
        assertEquals("우체국", supabase.lastInsert.getString("payment_method"));
    }

    @Test
    public void walletBalanceCheckRefreshesRejectedToken() throws Exception {
        logIn();
        supabase.accessToken = "revoked-by-server";
        supabase.postBalance = 0L;
        String id = addWalletPayment(1200);
        assertTrue(TransactionSender.flush(context));
        assertEquals("saved", statusOf(id));
        assertEquals("신한", supabase.lastInsert.getString("payment_method"));
        assertEquals(1, supabase.refreshCount);
    }

    @Test
    public void missedWalletPaymentsAreSentOnceAsPostOffice() throws Exception {
        logIn();
        String id = UUID.randomUUID().toString();
        store.addEntry(
            new JSONObject()
                .put("id", id)
                .put("postedAt", POSTED_AT)
                .put("packageName", "com.samsung.android.spay")
                .put("title", "결제")
                .put("text", "편의점")
                .put("account", "계좌 미확인")
                .put("type", "expense")
                .put("amount", 4500)
                .put("memo", "편의점")
                .put("category", "기타지출")
                .put("status", "unknown")
                .put("detail", "앱의 계좌를 직접 골라주세요")
        );
        store.adoptUnknownWalletPayments("com.samsung.android.spay");
        assertEquals("pending", statusOf(id));
        TransactionSender.flush(context);
        assertEquals("saved", statusOf(id));
        assertEquals("우체국", supabase.lastInsert.getString("payment_method"));
        assertEquals(0, supabase.balanceReads);

        store.updateStatus(id, "unknown", "");
        store.adoptUnknownWalletPayments("com.samsung.android.spay");
        assertEquals("unknown", statusOf(id));
    }

    private String statusOf(String id) {
        JSONArray log = store.getLog();
        for (int i = 0; i < log.length(); i++) {
            if (id.equals(log.optJSONObject(i).optString("id"))) return log.optJSONObject(i).optString("status");
        }
        return null;
    }

    private int scheduledJobs() {
        return context.getSystemService(JobScheduler.class).getAllPendingJobs().size();
    }

    @Test
    public void waitsForLoginThenSendsBacklog() throws Exception {
        String id = addPending("스타벅스");
        TransactionSender.sendOrSchedule(context);
        assertEquals("pending", statusOf(id));
        assertEquals(0, supabase.insertCount);
        assertEquals(0, scheduledJobs());

        logIn();
        TransactionSender.sendOrSchedule(context);
        assertEquals("saved", statusOf(id));
        assertEquals("신한", supabase.lastInsert.getString("payment_method"));
        assertEquals(1000, supabase.lastInsert.getInt("amount"));
        assertEquals("2026-12-11T11:28:18.545Z", supabase.lastInsert.getString("transacted_at"));
    }

    @Test
    public void refreshesExpiredTokenAndReusesIt() throws Exception {
        logInWithExpiredAccessToken();
        String first = addPending("첫번째");
        assertTrue(TransactionSender.flush(context));
        String second = addPending("두번째");
        assertTrue(TransactionSender.flush(context));

        assertEquals("saved", statusOf(first));
        assertEquals("saved", statusOf(second));
        assertEquals(1, supabase.refreshCount);
    }

    @Test
    public void refreshesOnceWhenServerRejectsToken() throws Exception {
        logIn();
        supabase.accessToken = "revoked-by-server";
        String id = addPending("거부");
        assertTrue(TransactionSender.flush(context));
        assertEquals("saved", statusOf(id));
        assertEquals(1, supabase.refreshCount);
    }

    @Test
    public void invalidRefreshTokenRequiresLoginButKeepsTransaction() throws Exception {
        session.save("expired", "already-used", nowSec() - 10);
        String id = addPending("대기");
        assertTrue(TransactionSender.flush(context));
        assertFalse(session.exists());
        assertEquals("pending", statusOf(id));

        logIn();
        assertTrue(TransactionSender.flush(context));
        assertEquals("saved", statusOf(id));
    }

    @Test
    public void temporaryErrorsKeepLoginAndScheduleRetry() throws Exception {
        logInWithExpiredAccessToken();
        supabase.forcedRefreshCode = 500;
        String id = addPending("장애");
        TransactionSender.sendOrSchedule(context);
        assertTrue(session.exists());
        assertEquals("pending", statusOf(id));
        assertEquals(1, scheduledJobs());

        supabase.forcedRefreshCode = 0;
        supabase.forcedInsertCode = 503;
        assertFalse(TransactionSender.flush(context));
        assertEquals("pending", statusOf(id));

        supabase.forcedInsertCode = 0;
        assertTrue(TransactionSender.flush(context));
        assertEquals("saved", statusOf(id));
    }

    @Test
    public void offlineKeepsTransactionPending() throws Exception {
        logIn();
        server.shutdown();
        String id = addPending("오프라인");
        assertFalse(TransactionSender.flush(context));
        assertEquals("pending", statusOf(id));
        assertTrue(session.exists());
    }

    @Test
    public void duplicateAndAlreadySavedResponses() throws Exception {
        logIn();
        supabase.dropAsDuplicate = true;
        String duplicate = addPending("중복");
        TransactionSender.flush(context);
        assertEquals("duplicate", statusOf(duplicate));

        supabase.dropAsDuplicate = false;
        String alreadySaved = addPending("이미 저장");
        supabase.savedIds.add(alreadySaved);
        TransactionSender.flush(context);
        assertEquals("saved", statusOf(alreadySaved));
    }

    @Test
    public void deniedTransactionCanBeRetried() throws Exception {
        logIn();
        supabase.forcedInsertCode = 403;
        String id = addPending("권한 없음");
        TransactionSender.flush(context);
        assertEquals("failed", statusOf(id));

        supabase.forcedInsertCode = 0;
        store.retryFailed();
        TransactionSender.flush(context);
        assertEquals("saved", statusOf(id));
    }

    @Test
    public void signOutRevokesSession() throws Exception {
        logIn();
        session.signOut();
        assertEquals(1, supabase.logoutCount);
        assertFalse(session.exists());
    }
}
