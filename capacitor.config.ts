import type { CapacitorConfig } from '@capacitor/cli';

const config: CapacitorConfig = {
  appId: 'com.smartledger.app',
  appName: '스마트 가계부',
  webDir: 'dist',
  server: {
    androidScheme: 'https',
  },
  plugins: {
    // 앱 화면이 항상 밝으므로 휴대폰이 다크 모드여도 시계·배터리 글자를 어둡게 표시
    SystemBars: { style: 'LIGHT' },
  },
};

export default config;
