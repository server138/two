package com.example.forcedproxy

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.UserManager
import android.provider.Settings
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.security.MessageDigest

class PolicyManager(private val context: Context) {

    private val masterKey = MasterKey.Builder(context)
        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
        .build()

    private val prefs = EncryptedSharedPreferences.create(
        context,
        "secure_proxy_prefs",
        masterKey,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    private val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
    private val adminComponent = ComponentName(context, MyDeviceAdminReceiver::class.java)

    // --- 1. PIN 관리 ---
    fun isPinSet(): Boolean = prefs.contains("pin_hash")

    fun setPin(pin: String) {
        prefs.edit().putString("pin_hash", sha256(pin)).apply()
    }

    fun verifyPin(inputPin: String): Boolean {
        val saved = prefs.getString("pin_hash", null) ?: return false
        return saved == sha256(inputPin)
    }

    private fun sha256(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
        return bytes.joinToString("") { "%02x".format(it) }
    }

    // --- 2. 프록시 및 예외 앱 설정 ---
    fun saveProxyConfig(host: String, port: Int, excludedPackages: Set<String>) {
        prefs.edit()
            .putString("proxy_host", host.trim())
            .putInt("proxy_port", port)
            .putStringSet("excluded_apps", excludedPackages)
            .apply()
    }

    fun getProxyHost(): String = prefs.getString("proxy_host", "") ?: ""
    fun getProxyPort(): Int = prefs.getInt("proxy_port", 8080)
    fun getExcludedApps(): Set<String> = prefs.getStringSet("excluded_apps", emptySet()) ?: emptySet()

    // --- 3. 인앱 브라우저 차단 설정 ---
    fun setInAppBrowserBlocked(blocked: Boolean, onlyExcludedApps: Boolean) {
        prefs.edit()
            .putBoolean("block_in_app_browser", blocked)
            .putBoolean("block_only_excluded_apps", onlyExcludedApps)
            .apply()
    }

    fun isInAppBrowserBlocked(): Boolean = prefs.getBoolean("block_in_app_browser", true)
    fun isBlockOnlyExcludedApps(): Boolean = prefs.getBoolean("block_only_excluded_apps", false)

    fun isAccessibilityServiceEnabled(): Boolean {
        val expectedService = "${context.packageName}/${InAppBrowserBlockerService::class.java.name}"
        val enabledServices = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabledServices.split(':').any { it.equals(expectedService, ignoreCase = true) }
    }

    // --- 4. 기기 정책 강제 적용 ---
    fun isDeviceOwner(): Boolean = dpm.isDeviceOwnerApp(context.packageName)

    fun enforcePolicies() {
        if (isDeviceOwner()) {
            // 앱 삭제 차단
            dpm.setUninstallBlocked(adminComponent, context.packageName, true)

            // 기기 초기화, 안전모드 부팅, VPN 설정 변경 차단
            dpm.addUserRestriction(adminComponent, UserManager.DISALLOW_FACTORY_RESET)
            dpm.addUserRestriction(adminComponent, UserManager.DISALLOW_SAFE_BOOT)
            dpm.addUserRestriction(adminComponent, UserManager.DISALLOW_CONFIG_VPN)

            // 상시 VPN 강제 및 예외 앱 허용
            val excluded = getExcludedApps()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                dpm.setAlwaysOnVpnPackage(adminComponent, context.packageName, true, excluded)
            } else {
                dpm.setAlwaysOnVpnPackage(adminComponent, context.packageName, true)
            }

            // 인앱 브라우저 차단용 접근성 서비스 잠금
            applyAccessibilityPolicy()
        }

        // VPN 프록시 서비스 시작 및 재적용
        val intent = Intent(context, ProxyVpnService::class.java).apply {
            action = ProxyVpnService.ACTION_RESTART
        }
        context.startForegroundService(intent)
    }

    private fun applyAccessibilityPolicy() {
        if (!isDeviceOwner()) return
        val serviceComponent = "${context.packageName}/${InAppBrowserBlockerService::class.java.name}"

        if (isInAppBrowserBlocked()) {
            // 본 앱의 접근성 서비스만 허용하도록 잠금 (임의 해제 차단)
            dpm.setPermittedAccessibilityServices(adminComponent, listOf(context.packageName))
            try {
                @Suppress("DEPRECATION")
                dpm.setSecureSetting(
                    adminComponent,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                    serviceComponent
                )
                @Suppress("DEPRECATION")
                dpm.setSecureSetting(
                    adminComponent,
                    Settings.Secure.ACCESSIBILITY_ENABLED,
                    "1"
                )
            } catch (_: Exception) {
                // 제조사 보안 정책으로 자동 활성화가 제한된 경우 MainActivity에서 설정 화면 유도
            }
        } else {
            dpm.setPermittedAccessibilityServices(adminComponent, null)
        }
    }

    // --- 5. 모든 보호 정책 및 관리자 권한 해제 ---
    fun releasePolicies() {
        if (isDeviceOwner()) {
            dpm.setAlwaysOnVpnPackage(adminComponent, null, false)
            dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_FACTORY_RESET)
            dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_SAFE_BOOT)
            dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_CONFIG_VPN)
            dpm.setPermittedAccessibilityServices(adminComponent, null)
            dpm.setUninstallBlocked(adminComponent, context.packageName, false)
        }

        // 일반 기기 관리자 권한 반납 (앱 삭제 가능 상태로 전환)
        if (dpm.isAdminActive(adminComponent)) {
            dpm.removeActiveAdmin(adminComponent)
        }
    }
}
