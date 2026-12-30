package com.smartledger.app.autorecord;

import android.app.Notification;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.util.Log;
import com.smartledger.app.autorecord.NotificationParser.Kind;
import com.smartledger.app.autorecord.NotificationParser.Result;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * 사용자가 고른 앱의 알림만 읽어 거래로 등록한다.
 * 고르지 않은 앱의 알림은 내용을 보지 않고 바로 버린다.
 */
public class PaymentNotificationService extends NotificationListenerService {

    private static final String TAG = "AutoRecord";
    private static final String UNKNOWN_ACCOUNT = "계좌 미확인";

    /** 여러 계좌와 카드의 거래를 모아 알려주는 금융 앱 (토스, 삼성 월렛) */
    private static final Set<String> FINANCE_APPS =
        new HashSet<>(Arrays.asList("viva.republica.toss", "com.samsung.android.spay"));

    private static final String SAMSUNG_WALLET = "com.samsung.android.spay";

    private ExecutorService executor;
    private AutoRecordStore store;

    @Override
    public void onCreate() {
        super.onCreate();
        executor = Executors.newSingleThreadExecutor();
        store = new AutoRecordStore(this);
    }

    @Override
    public void onDestroy() {
        executor.shutdown();
        super.onDestroy();
    }

    /** 재부팅 등으로 연결이 끊긴 동안 온 알림을 이어서 처리한다 */
    @Override
    public void onListenerConnected() {
        StatusBarNotification[] active = getActiveNotifications();
        executor.execute(() -> {
            store.adoptUnknownWalletPayments(SAMSUNG_WALLET);
            if (active != null && store.isEnabled()) {
                long lastHandledAt = store.getLastHandledAt();
                Arrays.sort(active, (a, b) -> Long.compare(a.getPostTime(), b.getPostTime()));
                for (StatusBarNotification sbn : active) {
                    if (sbn.getPostTime() > lastHandledAt) handle(sbn);
                }
            }
            TransactionSender.sendOrSchedule(this);
        });
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        executor.execute(() -> {
            if (store.isEnabled() && handle(sbn)) TransactionSender.sendOrSchedule(this);
        });
    }

    /** @return 전송할 거래가 생겼으면 true */
    private boolean handle(StatusBarNotification sbn) {
        JSONObject app = store.findApp(sbn.getPackageName());
        if (app == null) return false;

        Notification notification = sbn.getNotification();
        if ((notification.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return false;

        store.markHandled(sbn.getPostTime());

        String account = app.optString("account");
        boolean sharedApp = AutoRecordStore.ACCOUNT_AUTO.equals(account);
        Bundle extras = notification.extras;
        String title = asString(extras.getCharSequence(Notification.EXTRA_TITLE));
        String text = asString(extras.getCharSequence(Notification.EXTRA_TEXT));
        String bigText = asString(extras.getCharSequence(Notification.EXTRA_BIG_TEXT));
        if (bigText.length() > text.length()) text = bigText;

        if (text.trim().isEmpty() || NotificationParser.isVerificationMessage(title, text)) return false;
        String fallbackAccount = "";
        if (sharedApp && FINANCE_APPS.contains(sbn.getPackageName())) {
            account = NotificationParser.detectAccountInFinanceApp(title, text);
            if (account == null && SAMSUNG_WALLET.equals(sbn.getPackageName())) {
                // 삼성 월렛 알림에는 카드 이름이 없다. 보통 우체국 카드로 내고, 우체국 잔액이 모자라면 신한 카드다
                account = AutoRecordStore.WALLET_ACCOUNT;
                fallbackAccount = AutoRecordStore.WALLET_FALLBACK_ACCOUNT;
            }
            if (account == null) account = UNKNOWN_ACCOUNT;
        } else if (sharedApp) {
            account = NotificationParser.detectAccount(title, text);
            if (account == null) return false; // 일반 대화는 기록도 남기지 않는다
        }

        Result result = NotificationParser.parse(account, title, text, store.getTransferWords());
        boolean isIncomeOrExpense = result.kind == Kind.INCOME || result.kind == Kind.EXPENSE;
        // 어느 계좌인지 모르면 등록하지 않고 기록에만 남긴다
        boolean isAccountMissing = isIncomeOrExpense && UNKNOWN_ACCOUNT.equals(account);
        boolean isTransaction = isIncomeOrExpense && !isAccountMissing;
        Kind logKind = isAccountMissing ? Kind.UNKNOWN : result.kind;
        try {
            JSONObject entry = new JSONObject()
                .put("id", UUID.randomUUID().toString())
                .put("postedAt", sbn.getPostTime())
                .put("packageName", sbn.getPackageName())
                .put("appLabel", app.optString("label"))
                .put("account", account)
                .put("fallbackAccount", isTransaction ? fallbackAccount : "")
                .put("title", title)
                .put("text", text)
                .put("type", result.kind == Kind.INCOME ? "income" : "expense")
                .put("amount", result.amount)
                .put("memo", result.memo)
                .put("category", result.category)
                .put(
                    "status",
                    isTransaction ? AutoRecordStore.STATUS_PENDING : logKind.name().toLowerCase(Locale.ROOT)
                )
                .put("detail", isAccountMissing ? "앱의 계좌를 직접 골라주세요" : "");
            return store.addEntry(entry) && isTransaction;
        } catch (JSONException e) {
            Log.e(TAG, "기록을 만들지 못함", e);
            return false;
        }
    }

    private static String asString(CharSequence value) {
        return value == null ? "" : value.toString();
    }
}
