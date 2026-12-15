package com.jarvis.assistant.ui.home

import android.Manifest
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.jarvis.assistant.JarvisApp
import com.jarvis.assistant.R
import com.jarvis.assistant.background.JarvisConversationService
import com.jarvis.assistant.data.model.ConversationState
import com.jarvis.assistant.databinding.ActivityMainBinding
import com.jarvis.assistant.security.AppIdentityVerifier
import com.jarvis.assistant.ui.chat.ChatFragment
import com.jarvis.assistant.ui.chat.ChatHistoryBottomSheet
import com.jarvis.assistant.ui.settings.SettingsFragment
import com.jarvis.assistant.util.PermissionHelper
import com.jarvis.assistant.util.ThemeManager
import com.jarvis.assistant.vision.ScreenCaptureManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    companion object {
        const val TAB_HOME = 0
        const val TAB_CHAT = 1
        const val TAB_SETTINGS = 2
        const val TAB_UPDATES = 3
    }

    private lateinit var binding: ActivityMainBinding
    val viewModel: MainViewModel by viewModels()
    private var activeSnackbar: Snackbar? = null

    private var currentTab = TAB_HOME
    private val homeFragment by lazy { HomeFragment() }
    private val chatFragment by lazy { ChatFragment() }
    private val settingsFragment by lazy { SettingsFragment() }
    private val updatesFragment by lazy { UpdatesFragment() }

    private val requestAudioPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted: Boolean ->
        if (isGranted) {
            checkPermissionsAndStart()
        } else {
            Toast.makeText(
                this,
                "Microphone permission is required for voice conversation.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private var askedCallPermissionsThisLaunch = false

    private val requestCallPermissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        checkPermissionsAndStart()
    }

    private val requestNotificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted: Boolean ->
        if (isGranted) {
            checkPermissionsAndStart()
        } else {
            Toast.makeText(
                this,
                "Notification permission is required to run in the background.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private val mediaProjectionManager by lazy {
        getSystemService(MEDIA_PROJECTION_SERVICE) as android.media.projection.MediaProjectionManager
    }

    val screenCaptureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK && result.data != null) {
            try {
                if (!JarvisConversationService.isSessionOn.value || JarvisConversationService.connectionStatus.value != "LIVE") {
                    Toast.makeText(this, "Start Jarvis and wait for LIVE before sharing your screen.", Toast.LENGTH_LONG).show()
                    return@registerForActivityResult
                }
                if (!JarvisConversationService.elevateToMediaProjection()) {
                    Toast.makeText(this, "Could not start Android's screen-capture service.", Toast.LENGTH_LONG).show()
                    return@registerForActivityResult
                }
                val projection = mediaProjectionManager.getMediaProjection(result.resultCode, result.data!!)
                val metrics = android.util.DisplayMetrics()
                @Suppress("DEPRECATION")
                windowManager.defaultDisplay.getRealMetrics(metrics)
                val started = JarvisConversationService.startScreenCapture(projection, metrics)
                if (!started) {
                    JarvisConversationService.demoteFromMediaProjection()
                    Toast.makeText(this, "Android did not start screen capture. Please try again.", Toast.LENGTH_LONG).show()
                    return@registerForActivityResult
                }
                Toast.makeText(this, "Checking screen capture…", Toast.LENGTH_SHORT).show()
                lifecycleScope.launch {
                    delay(2500L)
                    val captureManager = ScreenCaptureManager.getInstance()
                    if (!captureManager.isSharing.value) return@launch
                    if (captureManager.hasReceivedFrame.value) {
                        Toast.makeText(this@MainActivity, "Screen sharing is live. Jarvis is receiving screen frames.", Toast.LENGTH_LONG).show()
                    } else {
                        JarvisConversationService.stopScreenCapture()
                        Toast.makeText(this@MainActivity, "No screen frames arrived, so sharing was stopped. Please try again.", Toast.LENGTH_LONG).show()
                    }
                }
            } catch (e: Exception) {
                android.util.Log.e("MainActivity", "Error starting MediaProjection: ${e.message}", e)
                JarvisConversationService.demoteFromMediaProjection()
                Toast.makeText(this, "Screen capture failed: ${e.message}", Toast.LENGTH_LONG).show()
            }
        } else {
            Toast.makeText(this, "Screen capture permission denied.", Toast.LENGTH_SHORT).show()
        }
    }

    private var appliedThemeKey: String = ""
    private var appliedCustomHex: String = ""

    fun toggleScreenShare() {
        if (ScreenCaptureManager.getInstance().isSharing.value) {
            JarvisConversationService.stopScreenCapture()
            Toast.makeText(this, "Screen sharing stopped.", Toast.LENGTH_SHORT).show()
        } else {
            if (!JarvisConversationService.isSessionOn.value || JarvisConversationService.connectionStatus.value != "LIVE") {
                Toast.makeText(this, "Start Jarvis and wait for LIVE before sharing your screen.", Toast.LENGTH_LONG).show()
                return
            }
            screenCaptureLauncher.launch(mediaProjectionManager.createScreenCaptureIntent())
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.applyTheme(this)
        val prefs = JarvisApp.instance.preferences
        appliedThemeKey = prefs.appTheme
        appliedCustomHex = prefs.customThemeColor
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        if (!AppIdentityVerifier.isTrustedRelease(this)) {
            MaterialAlertDialogBuilder(this)
                .setTitle("App integrity check failed")
                .setMessage("This JARVIS build is not signed with the configured official release certificate. Sensitive features have been blocked.")
                .setCancelable(false)
                .setPositiveButton("Close") { _, _ -> finish() }
                .show()
            return
        }

        currentTab = savedInstanceState?.getInt("CURRENT_TAB", TAB_HOME) ?: TAB_HOME

        // Clear any old restored fragments to prevent ghost overlapping
        val existingFragments = supportFragmentManager.fragments
        if (existingFragments.isNotEmpty()) {
            val trans = supportFragmentManager.beginTransaction()
            for (fragment in existingFragments) {
                trans.remove(fragment)
            }
            trans.commitNowAllowingStateLoss()
        }

        val trans = supportFragmentManager.beginTransaction()
            .add(R.id.fragmentContainer, homeFragment, "TAB_0")
            .add(R.id.fragmentContainer, chatFragment, "TAB_1")
            .add(R.id.fragmentContainer, settingsFragment, "TAB_2")
            .add(R.id.fragmentContainer, updatesFragment, "TAB_3")

        val allTabs = listOf(
            TAB_HOME to homeFragment,
            TAB_CHAT to chatFragment,
            TAB_SETTINGS to settingsFragment,
            TAB_UPDATES to updatesFragment
        )

        allTabs.forEach { (tabId, frag) ->
            if (tabId == currentTab) {
                trans.show(frag)
            } else {
                trans.hide(frag)
            }
        }
        trans.commitNow()

        setupNavigationDock()
        selectTab(currentTab)
        observeViewModel()
        checkForAppUpdates(force = false)

        // Keep MYRA completely silent on app open; personality & greeting activate ONLY when START is tapped.

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (currentTab != TAB_HOME) {
                    selectTab(TAB_HOME)
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                    isEnabled = true
                }
            }
        })
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("CURRENT_TAB", currentTab)
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshSettings()
        val prefs = JarvisApp.instance.preferences
        if (appliedThemeKey != prefs.appTheme || appliedCustomHex != prefs.customThemeColor) {
            appliedThemeKey = prefs.appTheme
            appliedCustomHex = prefs.customThemeColor
            recreate()
        } else {
            applySystemBarsForTab(currentTab)
        }
        applyRgbEdgeLightConfig()
    }

    fun checkForAppUpdates(force: Boolean) {
        val checker = com.jarvis.assistant.updater.GitHubReleaseUpdateChecker(this)
        lifecycleScope.launch {
            when (val res = checker.checkForUpdates(force = force)) {
                is com.jarvis.assistant.updater.GitHubReleaseUpdateChecker.CheckResult.UpdateAvailable -> {
                    val meta = res.metadata
                    if (!force && !meta.mandatory && checker.isDismissed(meta)) return@launch
                    if (!isFinishing && supportFragmentManager.findFragmentByTag(com.jarvis.assistant.updater.JarvisUpdateDialogFragment.TAG) == null) {
                        com.jarvis.assistant.updater.JarvisUpdateDialogFragment
                            .newInstance(meta, res.currentVersionName, res.currentVersionCode)
                            .show(supportFragmentManager, com.jarvis.assistant.updater.JarvisUpdateDialogFragment.TAG)
                    }
                }
                is com.jarvis.assistant.updater.GitHubReleaseUpdateChecker.CheckResult.UpToDate -> {
                    if (force) {
                        Toast.makeText(
                            this@MainActivity,
                            "JARVIS v${res.currentVersionName} (${res.currentVersionCode}) is up to date.",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
                is com.jarvis.assistant.updater.GitHubReleaseUpdateChecker.CheckResult.Error -> {
                    if (force) {
                        Toast.makeText(this@MainActivity, res.message, Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    private fun applyRgbEdgeLightConfig() {
        val prefs = JarvisApp.instance.preferences
        binding.rgbEdgeGlowView.applyConfig(
            enabled = prefs.rgbEdgeLightEnabled,
            preset = prefs.rgbEdgePreset,
            mode = prefs.rgbEdgeMode,
            thicknessDp = prefs.rgbEdgeThicknessDp,
            glowIntensity = prefs.rgbEdgeIntensity,
            speed = prefs.rgbEdgeSpeed
        )
    }

    private fun setupNavigationDock() {
        binding.tabHistory.setOnClickListener {
            openChatHistory()
        }
        binding.tabHome.setOnClickListener {
            selectTab(TAB_HOME)
        }
        binding.tabAbout.setOnClickListener {
            selectTab(TAB_UPDATES)
        }
    }

    fun openChatHistory() {
        ChatHistoryBottomSheet.newInstance().show(supportFragmentManager, ChatHistoryBottomSheet.TAG)
    }

    fun selectTab(tab: Int) {
        val previousTab = currentTab
        currentTab = tab

        val tabs = listOf(
            TAB_HOME to homeFragment,
            TAB_CHAT to chatFragment,
            TAB_SETTINGS to settingsFragment,
            TAB_UPDATES to updatesFragment
        )

        val trans = supportFragmentManager.beginTransaction()
        tabs.forEach { (tabId, frag) ->
            if (frag.isAdded) {
                if (tabId == tab) trans.show(frag) else trans.hide(frag)
            }
        }
        trans.commitNowAllowingStateLoss()

        tabs.forEach { (tabId, frag) ->
            val v = frag.view
            if (v != null) {
                if (tabId == tab) {
                    v.visibility = View.VISIBLE
                    if (tabId != TAB_HOME) {
                        ThemeManager.applyDynamicBackground(v)
                    }
                    if (previousTab != tab) {
                        v.alpha = 0f
                        v.translationX = if (tab > previousTab) 16f else -16f
                        v.animate().cancel()
                        v.animate()
                            .alpha(1f)
                            .translationX(0f)
                            .setDuration(180L)
                            .setInterpolator(android.view.animation.DecelerateInterpolator())
                            .start()
                    } else {
                        v.alpha = 1f
                        v.translationX = 0f
                    }
                } else {
                    v.animate().cancel()
                    v.visibility = View.GONE
                }
            }
        }

        applySystemBarsForTab(tab)
        updateDockUI(tab)

        if (previousTab == TAB_CHAT && tab != TAB_CHAT) {
            val imm = getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager
            currentFocus?.let { focused ->
                imm?.hideSoftInputFromWindow(focused.windowToken, 0)
            }
        }
    }

    private fun applySystemBarsForTab(tab: Int) {
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        if (tab == TAB_HOME) {
            val lightRefBg = Color.parseColor("#F4F5FA")
            window.statusBarColor = lightRefBg
            window.navigationBarColor = Color.parseColor("#ECEEF5")
            controller.isAppearanceLightStatusBars = true
            controller.isAppearanceLightNavigationBars = true
        } else {
            val prefs = JarvisApp.instance.preferences
            val bg = ThemeManager.getThemeBgColor(prefs.appTheme, prefs.customThemeColor)
            val isLight = ThemeManager.isLight(bg)
            window.statusBarColor = bg
            window.navigationBarColor = bg
            controller.isAppearanceLightStatusBars = isLight
            controller.isAppearanceLightNavigationBars = isLight
        }
    }

    private fun updateDockUI(tab: Int) {
        val activeColor = Color.parseColor("#5B3DF5")
        val inactiveColor = Color.parseColor("#16161D")

        val isHome = tab == TAB_HOME
        val isAbout = tab == TAB_UPDATES

        binding.pillTabHistory.setBackgroundResource(0)
        binding.ivTabHistory.imageTintList = ColorStateList.valueOf(inactiveColor)
        binding.tvTabHistory.setTextColor(inactiveColor)

        if (isHome) {
            binding.pillTabHome.setBackgroundResource(R.drawable.bg_ref_nav_active_pill)
            binding.ivTabHome.imageTintList = ColorStateList.valueOf(activeColor)
            binding.tvTabHome.setTextColor(activeColor)
        } else {
            binding.pillTabHome.setBackgroundResource(0)
            binding.ivTabHome.imageTintList = ColorStateList.valueOf(inactiveColor)
            binding.tvTabHome.setTextColor(inactiveColor)
        }

        if (isAbout) {
            binding.pillTabAbout.setBackgroundResource(R.drawable.bg_ref_nav_active_pill)
            binding.ivTabAbout.imageTintList = ColorStateList.valueOf(activeColor)
            binding.tvTabAbout.setTextColor(activeColor)
        } else {
            binding.pillTabAbout.setBackgroundResource(0)
            binding.ivTabAbout.imageTintList = ColorStateList.valueOf(inactiveColor)
            binding.tvTabAbout.setTextColor(inactiveColor)
        }
    }

    fun handleMicOrOrbClick() {
        if (!JarvisConversationService.isSessionOn.value) {
            checkPermissionsAndStart()
        } else if (JarvisConversationService.conversationState.value == ConversationState.SPEAKING) {
            JarvisConversationService.interruptPlayback()
        } else {
            viewModel.toggleMicMute()
        }
    }

    fun handleHoldMicOrOrb() {
        binding.bottomDock.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        if (JarvisConversationService.isSessionOn.value) {
            viewModel.turnOffSession()
        } else {
            checkPermissionsAndStart()
        }
    }

    fun handleTurnOff() {
        handleHoldMicOrOrb()
    }

    fun handlePowerClick() {
        handleHoldMicOrOrb()
    }

    fun startOrStopSession() {
        if (JarvisConversationService.isSessionOn.value) {
            viewModel.turnOffSession()
        } else {
            checkPermissionsAndStart()
        }
    }

    private fun checkPermissionsAndStart() {
        if (!PermissionHelper.hasRecordAudioPermission(this)) {
            requestAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }

        if (!PermissionHelper.hasNotificationPermission(this)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                requestNotificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }

        if (!askedCallPermissionsThisLaunch) {
            val missing = listOf(Manifest.permission.CALL_PHONE, Manifest.permission.READ_CONTACTS)
                .filter { androidx.core.content.ContextCompat.checkSelfPermission(this, it) != android.content.pm.PackageManager.PERMISSION_GRANTED }
            if (missing.isNotEmpty()) {
                askedCallPermissionsThisLaunch = true
                requestCallPermissionsLauncher.launch(missing.toTypedArray())
                return
            }
        }

        if (!PermissionHelper.hasBatteryOptimizationPermission(this)) {
            showBatteryPermissionDialog()
            return
        }

        viewModel.toggleSession()
    }

    private fun showBatteryPermissionDialog() {
        MaterialAlertDialogBuilder(this)
            .setTitle("Unrestricted Battery Required")
            .setMessage("Jarvis requires Unrestricted Battery access so it can stay active in the background and respond to wake words.\n\nPlease allow it or open Settings.")
            .setPositiveButton("ALLOW") { _, _ ->
                PermissionHelper.requestBatteryOptimization(this)
            }
            .setNeutralButton("OPEN SETTINGS") { _, _ ->
                selectTab(TAB_SETTINGS)
            }
            .setNegativeButton("CANCEL", null)
            .show()
    }

    private fun observeViewModel() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.eventFlow.collect { message ->
                        activeSnackbar?.dismiss()
                        activeSnackbar = Snackbar.make(binding.rootMainLayout, message, Snackbar.LENGTH_SHORT).apply {
                            setAnchorView(binding.bottomDock)
                            show()
                        }
                    }
                }
                launch {
                    combine(viewModel.conversationState, viewModel.audioFrequency) { state, freq ->
                        val active = state == ConversationState.SPEAKING ||
                            state == ConversationState.LISTENING ||
                            state == ConversationState.THINKING
                        active to freq.amplitude
                    }.collect { (active, amplitude) ->
                        binding.rgbEdgeGlowView.setVoiceState(active, amplitude)
                    }
                }
            }
        }
    }
}
