package com.example.forcedproxy

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.UserManager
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

    fun isDeviceOwner(): Boolean = dpm.isDeviceOwnerApp(context.packageName)

    fun enforcePolicies() {
        if (!isDeviceOwner()) return

        dpm.setUninstallBlocked(adminComponent, context.packageName, true)
        dpm.addUserRestriction(adminComponent, UserManager.DISALLOW_FACTORY_RESET)
        dpm.addUserRestriction(adminComponent, UserManager.DISALLOW_SAFE_BOOT)
        dpm.addUserRestriction(adminComponent, UserManager.DISALLOW_CONFIG_VPN)

        val host = getProxyHost()
        val port = getProxyPort()
        if (host.isNotBlank() && port in 1..65535) {
            val excluded = getExcludedApps()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                dpm.setAlwaysOnVpnPackage(adminComponent, context.packageName, true, excluded)
            } else {
                dpm.setAlwaysOnVpnPackage(adminComponent, context.packageName, true)
            }

            val intent = Intent(context, ProxyVpnService::class.java).apply {
                action = ProxyVpnService.ACTION_RESTART
            }
            context.startForegroundService(intent)
        }
    }

    fun releasePolicies() {
        if (!isDeviceOwner()) return
        dpm.setAlwaysOnVpnPackage(adminComponent, null, false)
        dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_FACTORY_RESET)
        dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_SAFE_BOOT)
        dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_CONFIG_VPN)
        dpm.setUninstallBlocked(adminComponent, context.packageName, false)
    }
}
