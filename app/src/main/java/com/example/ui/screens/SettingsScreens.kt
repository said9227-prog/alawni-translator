package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.local.AppSettings
import com.example.domain.model.OnlineProviderType
import com.example.domain.model.ThemePreference
import com.example.domain.model.TranslationStyle
import com.example.service.FloatingBubbleService
import com.example.service.TtsState

@Composable
fun OnlineSettingsScreen(
  settings: AppSettings,
  getStoredApiKey: (OnlineProviderType) -> String,
  hasStoredApiKey: (OnlineProviderType) -> Boolean,
  onSaveConfig: (OnlineProviderType, String, String, Int, String, Boolean) -> Unit,
  onClearKey: (OnlineProviderType) -> Unit,
  onClearCache: () -> Unit,
) {
  var selectedProvider by remember(settings.onlineProviderType) {
    mutableStateOf(settings.onlineProviderType)
  }
  var endpointUrl by remember(settings.onlineEndpointUrl, selectedProvider) {
    mutableStateOf(
      if (selectedProvider == settings.onlineProviderType) settings.onlineEndpointUrl
      else selectedProvider.defaultEndpoint
    )
  }
  var apiKeyInput by remember(selectedProvider) { mutableStateOf("") }
  var showKey by remember { mutableStateOf(false) }
  var timeoutSeconds by remember(settings.onlineTimeoutSeconds) {
    mutableFloatStateOf(settings.onlineTimeoutSeconds.toFloat())
  }
  var modelName by remember(settings.onlineModelName) { mutableStateOf(settings.onlineModelName) }
  var enableCache by remember(settings.enableOnlineCache) {
    mutableStateOf(settings.enableOnlineCache)
  }

  Column(
    modifier =
      Modifier.fillMaxSize()
        .verticalScroll(rememberScrollState())
        .padding(horizontal = 16.dp, vertical = 12.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Column(
      modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth(),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      Column {
        Text(
          text = "Online Translation Settings",
          style = MaterialTheme.typography.headlineMedium,
          fontWeight = FontWeight.Bold,
        )
        Text(
          text = "API keys are encrypted locally using Android Keystore AES-256-GCM. No key is embedded in this APK.",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }

      ElevatedCard(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
          Text("Provider", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OnlineProviderType.entries.forEach { provider ->
              FilterChip(
                selected = selectedProvider == provider,
                onClick = {
                  selectedProvider = provider
                  endpointUrl = provider.defaultEndpoint
                },
                leadingIcon = { Icon(Icons.Default.Cloud, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text(provider.displayName) },
                modifier = Modifier.fillMaxWidth().testTag("provider_${provider.name.lowercase()}"),
              )
            }
          }

          OutlinedTextField(
            value = endpointUrl,
            onValueChange = { endpointUrl = it },
            label = { Text("HTTPS Endpoint URL") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("online_endpoint_input"),
          )

          if (selectedProvider == OnlineProviderType.OPENAI_COMPATIBLE) {
            OutlinedTextField(
              value = modelName,
              onValueChange = { modelName = it },
              label = { Text("Model ID (e.g. gpt-4o-mini)") },
              singleLine = true,
              modifier = Modifier.fillMaxWidth(),
            )
          }

          val keyExists = hasStoredApiKey(selectedProvider)
          OutlinedTextField(
            value = apiKeyInput,
            onValueChange = { apiKeyInput = it },
            label = {
              Text(
                if (keyExists) "API Key (encrypted key stored — enter to replace)"
                else "API Key (stored encrypted in Keystore)"
              )
            },
            leadingIcon = { Icon(Icons.Default.Key, contentDescription = null) },
            trailingIcon = {
              IconButton(onClick = { showKey = !showKey }) {
                Icon(
                  if (showKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                  contentDescription = "Toggle key visibility",
                )
              }
            },
            visualTransformation =
              if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("online_apikey_input"),
          )

          if (keyExists) {
            OutlinedButton(
              onClick = {
                onClearKey(selectedProvider)
                apiKeyInput = ""
              },
              modifier = Modifier.testTag("clear_apikey_button"),
            ) {
              Text("Remove Stored Key")
            }
          }

          Column {
            Text(
              text = "Request Timeout: ${timeoutSeconds.toInt()} seconds",
              style = MaterialTheme.typography.bodyMedium,
              fontWeight = FontWeight.Medium,
            )
            Slider(
              value = timeoutSeconds,
              onValueChange = { timeoutSeconds = it },
              valueRange = 4f..45f,
            )
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text("Cache Online Translations", style = MaterialTheme.typography.bodyLarge)
              Text(
                "Reuse identical translations locally to save bandwidth and latency.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Switch(checked = enableCache, onCheckedChange = { enableCache = it })
          }

          Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
              onClick = {
                onSaveConfig(
                  selectedProvider,
                  endpointUrl,
                  apiKeyInput,
                  timeoutSeconds.toInt(),
                  modelName,
                  enableCache,
                )
                apiKeyInput = ""
              },
              modifier = Modifier.weight(1f).testTag("save_online_settings_button"),
            ) {
              Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(6.dp))
              Text("Save Provider")
            }
            OutlinedButton(onClick = onClearCache) { Text("Clear Cache") }
          }
        }
      }
    }
  }
}

@Composable
fun TranslationSettingsScreen(
  settings: AppSettings,
  ttsState: TtsState,
  onSetAutoDetect: (Boolean) -> Unit,
  onSetStyle: (TranslationStyle) -> Unit,
  onSetTwoStepPivot: (Boolean) -> Unit,
  onSetReleaseMemory: (Boolean) -> Unit,
  onSetWifiOnly: (Boolean) -> Unit,
  onSetSpeechSpeed: (Float) -> Unit,
  onSetTheme: (ThemePreference) -> Unit,
  onSetFloatingBubble: (Boolean) -> Unit,
  onNavigateOnlineSettings: () -> Unit,
  onNavigateAbout: () -> Unit,
  onWipeAllData: () -> Unit,
) {
  val context = LocalContext.current
  var showWipeDialog by remember { mutableStateOf(false) }

  if (showWipeDialog) {
    AlertDialog(
      onDismissRequest = { showWipeDialog = false },
      title = { Text("Delete all translation data?") },
      text = {
        Text("This erases your local SQLite history, favorites, online cache, and encrypted API keys.")
      },
      confirmButton = {
        TextButton(
          onClick = {
            onWipeAllData()
            showWipeDialog = false
          }
        ) {
          Text("Delete All", color = MaterialTheme.colorScheme.error)
        }
      },
      dismissButton = { TextButton(onClick = { showWipeDialog = false }) { Text("Cancel") } },
    )
  }

  Column(
    modifier =
      Modifier.fillMaxSize()
        .verticalScroll(rememberScrollState())
        .padding(horizontal = 16.dp, vertical = 12.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Column(
      modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth(),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      Text(
        text = "Settings",
        style = MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.Bold,
      )

      // Quick Navigation Cards to Online Settings & About
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        ElevatedCard(
          onClick = onNavigateOnlineSettings,
          shape = RoundedCornerShape(18.dp),
          modifier = Modifier.weight(1f).testTag("open_online_settings_card"),
        ) {
          Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Default.Cloud, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text("Online APIs", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
              settings.onlineProviderType.displayName,
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
        ElevatedCard(
          onClick = onNavigateAbout,
          shape = RoundedCornerShape(18.dp),
          modifier = Modifier.weight(1f).testTag("open_about_card"),
        ) {
          Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text("About & Licenses", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
              "GPL-3.0 & Engine Info",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }

      // Theme & Appearance
      ElevatedCard(shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Text("Appearance", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ThemePreference.entries.forEach { pref ->
              FilterChip(
                selected = settings.themePreference == pref,
                onClick = { onSetTheme(pref) },
                label = { Text(pref.label) },
                modifier = Modifier.testTag("theme_chip_${pref.name.lowercase()}"),
              )
            }
          }
        }
      }

      // Engine, Pivot & Memory Behavior
      ElevatedCard(shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
          Text("Engine & Memory", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

          SettingSwitchRow(
            title = "Auto-Detect Source Language",
            subtitle = "Detect Arabic, English, or Indonesian automatically.",
            checked = settings.autoDetectSource,
            onCheckedChange = onSetAutoDetect,
          )
          HorizontalDivider()
          SettingSwitchRow(
            title = "Transparent 2-Step Pivot (AR ↔ ID)",
            subtitle = "Offline Arabic ↔ Indonesian routes via English (ar → en → id) and displays intermediate English.",
            checked = settings.enableTwoStepPivot,
            onCheckedChange = onSetTwoStepPivot,
          )
          HorizontalDivider()
          SettingSwitchRow(
            title = "Release Model RAM After Translation",
            subtitle = "Unloads active native NMT translator immediately after translation to save RAM.",
            checked = settings.releaseMemoryAfterTranslation,
            onCheckedChange = onSetReleaseMemory,
          )
          HorizontalDivider()
          SettingSwitchRow(
            title = "Wi-Fi Only Model Downloads",
            subtitle = "Prevent downloading large offline packs over mobile data.",
            checked = settings.wifiOnlyModelDownloads,
            onCheckedChange = onSetWifiOnly,
          )
        }
      }

      // Speech & WhatsApp Floating Bubble
      ElevatedCard(shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
          Text("Speech & Messaging Overlay", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
          Text(
            text = "Speech Speed: ${"%.2fx".format(settings.speechSpeed)} • Offline TTS voices: ${
              if (ttsState.offlineVoiceLanguages.isEmpty()) "Checking..."
              else ttsState.offlineVoiceLanguages.joinToString(", ") { it.shortTag }
            }",
            style = MaterialTheme.typography.bodyMedium,
          )
          Slider(
            value = settings.speechSpeed,
            onValueChange = onSetSpeechSpeed,
            valueRange = 0.5f..1.75f,
          )
          HorizontalDivider()
          SettingSwitchRow(
            title = "Floating Quick-Translate Bubble",
            subtitle = "Optional overlay bubble (requires Draw Over Apps permission; never scrapes WhatsApp).",
            checked = settings.floatingBubbleEnabled,
            onCheckedChange = { enable ->
              if (enable && !Settings.canDrawOverlays(context)) {
                val permIntent =
                  Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${context.packageName}"),
                  )
                context.startActivity(permIntent)
              } else {
                onSetFloatingBubble(enable)
                if (enable) FloatingBubbleService.start(context) else FloatingBubbleService.stop(context)
              }
            },
          )
        }
      }

      // Privacy & Data Wipe
      Surface(
        color = MaterialTheme.colorScheme.error.copy(alpha = 0.08f),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(16.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text("Delete All Local Data", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
              "Erase SQLite history, favorites, cache, and stored API keys.",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          OutlinedButton(
            onClick = { showWipeDialog = true },
            modifier = Modifier.testTag("wipe_all_data_button"),
          ) {
            Icon(Icons.Default.DeleteForever, contentDescription = null, tint = MaterialTheme.colorScheme.error)
            Spacer(Modifier.width(6.dp))
            Text("Wipe", color = MaterialTheme.colorScheme.error)
          }
        }
      }

      Spacer(Modifier.height(16.dp))
    }
  }
}

@Composable
fun AboutScreen() {
  Column(
    modifier =
      Modifier.fillMaxSize()
        .verticalScroll(rememberScrollState())
        .padding(horizontal = 16.dp, vertical = 12.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Column(
      modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth(),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Text(
            text = "ALAWNI TRANSLATOR",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
          )
          Text(
            text = "العوني للترجمة",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.SemiBold,
          )
          Text(
            text = "Professional Offline & Online Translation for Arabic, English, and Indonesian.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
          )
        }
      }

      ElevatedCard(shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Default.Layers, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text("Engine & Architecture", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
          }
          Text(
            text =
              "Inspired by DavidVentura/offline-translator (GPL-3.0). Features a modular translation coordinator supporting on-device ML Kit NMT (ARM64/ARMv7), transparent two-step AR↔EN↔ID pivot translation, Mozilla Firefox Translations (Bergamot/OPUS-MT) resumable SHA-256 model downloader, and configurable HTTPS online providers.",
            style = MaterialTheme.typography.bodyMedium,
          )
        }
      }

      ElevatedCard(shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Default.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text("Privacy & Security Guarantees", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
          }
          Text(
            text =
              "• Zero Accessibility Service surveillance or hidden message reading.\n" +
                "• No hardcoded API keys in APK; keys are encrypted with Android Keystore AES-256-GCM.\n" +
                "• Offline mode never touches the network.\n" +
                "• All history and favorites remain strictly in local SQLite.",
            style = MaterialTheme.typography.bodyMedium,
          )
        }
      }

      ElevatedCard(shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Default.Settings, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text("Licenses & Third-Party Notices", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
          }
          Text(
            text =
              "• Application Source & Derivative Architecture: GNU GPL-3.0-or-later (derived architecture attribution: DavidVentura/offline-translator).\n" +
                "• Mozilla Firefox Translations / Bergamot Model Registry: MPL-2.0 / CC-BY-4.0.\n" +
                "• AndroidX, Room, Navigation Compose, OkHttp, Kotlinx Serialization: Apache-2.0.\n" +
                "• Google ML Kit On-Device Translation & Language ID: Google APIs Terms of Service.\n" +
                "• Bundled Fonts (Cairo, Plus Jakarta Sans, JetBrains Mono): SIL Open Font License 1.1.",
            style = MaterialTheme.typography.bodyMedium,
          )
        }
      }

      Spacer(Modifier.height(16.dp))
    }
  }
}

@Composable
private fun SettingSwitchRow(
  title: String,
  subtitle: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
      Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
      Text(
        subtitle,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    Switch(checked = checked, onCheckedChange = onCheckedChange)
  }
}
