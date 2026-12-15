package com.jarvis.assistant.ui.settings

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.jarvis.assistant.JarvisApp
import com.jarvis.assistant.R
import com.jarvis.assistant.data.model.GeminiConstants
import com.jarvis.assistant.databinding.FragmentSettingsBinding
import com.jarvis.assistant.ui.memory.MemoryActivity
import com.jarvis.assistant.ui.permission.PermissionActivity
import com.jarvis.assistant.ui.voice.VoiceEnrollmentActivity

class SettingsFragment : Fragment() {

    private var _binding: FragmentSettingsBinding? = null
    private val binding get() = _binding!!
    private val preferences by lazy { JarvisApp.instance.preferences }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        com.jarvis.assistant.util.ThemeManager.applyDynamicBackground(binding.root)

        loadUserData()
        setupClickListeners()
    }

    override fun onResume() {
        super.onResume()
        if (_binding != null) {
            com.jarvis.assistant.util.ThemeManager.applyDynamicBackground(binding.root)
            loadUserData()
        }
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden && _binding != null) {
            binding.root.visibility = View.VISIBLE
            com.jarvis.assistant.util.ThemeManager.applyDynamicBackground(binding.root)
            loadUserData()
        } else if (hidden && _binding != null) {
            binding.root.visibility = View.GONE
        }
    }

    private fun loadUserData() {
        val userName = preferences.userName.ifBlank { "Raihan Official 7" }
        binding.tvProfileName.text = userName
        binding.tvProfileSubtitle.text = "JARVIS OPERATOR • PRIMARY USER"

        // Owner Voice Profile Status
        val hasVoiceProfile = preferences.hasOwnerVoiceProfile()
        if (hasVoiceProfile) {
            binding.tvOwnerVoiceBadge.text = "ACTIVE"
            binding.tvOwnerVoiceBadge.setTextColor(Color.parseColor("#10B981"))
            binding.tvOwnerVoiceBadge.setBackgroundResource(R.drawable.bg_jarvis_status_badge_green)
            binding.tvOwnerVoiceSubtitle.text = "Voice Profile Active • Only you can speak"

            binding.tvProfileVoiceStatus.text = "VOICE ENROLLED"
            binding.tvProfileVoiceStatus.setTextColor(Color.parseColor("#10B981"))
            binding.chipProfileVoiceStatus.setBackgroundResource(R.drawable.bg_jarvis_status_badge_green)
            binding.ivProfileVoiceBadgeIcon.setImageResource(R.drawable.ic_verified_badge)
            binding.ivProfileVoiceBadgeIcon.imageTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#10B981"))
        } else {
            binding.tvOwnerVoiceBadge.text = "SETUP"
            binding.tvOwnerVoiceBadge.setTextColor(ContextCompat.getColor(requireContext(), R.color.accent_sapphire))
            binding.tvOwnerVoiceBadge.setBackgroundResource(R.drawable.bg_jarvis_status_badge)
            binding.tvOwnerVoiceSubtitle.text = "Not enrolled • Tap to record voice profile"

            binding.tvProfileVoiceStatus.text = "ENROLL VOICE"
            binding.tvProfileVoiceStatus.setTextColor(ContextCompat.getColor(requireContext(), R.color.accent_sapphire))
            binding.chipProfileVoiceStatus.setBackgroundResource(R.drawable.bg_jarvis_status_badge)
            binding.ivProfileVoiceBadgeIcon.setImageResource(R.drawable.ic_settings_owner_voice)
            binding.ivProfileVoiceBadgeIcon.imageTintList = android.content.res.ColorStateList.valueOf(
                ContextCompat.getColor(requireContext(), R.color.accent_sapphire)
            )
        }

        // Language
        binding.tvCurrentLanguage.text = preferences.language

        // Persona & Voice
        val currentPersona = preferences.personality
        val currentVoice = preferences.voice
        binding.tvCurrentPersona.text = "$currentPersona • Voice: $currentVoice"
        binding.tvProfilePersonaChip.text = currentPersona.uppercase()

        // Silent Execution Mode
        binding.switchSilentMode.isChecked = preferences.isSilentExecutionMode

        // Model
        val modelDisplay = preferences.aiModel.removePrefix("models/")
        binding.tvCurrentModel.text = "$modelDisplay • Live WebSocket"

        // Theme
        binding.tvCurrentTheme.text = when (preferences.appTheme) {
            "dark" -> "Dark Theme"
            "red" -> "Red Theme"
            "sunset" -> "Sunset Theme"
            "custom" -> "Custom (${preferences.customThemeColor})"
            else -> "Light Theme"
        }

        // WhatsApp Automation status
        val waMgr = JarvisApp.instance.whatsAppAutomationManager
        val waEnabled = waMgr.settings.isWhatsAppAutomationEnabled
        val autoReplyEnabled = waMgr.settings.isAutomaticReplyEnabled
        val listenerGranted = com.jarvis.assistant.util.PermissionHelper.isNotificationListenerEnabled(requireContext())
        if (waEnabled) {
            binding.tvWhatsAppAutomationBadge.text = if (listenerGranted) "ON" else "SETUP"
            binding.tvWhatsAppAutomationBadge.setTextColor(Color.parseColor("#10B981"))
            binding.tvWhatsAppAutomationBadge.setBackgroundResource(R.drawable.bg_jarvis_status_badge_green)
            binding.tvWhatsAppAutomationSubtitle.text = when {
                !listenerGranted -> "Enabled • Tap to grant Notification Access"
                autoReplyEnabled -> "Active • AI Auto-Reply & Listener Running"
                else -> "Monitoring Only • Automatic Reply is OFF"
            }
        } else {
            binding.tvWhatsAppAutomationBadge.text = "OFF"
            binding.tvWhatsAppAutomationBadge.setTextColor(ContextCompat.getColor(requireContext(), R.color.accent_sapphire))
            binding.tvWhatsAppAutomationBadge.setBackgroundResource(R.drawable.bg_jarvis_status_badge)
            binding.tvWhatsAppAutomationSubtitle.text = "OFF • AI Auto-Reply, Contact Rules & Voice Alerts"
        }

        // Smart Companion status (always disabled / user-controlled)
        val compMgr = JarvisApp.instance.proactiveCompanionManager
        binding.tvSmartCompanionBadge.text = "OFF"
        binding.tvSmartCompanionBadge.setTextColor(ContextCompat.getColor(requireContext(), R.color.accent_sapphire))
        binding.tvSmartCompanionBadge.setBackgroundResource(R.drawable.bg_jarvis_status_badge)
        binding.tvSmartCompanionSubtitle.text = "Disabled • Assistant responds only when you ask"

        // Smart Notification Reader status
        val readerMgr = JarvisApp.instance.smartNotificationReaderManager
        val readerEnabled = readerMgr.store.isReaderEnabled
        val readerListenerOk = com.jarvis.assistant.util.PermissionHelper.isNotificationListenerEnabled(requireContext())
        if (readerEnabled && readerListenerOk) {
            binding.tvNotificationReaderBadge.text = "ON"
            binding.tvNotificationReaderBadge.setTextColor(Color.parseColor("#10B981"))
            binding.tvNotificationReaderBadge.setBackgroundResource(R.drawable.bg_jarvis_status_badge_green)
            binding.tvNotificationReaderSubtitle.text = "Active • Reads WhatsApp, IG, Telegram & Gmail on request"
        } else if (readerEnabled) {
            binding.tvNotificationReaderBadge.text = "SETUP"
            binding.tvNotificationReaderBadge.setTextColor(Color.parseColor("#F59E0B"))
            binding.tvNotificationReaderBadge.setBackgroundResource(R.drawable.bg_jarvis_status_badge)
            binding.tvNotificationReaderSubtitle.text = "Tap to grant Notification Access"
        } else {
            binding.tvNotificationReaderBadge.text = "OFF"
            binding.tvNotificationReaderBadge.setTextColor(ContextCompat.getColor(requireContext(), R.color.accent_sapphire))
            binding.tvNotificationReaderBadge.setBackgroundResource(R.drawable.bg_jarvis_status_badge)
            binding.tvNotificationReaderSubtitle.text = "OFF • Tap to turn on & view history"
        }

        // Activation Key & License status
        val remainingLabel = com.jarvis.assistant.security.LicenseManager.formatRemainingLabel(preferences)
        if (preferences.isLifetimeLicenseUnlocked) {
            binding.tvActivationLicenseBadge.text = "LIFETIME"
            binding.tvActivationLicenseBadge.setTextColor(Color.parseColor("#10B981"))
            binding.tvActivationLicenseBadge.setBackgroundResource(R.drawable.bg_jarvis_status_badge_green)
            binding.tvActivationLicenseSubtitle.text = "Unlimited talk time unlocked"
        } else if (com.jarvis.assistant.security.LicenseManager.hasAvailableTalkTime(preferences)) {
            binding.tvActivationLicenseBadge.text = remainingLabel
            binding.tvActivationLicenseBadge.setTextColor(ContextCompat.getColor(requireContext(), R.color.accent_sapphire))
            binding.tvActivationLicenseBadge.setBackgroundResource(R.drawable.bg_jarvis_status_badge)
            binding.tvActivationLicenseSubtitle.text = "Remaining talk time: $remainingLabel • Tap to enter key"
        } else {
            binding.tvActivationLicenseBadge.text = "EXPIRED"
            binding.tvActivationLicenseBadge.setTextColor(Color.parseColor("#F43F5E"))
            binding.tvActivationLicenseBadge.setBackgroundResource(R.drawable.bg_jarvis_status_badge)
            binding.tvActivationLicenseSubtitle.text = "Talk time ended • Tap to activate license key"
        }

        // RGB Screen Edge Light status
        if (preferences.rgbEdgeLightEnabled) {
            binding.tvRgbEdgeBadge.text = "ON"
            binding.tvRgbEdgeBadge.setTextColor(Color.parseColor("#10B981"))
            binding.tvRgbEdgeBadge.setBackgroundResource(R.drawable.bg_jarvis_status_badge_green)
            val styleName = com.jarvis.assistant.ui.effects.RgbEdgePalette.presetDisplayName(preferences.rgbEdgePreset)
            binding.tvRgbEdgeSubtitle.text = "Active • $styleName glow around screen border"
        } else {
            binding.tvRgbEdgeBadge.text = "OFF"
            binding.tvRgbEdgeBadge.setTextColor(ContextCompat.getColor(requireContext(), R.color.accent_sapphire))
            binding.tvRgbEdgeBadge.setBackgroundResource(R.drawable.bg_jarvis_status_badge)
            binding.tvRgbEdgeSubtitle.text = "OFF • Tap to enable RGB edge border glow"
        }

        // UI Templates (Live AI Character Gallery) status
        val templates = com.jarvis.assistant.character.CharacterRepository.refreshCatalog(requireContext(), preferences)
        val activeChar = com.jarvis.assistant.character.CharacterRepository.activeTemplate.value
        binding.tvUiTemplatesBadge.text = "${templates.size} LIVE"
        binding.tvUiTemplatesSubtitle.text = if (activeChar != null) {
            "Active: ${activeChar.effectiveName} • Tap to browse/edit"
        } else {
            "${templates.size} Animated Characters Available"
        }

        // 10 Official Service Connectors summary
        val connectedServices = com.jarvis.assistant.connectors.ServiceConnectorId.values().count { id ->
            com.jarvis.assistant.connectors.ServiceConnectorsManager.getState(id, preferences).isConnected
        }
        binding.tvServiceConnectorsBadge.text = "$connectedServices/10"
        binding.tvServiceConnectorsSubtitle.text = "$connectedServices of 10 Official Services Connected"

        val checker = com.jarvis.assistant.updater.GitHubReleaseUpdateChecker(requireContext())
        val (curName, curCode) = checker.getInstalledVersion()
        binding.tvUpdateSubtitle.text = "Installed v$curName ($curCode) • Tap to check GitHub"
    }

    private fun setupClickListeners() {
        // Profile Card -> Change Name
        binding.cardProfile.setOnClickListener {
            showEditNameDialog()
        }

        // Voice Status Chip on Profile Card -> Opens Voice Enrollment
        binding.chipProfileVoiceStatus.setOnClickListener {
            startActivity(Intent(requireContext(), VoiceEnrollmentActivity::class.java))
        }

        // Section 1: AI & Voice Intelligence
        binding.rowOwnerVoice.setOnClickListener {
            startActivity(Intent(requireContext(), VoiceEnrollmentActivity::class.java))
        }

        binding.rowLanguage.setOnClickListener {
            showLanguageDialog()
        }

        binding.rowPersonaVoice.setOnClickListener {
            startActivity(Intent(requireContext(), PersonaActivity::class.java))
        }

        binding.switchSilentMode.setOnCheckedChangeListener { _, isChecked ->
            preferences.isSilentExecutionMode = isChecked
            val msg = if (isChecked) "Silent Execution Mode Enabled" else "Silent Execution Mode Disabled"
            Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
        }

        // Automation Section
        binding.rowWhatsAppAutomation.setOnClickListener {
            startActivity(Intent(requireContext(), com.jarvis.assistant.ui.whatsapp.WhatsAppAutomationActivity::class.java))
        }

        binding.rowSmartCompanion.setOnClickListener {
            startActivity(Intent(requireContext(), com.jarvis.assistant.ui.companion.SmartCompanionActivity::class.java))
        }

        binding.rowNotificationReader.setOnClickListener {
            startActivity(Intent(requireContext(), com.jarvis.assistant.ui.notifications.SmartNotificationReaderActivity::class.java))
        }

        binding.rowActivationLicense.setOnClickListener {
            startActivity(Intent(requireContext(), LicenseActivity::class.java))
        }

        // Section 2: System & Intelligence Data
        binding.rowApiConnection.setOnClickListener {
            startActivity(Intent(requireContext(), ApiConnectionActivity::class.java))
        }

        binding.rowServiceConnectors.setOnClickListener {
            startActivity(Intent(requireContext(), com.jarvis.assistant.ui.connectors.ServiceConnectorsActivity::class.java))
        }

        binding.rowContentCreator.setOnClickListener {
            startActivity(Intent(requireContext(), com.jarvis.assistant.ui.creator.ContentCreatorActivity::class.java))
        }

        binding.rowMemory.setOnClickListener {
            startActivity(Intent(requireContext(), MemoryActivity::class.java))
        }

        binding.rowPermissions.setOnClickListener {
            startActivity(Intent(requireContext(), PermissionActivity::class.java))
        }

        binding.rowOverlayAvatars.setOnClickListener {
            startActivity(Intent(requireContext(), OverlayAvatarActivity::class.java))
        }

        binding.rowRgbEdgeLight.setOnClickListener {
            startActivity(Intent(requireContext(), RgbEdgeLightActivity::class.java))
        }

        binding.rowApplications.setOnClickListener {
            startActivity(Intent(requireContext(), HandsFreeActivity::class.java))
        }

        // Section 3: Appearance & Security
        binding.rowUiTemplates.setOnClickListener {
            startActivity(Intent(requireContext(), com.jarvis.assistant.ui.templates.UiTemplatesActivity::class.java))
        }

        binding.rowAppTheme.setOnClickListener {
            ThemeSelectionBottomSheet.newInstance().show(childFragmentManager, ThemeSelectionBottomSheet.TAG)
        }

        binding.rowPrivacyPolicy.setOnClickListener {
            startActivity(Intent(requireContext(), PrivacyShieldActivity::class.java))
        }

        binding.rowCheckUpdates.setOnClickListener {
            Toast.makeText(requireContext(), "Checking GitHub Releases...", Toast.LENGTH_SHORT).show()
            (activity as? com.jarvis.assistant.ui.home.MainActivity)?.checkForAppUpdates(force = true)
        }

        binding.rowAppIdentity.setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("JARVIS App Identity")
                .setMessage(com.jarvis.assistant.security.AppIdentityVerifier.report(requireContext()))
                .setPositiveButton("Close", null)
                .show()
        }

        // Social Media Community Buttons
        binding.btnSocialTelegram.setOnClickListener {
            openUrl("https://t.me/raihanofficial7")
        }

        binding.btnSocialInstagram.setOnClickListener {
            openUrl("https://www.instagram.com/raihan_official7")
        }

        binding.btnSocialYoutube.setOnClickListener {
            openUrl("https://youtube.com/@raihan.offical7")
        }

        binding.tvFooterCredit.setOnClickListener {
            openUrl("https://t.me/raihanofficial7")
        }
    }

    private fun showLanguageDialog() {
        val languages = GeminiConstants.SUPPORTED_LANGUAGES.toTypedArray()
        val currentIndex = languages.indexOfFirst { it.equals(preferences.language, ignoreCase = true) }.let { if (it >= 0) it else 0 }

        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Select Conversation Language")
            .setSingleChoiceItems(languages, currentIndex) { dialog, which ->
                val chosen = languages[which]
                preferences.language = chosen
                binding.tvCurrentLanguage.text = chosen
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showWakeWordDialog() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Wake Words & Sensitivity")
            .setMessage("• Wake Words: 'Jarvis', 'Hey Jarvis'\n• Acoustic Trigger: Double Clap detection\n• Standby Mode: Low-power local Vosk offline engine\n\nWhen standby listening is active, Jarvis awakens instantly upon hearing your voice.")
            .setPositiveButton("Got It", null)
            .show()
    }

    private fun showAppAutomationDialog() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Autonomous App Automation")
            .setMessage("Jarvis is integrated with your device capabilities:\n\n• WhatsApp: Hands-free messaging & calls\n• YouTube: Search and playback automation\n• Phone Controls: Flashlight, Volume, Brightness, Bluetooth\n• Apps & Tools: Launch, search, and manage apps via voice")
            .setPositiveButton("Close", null)
            .show()
    }

    private fun showEditNameDialog() {
        val input = EditText(requireContext()).apply {
            setText(preferences.userName.ifBlank { "Raihan Official 7" })
            setSelection(text.length)
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Operator Name")
            .setMessage("Enter the name Jarvis should use to address you:")
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                val newName = input.text.toString().trim()
                if (newName.isNotBlank()) {
                    preferences.userName = newName
                    loadUserData()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun openUrl(url: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(requireContext(), "Unable to open link", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
