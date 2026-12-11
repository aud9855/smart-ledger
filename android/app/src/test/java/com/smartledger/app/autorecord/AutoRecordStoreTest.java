package com.smartledger.app.autorecord;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** 여러 앱이 같은 결제를 알릴 때 한 번만 등록되는지 확인한다 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, manifest = Config.NONE)
public class AutoRecordStoreTest {

    private static final long POSTED_AT = 1796988498545L;
    private static final long MINUTE = 60_000L;

    private AutoRecordStore store;

    @Before
    public void setUp() {
        store = new AutoRecordStore(RuntimeEnvironment.getApplication());
    }

    private static JSONObject entry(String app, String type, int amount, String memo, long postedAt)
        throws Exception {
        return new JSONObject()
            .put("id", app + postedAt + memo)
            .put("postedAt", postedAt)
            .put("packageName", app)
            .put("appLabel", app)
            .put("title", "")
            .put("text", memo)
            .put("type", type)
            .put("amount", amount)
            .put("memo", memo)
            .put("status", AutoRecordStore.STATUS_PENDING)
            .put("detail", "");
    }

    private String latestStatus() {
        return store.getLog().optJSONObject(0).optString("status");
    }

    @Test
    public void samePaymentFromOtherAppIsDuplicate() throws Exception {
        store.addEntry(entry("wallet", "expense", 4500, "스타벅스", POSTED_AT));
        assertEquals("pending", latestStatus());

        store.addEntry(entry("toss", "expense", 4500, "신한 출금", POSTED_AT + MINUTE));
        assertEquals("duplicate", latestStatus());
        assertEquals("wallet 알림과 같은 거래", store.getLog().optJSONObject(0).optString("detail"));

        // 먼저 온 거래가 이미 저장된 뒤에도 거른다
        store.updateStatus("wallet" + POSTED_AT + "스타벅스", AutoRecordStore.STATUS_SAVED, "");
        store.addEntry(entry("kakaopay", "expense", 4500, "STARBUCKS", POSTED_AT + 2 * MINUTE));
        assertEquals("duplicate", latestStatus());
        assertEquals(0, store.getPendingOldestFirst().size());
    }

    @Test
    public void differentPaymentsAreKept() throws Exception {
        store.addEntry(entry("wallet", "expense", 4500, "스타벅스", POSTED_AT));

        store.addEntry(entry("toss", "expense", 4600, "다른 금액", POSTED_AT));
        assertEquals("pending", latestStatus());
        store.addEntry(entry("toss", "income", 4500, "입금", POSTED_AT));
        assertEquals("pending", latestStatus());
        store.addEntry(entry("wallet", "expense", 4500, "같은 앱의 다른 가게", POSTED_AT + MINUTE));
        assertEquals("pending", latestStatus());
        store.addEntry(entry("toss", "expense", 4500, "한참 뒤", POSTED_AT + 10 * MINUTE));
        assertEquals("pending", latestStatus());
    }

    @Test
    public void unrecordedEntryDoesNotHidePayment() throws Exception {
        store.addEntry(entry("toss", "expense", 4500, "계좌 모름", POSTED_AT).put("status", "unknown"));
        store.addEntry(entry("wallet", "expense", 4500, "스타벅스", POSTED_AT + MINUTE));
        assertEquals("pending", latestStatus());
    }

    @Test
    public void repostedNotificationIsIgnored() throws Exception {
        assertTrue(store.addEntry(entry("toss", "expense", 4500, "스타벅스", POSTED_AT)));
        assertFalse(store.addEntry(entry("toss", "expense", 4500, "스타벅스", POSTED_AT + 1000)));
        assertEquals(1, store.getLog().length());
    }
}
