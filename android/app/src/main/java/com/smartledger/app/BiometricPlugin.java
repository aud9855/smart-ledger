package com.smartledger.app;

import androidx.biometric.BiometricManager;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

/**
 * 화면 잠금을 지문으로 푸는 플러그인.
 * 화면을 가리는 용도라 암호화 키는 쓰지 않는다 (데이터 보호는 로그인과 DB 정책이 맡는다).
 */
@CapacitorPlugin(name = "Biometric")
public class BiometricPlugin extends Plugin {

    private static final int AUTHENTICATORS = BiometricManager.Authenticators.BIOMETRIC_WEAK;

    private boolean isPrompting = false;

    /** @return available, reason (ok / none_enrolled / no_hardware / unavailable) */
    @PluginMethod
    public void isAvailable(PluginCall call) {
        int result = BiometricManager.from(getContext()).canAuthenticate(AUTHENTICATORS);
        String reason;
        switch (result) {
            case BiometricManager.BIOMETRIC_SUCCESS:
                reason = "ok";
                break;
            case BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED:
                reason = "none_enrolled";
                break;
            case BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE:
                reason = "no_hardware";
                break;
            default:
                reason = "unavailable";
        }
        JSObject out = new JSObject();
        out.put("available", result == BiometricManager.BIOMETRIC_SUCCESS);
        out.put("reason", reason);
        call.resolve(out);
    }

    /** @return verified, canceled (사용자가 닫거나 다른 방법을 고름), message */
    @PluginMethod
    public void authenticate(PluginCall call) {
        String title = call.getString("title", "지문으로 잠금 해제");
        String cancelText = call.getString("cancelText", "취소");
        getActivity().runOnUiThread(() -> {
            if (isPrompting) {
                call.reject("이미 지문 확인 중입니다.");
                return;
            }
            isPrompting = true;
            BiometricPrompt prompt = new BiometricPrompt(
                getActivity(),
                ContextCompat.getMainExecutor(getContext()),
                new BiometricPrompt.AuthenticationCallback() {
                    @Override
                    public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                        isPrompting = false;
                        call.resolve(result(true, false, ""));
                    }

                    @Override
                    public void onAuthenticationError(int code, CharSequence message) {
                        isPrompting = false;
                        boolean canceled =
                            code == BiometricPrompt.ERROR_USER_CANCELED ||
                            code == BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
                            code == BiometricPrompt.ERROR_CANCELED;
                        call.resolve(result(false, canceled, String.valueOf(message)));
                    }
                    // 한 번 틀린 경우(onAuthenticationFailed)는 창이 그대로 다시 받으므로 기다린다
                }
            );
            BiometricPrompt.PromptInfo info = new BiometricPrompt.PromptInfo.Builder()
                .setTitle(title)
                .setNegativeButtonText(cancelText)
                .setAllowedAuthenticators(AUTHENTICATORS)
                .setConfirmationRequired(false)
                .build();
            prompt.authenticate(info);
        });
    }

    private static JSObject result(boolean verified, boolean canceled, String message) {
        JSObject out = new JSObject();
        out.put("verified", verified);
        out.put("canceled", canceled);
        out.put("message", message);
        return out;
    }
}
