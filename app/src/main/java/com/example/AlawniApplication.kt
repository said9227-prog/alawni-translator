package com.example

import android.app.Application
import com.example.data.TranslationCoordinator
import com.example.data.local.AlawniDatabase
import com.example.data.local.HistoryRepository
import com.example.data.local.SecureKeyVault
import com.example.data.local.SettingsRepository
import com.example.data.offline.BergamotModelRepository
import com.example.data.offline.HybridLanguageDetector
import com.example.data.offline.MlKitOfflineTranslationEngine
import com.example.data.online.AndroidNetworkMonitor
import com.example.data.online.ConfigurableOnlineTranslationProvider
import com.example.service.AlawniTtsManager

class AlawniApplication : Application() {

  val database by lazy { AlawniDatabase.getInstance(this) }
  val historyRepository by lazy { HistoryRepository(database.translationDao()) }
  val settingsRepository by lazy { SettingsRepository(this) }
  val secureKeyVault by lazy { SecureKeyVault(this) }
  val languageDetector by lazy { HybridLanguageDetector(useMlKit = true) }
  val offlineEngine by lazy { MlKitOfflineTranslationEngine() }
  val bergamotModelRepository by lazy { BergamotModelRepository(this) }
  val networkMonitor by lazy { AndroidNetworkMonitor(this) }
  val onlineProvider by lazy { ConfigurableOnlineTranslationProvider() }
  val ttsManager by lazy { AlawniTtsManager(this) }

  val translationCoordinator by lazy {
    TranslationCoordinator(
      languageDetector = languageDetector,
      offlineEngine = offlineEngine,
      onlineProvider = onlineProvider,
      networkMonitor = networkMonitor,
      historyRepository = historyRepository,
      secureKeyVault = secureKeyVault,
    )
  }

  override fun onTerminate() {
    super.onTerminate()
    offlineEngine.releaseMemory()
    languageDetector.release()
    ttsManager.shutdown()
  }
}
