package com.example.forcedproxy

import android.app.AlertDialog
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.VpnService
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private lateinit var policyManager: PolicyManager
    private lateinit var settingsLayout: LinearLayout
    private lateinit var statusText: TextView
    private lateinit var hostInput: EditText
    private lateinit var portInput: EditText
    private lateinit var blockInAppCheck: CheckBox
    private lateinit var blockOnlyExcludedCheck: CheckBox
    private lateinit var searchInput: EditText
    private lateinit var showAllSystemCheck: CheckBox
    private lateinit var appListContainer: LinearLayout

    private data class AppEntry(
        val label: String,
        val packageName: String,
        val isLaunchable: Boolean
    )

    private var allApps: List<AppEntry> = emptyList()
    private val selectedPackages = mutableSetOf<String>()

    private val vpnPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        applyPoliciesAndCheckAccessibility()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        policyManager = PolicyManager(this)
        selectedPackages.addAll(policyManager.getExcludedApps())

        buildUi()
        settingsLayout.visibility = View.GONE

        if (!policyManager.isPinSet()) {
            showSetPinDialog()
        } else {
            showVerifyPinDialog()
        }
    }

    private fun updateStatusText(enforced: Boolean) {
        statusText.text = when {
            !policyManager.isDeviceOwner() ->
                "상태: 일반 앱 (ADB로 Device Owner 권한 부여 필요)"
            enforced ->
                "상태: 보호 활성 (삭제 불가 / 초기화 차단 / 안전모드 차단)"
            else ->
                "상태: 보호 정책 해제됨 (삭제 및 초기화 가능)"
        }
    }

    private fun buildUi() {
        val root = ScrollView(this)
        settingsLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 48, 48, 48)
        }

        statusText = TextView(this).apply {
            textSize = 15f
            setPadding(0, 0, 0, 24)
        }
        updateStatusText(policyManager.isDeviceOwner())

        hostInput = EditText(this).apply {
            hint = "프록시 호스트 (예: 192.168.1.100)"
            setText(policyManager.getProxyHost())
        }

        portInput = EditText(this).apply {
            hint = "프록시 포트 (예: 8080)"
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(policyManager.getProxyPort().toString())
        }

        blockInAppCheck = CheckBox(this).apply {
            text = "인앱 브라우저 차단 (WebView / Custom Tab 차단)"
            isChecked = policyManager.isInAppBrowserBlocked()
            setPadding(0, 16, 0, 8)
            setOnCheckedChangeListener { _, isChecked ->
                blockOnlyExcludedCheck.isEnabled = isChecked
            }
        }

        blockOnlyExcludedCheck = CheckBox(this).apply {
            text = "└ 프록시 예외 앱에서만 인앱 브라우저 차단 (일반 앱 로그인 유지)"
            isChecked = policyManager.isBlockOnlyExcludedApps()
            isEnabled = blockInAppCheck.isChecked
            setPadding(24, 0, 0, 16)
        }

        val saveBtn = Button(this).apply {
            text = "프록시 및 보호 정책 강제 적용"
            setOnClickListener { saveAndApply() }
        }

        val changePinBtn = Button(this).apply {
            text = "PIN 변경"
            setOnClickListener { showSetPinDialog() }
        }

        val releaseBtn = Button(this).apply {
            text = "모든 보호 정책 해제 (삭제/초기화 허용)"
            setOnClickListener {
                policyManager.releasePolicies()
                updateStatusText(false)
                Toast.makeText(
                    this@MainActivity,
                    "보호 정책 및 관리자 권한이 해제되었습니다.",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

        val listTitle = TextView(this).apply {
            text = "\n[프록시 예외 앱 선택]"
            textSize = 16f
            setPadding(0, 24, 0, 8)
        }

        searchInput = EditText(this).apply {
            hint = "앱 이름 또는 패키지명 검색 (예: 메시지, samsung)"
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    renderAppList()
                }
                override fun afterTextChanged(s: Editable?) {}
            })
        }

        showAllSystemCheck = CheckBox(this).apply {
            text = "백그라운드 시스템 서비스까지 모두 표시"
            isChecked = false
            setOnCheckedChangeListener { _, _ -> renderAppList() }
        }

        appListContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        cacheInstalledApps()
        renderAppList()

        settingsLayout.addView(statusText)
        settingsLayout.addView(hostInput)
        settingsLayout.addView(portInput)
        settingsLayout.addView(blockInAppCheck)
        settingsLayout.addView(blockOnlyExcludedCheck)
        settingsLayout.addView(saveBtn)
        settingsLayout.addView(changePinBtn)
        settingsLayout.addView(releaseBtn)
        settingsLayout.addView(listTitle)
        settingsLayout.addView(searchInput)
        settingsLayout.addView(showAllSystemCheck)
        settingsLayout.addView(appListContainer)

        root.addView(settingsLayout)
        setContentView(root)
    }

    private fun cacheInstalledApps() {
        val pm = packageManager
        allApps = pm.getInstalledApplications(0)
            .filter { it.packageName != packageName }
            .map { info ->
                val isUserApp = (info.flags and ApplicationInfo.FLAG_SYSTEM) == 0
                val hasLauncher = pm.getLaunchIntentForPackage(info.packageName) != null
                AppEntry(
                    label = pm.getApplicationLabel(info).toString(),
                    packageName = info.packageName,
                    isLaunchable = isUserApp || hasLauncher
                )
            }
            .sortedWith(compareBy({ !selectedPackages.contains(it.packageName) }, { it.label }))
    }

    private fun renderAppList() {
        appListContainer.removeAllViews()
        val query = searchInput.text.toString().trim().lowercase()
        val includeBackgroundSystem = showAllSystemCheck.isChecked

        val filtered = allApps.filter { app ->
            val typeMatch = includeBackgroundSystem || app.isLaunchable || selectedPackages.contains(app.packageName)
            val queryMatch = query.isEmpty() ||
                app.label.lowercase().contains(query) ||
                app.packageName.lowercase().contains(query)
            typeMatch && queryMatch
        }

        for (app in filtered) {
            val checkBox = CheckBox(this).apply {
                text = "${app.label}\n(${app.packageName})"
                setPadding(0, 12, 0, 12)
                isChecked = selectedPackages.contains(app.packageName)
                setOnCheckedChangeListener { _, isChecked ->
                    if (isChecked) {
                        selectedPackages.add(app.packageName)
                    } else {
                        selectedPackages.remove(app.packageName)
                    }
                }
            }
            appListContainer.addView(checkBox)
        }
    }
    private fun saveAndApply() {
        val host = hostInput.text.toString().trim()
        val port = portInput.text.toString().toIntOrNull() ?: 0

        if (host.isBlank() || port !in 1..65535) {
            Toast.makeText(this, "유효한 프록시 주소와 포트를 입력하세요.", Toast.LENGTH_SHORT).show()
            return
        }

        policyManager.saveProxyConfig(host, port, selectedPackages.toSet())
        policyManager.setInAppBrowserBlocked(
            blockInAppCheck.isChecked,
            blockOnlyExcludedCheck.isChecked
        )

        val vpnIntent = VpnService.prepare(this)
        if (vpnIntent != null) {
            vpnPermissionLauncher.launch(vpnIntent)
        } else {
            applyPoliciesAndCheckAccessibility()
        }
    }

    private fun applyPoliciesAndCheckAccessibility() {
        policyManager.enforcePolicies()
        updateStatusText(true)

        if (blockInAppCheck.isChecked && !policyManager.isAccessibilityServiceEnabled()) {
            Toast.makeText(
                this,
                "접근성 설정에서 ForcedProxy 서비스를 켜주세요.",
                Toast.LENGTH_LONG
            ).show()
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        } else {
            Toast.makeText(this, "설정이 저장되고 강제 적용되었습니다.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showSetPinDialog() {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            hint = "새 PIN 입력 (4자리 이상)"
        }

        AlertDialog.Builder(this)
            .setTitle("관리자 PIN 설정")
            .setView(input)
            .setCancelable(false)
            .setPositiveButton("저장") { _, _ ->
                val pin = input.text.toString()
                if (pin.length >= 4) {
                    policyManager.setPin(pin)
                    settingsLayout.visibility = View.VISIBLE
                } else {
                    Toast.makeText(this, "4자리 이상 입력하세요.", Toast.LENGTH_SHORT).show()
                    showSetPinDialog()
                }
            }
            .show()
    }

    private fun showVerifyPinDialog() {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            hint = "PIN 입력"
        }

        AlertDialog.Builder(this)
            .setTitle("설정 잠금 해제")
            .setView(input)
            .setCancelable(false)
            .setPositiveButton("확인") { _, _ ->
                if (policyManager.verifyPin(input.text.toString())) {
                    settingsLayout.visibility = View.VISIBLE
                } else {
                    Toast.makeText(this, "PIN이 일치하지 않습니다.", Toast.LENGTH_SHORT).show()
                    showVerifyPinDialog()
                }
            }
            .show()
    }
}
