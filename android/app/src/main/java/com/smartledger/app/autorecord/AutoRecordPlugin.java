package com.smartledger.app.autorecord;

import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Build;
import android.provider.Settings;
import androidx.core.app.NotificationManagerCompat;
import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import java.io.IOException;
import java.util.HashSet;
import java.util.Set;

/** 웹 화면(AutoRecordModal)과 알림 자동 등록 기능을 이어 주는 플러그인 */
@CapacitorPlugin(name = "AutoRecord")
public class AutoRecordPlugin extends Plugin {

    private AutoRecordStore store;
    private LoginSession session;

    @Override
    public void load() {
        store = new AutoRecordStore(getContext());
        session = new LoginSession(getContext());
    }

    /** 앱을 열 때마다 Supabase 주소와 키를 알림 서비스에 전달 */
    @PluginMethod
    public void setConnection(PluginCall call) {
        String url = call.getString("url", "");
        String apiKey = call.getString("apiKey", "");
        if (url.isEmpty() || apiKey.isEmpty()) {
            call.reject("Supabase 연결 정보가 없습니다.");
            return;
        }
        store.setConnection(url, apiKey);
        call.resolve();
    }

    /** 로그인할 때 알림 서비스 전용 세션을 받고, 밀린 거래를 전송한다 */
    @PluginMethod
    public void setSession(PluginCall call) {
        String accessToken = call.getString("accessToken", "");
        String refreshToken = call.getString("refreshToken", "");
        long expiresAt = call.getData().optLong("expiresAt");
        if (accessToken.isEmpty() || refreshToken.isEmpty()) {
            call.reject("로그인 정보가 없습니다.");
            return;
        }
        new Thread(() -> {
            try {
                session.save(accessToken, refreshToken, expiresAt);
            } catch (IOException e) {
                call.reject("로그인 정보를 저장하지 못했습니다.", e);
                return;
            }
            call.resolve();
            TransactionSender.sendOrSchedule(getContext());
        }).start();
    }

    @PluginMethod
    public void clearSession(PluginCall call) {
        new Thread(() -> {
            session.signOut();
            call.resolve();
        }).start();
    }

    @PluginMethod
    public void getStatus(PluginCall call) {
        Context context = getContext();
        JSObject result = new JSObject();
        result.put(
            "hasAccess",
            NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.getPackageName())
        );
        result.put("hasSession", session.exists());
        result.put("enabled", store.isEnabled());
        result.put("apps", store.getApps());
        result.put("transferWords", store.getTransferWordsJson());
        result.put("log", store.getLog());
        call.resolve(result);
    }

    @PluginMethod
    public void saveSettings(PluginCall call) {
        Boolean enabled = call.getBoolean("enabled");
        JSArray apps = call.getArray("apps");
        JSArray transferWords = call.getArray("transferWords");
        if (enabled == null || apps == null || transferWords == null) {
            call.reject("설정 값이 올바르지 않습니다.");
            return;
        }
        store.saveSettings(enabled, apps, transferWords);
        call.resolve();
    }

    /** 홈 화면에 아이콘이 있는 앱 목록 */
    @PluginMethod
    public void listApps(PluginCall call) {
        PackageManager pm = getContext().getPackageManager();
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        Set<String> seen = new HashSet<>();
        seen.add(getContext().getPackageName());
        JSArray apps = new JSArray();
        for (ResolveInfo info : pm.queryIntentActivities(launcher, 0)) {
            String packageName = info.activityInfo.packageName;
            if (!seen.add(packageName)) continue;
            JSObject app = new JSObject();
            app.put("packageName", packageName);
            app.put("label", info.activityInfo.applicationInfo.loadLabel(pm).toString());
            apps.put(app);
        }
        JSObject result = new JSObject();
        result.put("apps", apps);
        call.resolve(result);
    }

    @PluginMethod
    public void openAccessSettings(PluginCall call) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            ComponentName service = new ComponentName(getContext(), PaymentNotificationService.class);
            try {
                getActivity().startActivity(
                    new Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
                        Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                        service.flattenToString()
                    )
                );
                call.resolve();
                return;
            } catch (ActivityNotFoundException e) {
                // 이 화면이 없는 기기는 아래의 전체 목록 화면으로 연다
            }
        }
        getActivity().startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
        call.resolve();
    }

    /** 실패했거나 대기 중인 거래를 지금 다시 전송 */
    @PluginMethod
    public void retry(PluginCall call) {
        new Thread(() -> {
            store.retryFailed();
            TransactionSender.sendOrSchedule(getContext());
            call.resolve();
        }).start();
    }

    @PluginMethod
    public void clearLog(PluginCall call) {
        store.clearLog();
        call.resolve();
    }
}
