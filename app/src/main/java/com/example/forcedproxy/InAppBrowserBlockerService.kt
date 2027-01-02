package com.example.forcedproxy

import android.accessibilityservice.AccessibilityService
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast

class InAppBrowserBlockerService : AccessibilityService() {

    companion object {
        // 독립 실행 시 허용할 일반 웹 브라우저 (일반 브라우저는 강제 프록시를 거침)
        private val STANDALONE_BROWSERS = setOf(
            "com.android.chrome",
            "com.sec.android.app.sbrowser",
            "org.mozilla.firefox",
            "com.naver.whale",
            "com.microsoft.emmx",
            "com.brave.browser",
            "com.opera.browser"
        )

        // 인앱 브라우저 전용 액티비티 키워드
        private val IN_APP_ACTIVITY_KEYWORDS = listOf(
            "customtab",
            "inappbrowser",
            "webviewactivity",
            "browseractivity"
        )
    }

    private lateinit var policyManager: PolicyManager
    private var lastBlockTimestamp = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        policyManager = PolicyManager(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (!::policyManager.isInitialized) {
            policyManager = PolicyManager(this)
        }

        if (!policyManager.isInAppBrowserBlocked()) return

        val pkgName = event.packageName?.toString() ?: return
        if (pkgName == packageName || pkgName == "com.android.systemui") return

        val className = event.className?.toString()?.lowercase() ?: ""

        // 1. 크롬/삼성인터넷 등 브라우저 패키지라도 Custom Tab(인앱 탭)으로 열린 경우 차단
        if (STANDALONE_BROWSERS.contains(pkgName)) {
            if (className.contains("customtab")) {
                blockAndNotify()
            }
            return
        }

        // 2. "프록시 예외 앱에서만 차단" 옵션이 켜져 있다면 예외 목록에 없는 앱은 통과
        if (policyManager.isBlockOnlyExcludedApps() &&
            !policyManager.getExcludedApps().contains(pkgName)
        ) {
            return
        }

        // 3. 액티비티 이름 자체가 인앱 브라우저인 경우 즉시 차단
        if (IN_APP_ACTIVITY_KEYWORDS.any { className.contains(it) }) {
            blockAndNotify()
            return
        }

        // 4. 화면 뷰 계층 내부에 WebView가 렌더링되었는지 검사
        val rootNode = rootInActiveWindow ?: return
        if (containsWebView(rootNode, 0)) {
            blockAndNotify()
        }
    }

    private fun containsWebView(node: AccessibilityNodeInfo?, depth: Int): Boolean {
        if (node == null || depth > 15) return false

        val cls = node.className?.toString() ?: ""
        if (cls == "android.webkit.WebView" || cls.endsWith(".WebView")) {
            return true
        }

        for (i in 0 until node.childCount) {
            if (containsWebView(node.getChild(i), depth + 1)) {
                return true
            }
        }
        return false
    }

    private fun blockAndNotify() {
        val now = SystemClock.elapsedRealtime()
        // 연속 뒤로가기로 호스트 앱 전체가 종료되는 것을 방지 (0.8초 디바운스)
        if (now - lastBlockTimestamp < 800L) return
        lastBlockTimestamp = now

        performGlobalAction(GLOBAL_ACTION_BACK)
        Toast.makeText(
            applicationContext,
            "보안 정책에 의해 인앱 브라우저가 차단되었습니다.",
            Toast.LENGTH_SHORT
        ).show()
    }

    override fun onInterrupt() {
    }
}
