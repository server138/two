# ForcedProxy (Android Device Owner HTTP 프록시 및 보호 앱)

## 주요 기능
1. **HTTP 프록시 강제**: `VpnService.Builder.setHttpProxy()`와 `setAlwaysOnVpnPackage()`를 통해 시스템 전체 HTTP 프록시를 강제하고 우회를 차단합니다.
2. **앱 단위 예외 설정**: 선택한 앱은 `addDisallowedApplication()` 및 `lockdownAllowlist`에 등록되어 프록시를 거치지 않고 직접 통신합니다.
3. **강력한 보호 정책 (Device Owner)**:
   - 앱 삭제 차단 (`setUninstallBlocked`)
   - 기기 초기화 차단 (`UserManager.DISALLOW_FACTORY_RESET`)
   - 안전모드 부팅 차단 (`UserManager.DISALLOW_SAFE_BOOT`)
   - VPN 설정 변경 차단 (`UserManager.DISALLOW_CONFIG_VPN`)
4. **PIN 잠금**: SHA-256 해시와 `EncryptedSharedPreferences`로 관리자 설정 화면 접근 및 정책 해제를 보호합니다.

## 빌드 및 Device Owner 등록 방법
1. Android Studio에서 본 프로젝트 폴더(`ForcedProxy`)를 엽니다.
2. Gradle 동기화 후 APK를 빌드하여 대상 Android 10(API 29) 이상 기기에 설치합니다.
3. 기기의 **[설정] -> [계정]**에서 Google 및 제조사 계정을 모두 로그아웃합니다.
4. USB 디버깅 활성화 후 PC 터미널에서 아래 명령어를 실행합니다:
   ```bash
   adb shell dpm set-device-owner com.example.forcedproxy/.MyDeviceAdminReceiver
   ```
5. 앱을 실행하여 PIN을 설정하고 프록시 주소/포트 및 예외 앱을 지정한 뒤 **프록시 및 보호 정책 강제 적용**을 누릅니다.
