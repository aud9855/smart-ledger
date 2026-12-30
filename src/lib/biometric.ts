import { Capacitor, registerPlugin } from '@capacitor/core';

// ==========================================
// 지문으로 화면 잠금 해제 (안드로이드 앱 전용, android/.../BiometricPlugin.java)
// ==========================================

export type BiometricReason = 'ok' | 'none_enrolled' | 'no_hardware' | 'unavailable';

interface BiometricPlugin {
  isAvailable(): Promise<{ available: boolean; reason: BiometricReason }>;
  authenticate(options: { title: string; cancelText: string }): Promise<{
    verified: boolean;
    canceled: boolean;
    message: string;
  }>;
}

const Biometric = registerPlugin<BiometricPlugin>('Biometric');

/** 안드로이드 앱에서만 true. 웹·PWA·PC에는 지문 잠금이 없다 */
export const isBiometricSupported = Capacitor.isPluginAvailable('Biometric');

export async function checkBiometric(): Promise<BiometricReason> {
  if (!isBiometricSupported) return 'no_hardware';
  try {
    return (await Biometric.isAvailable()).reason;
  } catch (err) {
    console.error('지문 사용 가능 여부 확인 실패:', err);
    return 'unavailable';
  }
}

/** @returns 지문이 맞으면 true, 취소·실패면 false (실패 이유는 message) */
export async function verifyFingerprint(
  cancelText: string
): Promise<{ verified: boolean; canceled: boolean; message: string }> {
  try {
    return await Biometric.authenticate({ title: '스마트 가계부 잠금 해제', cancelText });
  } catch (err) {
    console.error('지문 확인 실패:', err);
    return { verified: false, canceled: false, message: '지문을 확인하지 못했습니다.' };
  }
}
