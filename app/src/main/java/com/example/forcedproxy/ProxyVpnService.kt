package com.example.forcedproxy

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ProxyInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor

class ProxyVpnService : VpnService() {

    companion object {
        const val ACTION_RESTART = "com.example.forcedproxy.RESTART"
        private const val CHANNEL_ID = "proxy_vpn_channel"
    }

    private var vpnInterface: ParcelFileDescriptor? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(1, createNotification())
        establishProxyVpn()
        return START_STICKY
    }

    private fun establishProxyVpn() {
        vpnInterface?.close()

        val policyManager = PolicyManager(this)
        val host = policyManager.getProxyHost()
        val port = policyManager.getProxyPort()

        if (host.isBlank() || port <= 0) return

        val builder = Builder()
            .setSession("ForcedHttpProxy")
            .addAddress("10.0.0.2", 32)

        val excluded = policyManager.getExcludedApps().toMutableSet().apply {
            add(packageName)
        }

        for (pkg in excluded) {
            try {
                builder.addDisallowedApplication(pkg)
            } catch (_: PackageManager.NameNotFoundException) {
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val proxyInfo = ProxyInfo.buildDirectProxy(host, port)
            builder.setHttpProxy(proxyInfo)
        }

        vpnInterface = builder.establish()
    }

    private fun createNotification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "프록시 보호 서비스",
            NotificationManager.IMPORTANCE_LOW
        )
        manager.createNotificationChannel(channel)

        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("HTTP 프록시 정책 적용 중")
            .setContentText("관리자 정책에 의해 보호되고 있습니다.")
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .build()
    }

    override fun onDestroy() {
        vpnInterface?.close()
        super.onDestroy()
    }
}
