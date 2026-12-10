package com.example.ui.screens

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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.offline.BergamotRuntimeInspector
import com.example.domain.model.AppLanguage
import com.example.domain.model.ModelDownloadStatus
import com.example.domain.model.OfflineModelPack

@Composable
fun OfflineModelsScreen(
  installedMlKitLanguages: Set<AppLanguage>,
  downloadingMlKitLanguages: Set<AppLanguage>,
  bergamotPacks: List<OfflineModelPack>,
  isSyncingRegistry: Boolean,
  statusMessage: String?,
  onDownloadMlKit: (AppLanguage) -> Unit,
  onDeleteMlKit: (AppLanguage) -> Unit,
  onSyncRegistry: () -> Unit,
  onDownloadOrResumeBergamot: (String) -> Unit,
  onPauseBergamot: (String) -> Unit,
  onVerifyBergamot: (String) -> Unit,
  onDeleteBergamot: (String) -> Unit,
  onReleaseMemoryNow: () -> Unit,
) {
  val estimatedMlKitMb = installedMlKitLanguages.size * 30
  val downloadedBergamotMb =
    (bergamotPacks.filter { it.status == ModelDownloadStatus.INSTALLED }.sumOf { it.downloadedBytes } /
        (1024L * 1024L))
      .toInt()
  val totalStorageMb = estimatedMlKitMb + downloadedBergamotMb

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
          text = "Offline Language Models",
          style = MaterialTheme.typography.headlineMedium,
          fontWeight = FontWeight.Bold,
        )
        Text(
          text = "Download individual packs for 100% offline translation (500 MB budget)",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }

      // Storage Budget & RAM Card
      Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(
          modifier = Modifier.padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = "Model Storage Used: ~$totalStorageMb MB / 500 MB",
              style = MaterialTheme.typography.titleMedium,
              color = MaterialTheme.colorScheme.onPrimaryContainer,
              fontWeight = FontWeight.Bold,
            )
            FilledTonalButton(
              onClick = onReleaseMemoryNow,
              modifier = Modifier.testTag("release_ram_button"),
            ) {
              Icon(Icons.Default.Memory, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(6.dp))
              Text("Free RAM")
            }
          }
          LinearProgressIndicator(
            progress = { (totalStorageMb / 500f).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().height(8.dp),
          )
          Text(
            text = BergamotRuntimeInspector.runtimeSummary(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
          )
        }
      }

      if (statusMessage != null) {
        Surface(
          color = MaterialTheme.colorScheme.secondaryContainer,
          shape = RoundedCornerShape(14.dp),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(
            text = statusMessage,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(12.dp),
          )
        }
      }

      // Section 1: Active On-Device NMT Models (ML Kit)
      Text(
        text = "Active On-Device NMT Packs (~30 MB each)",
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold,
      )
      Text(
        text = "Arabic ↔ Indonesian uses a transparent 2-step English pivot (ar → en → id) when all 3 packs are installed.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      AppLanguage.entries.forEach { language ->
        val installed = language in installedMlKitLanguages
        val downloading = language in downloadingMlKitLanguages

        ElevatedCard(
          shape = RoundedCornerShape(18.dp),
          colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surface),
          modifier = Modifier.fillMaxWidth().testTag("mlkit_model_card_${language.code}"),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "${language.englishName} (${language.nativeName})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
              )
              Text(
                text =
                  when {
                    downloading -> "Downloading on-device NMT weights..."
                    installed -> "Installed • ~30 MB • Offline ready"
                    else -> "Not installed • ~30 MB download"
                  },
                style = MaterialTheme.typography.labelSmall,
                color =
                  if (installed) MaterialTheme.colorScheme.primary
                  else MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }

            if (downloading) {
              CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
            } else if (installed) {
              Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                  Icons.Default.CheckCircle,
                  contentDescription = "Installed",
                  tint = MaterialTheme.colorScheme.primary,
                )
                IconButton(
                  onClick = { onDeleteMlKit(language) },
                  modifier = Modifier.minimumInteractiveComponentSize().testTag("delete_mlkit_${language.code}"),
                ) {
                  Icon(
                    Icons.Default.Delete,
                    contentDescription = "Delete ${language.englishName} model",
                    tint = MaterialTheme.colorScheme.error,
                  )
                }
              }
            } else {
              Button(
                onClick = { onDownloadMlKit(language) },
                modifier = Modifier.minimumInteractiveComponentSize().testTag("download_mlkit_${language.code}"),
              ) {
                Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Download")
              }
            }
          }
        }
      }

      Spacer(Modifier.height(6.dp))

      // Section 2: Mozilla Firefox Translations / Bergamot Model Packs (Resumable + SHA-256)
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "Mozilla Bergamot / OPUS-MT Packs",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
          )
          Text(
            text = "Resumable HTTP downloads with SHA-256 verification",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        OutlinedButton(
          onClick = onSyncRegistry,
          enabled = !isSyncingRegistry,
          modifier = Modifier.testTag("sync_bergamot_registry_button"),
        ) {
          if (isSyncingRegistry) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
          } else {
            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
          }
          Spacer(Modifier.width(6.dp))
          Text("Sync")
        }
      }

      bergamotPacks.forEach { pack ->
        BergamotPackCard(
          pack = pack,
          onDownloadOrResume = { onDownloadOrResumeBergamot(pack.id) },
          onPause = { onPauseBergamot(pack.id) },
          onVerify = { onVerifyBergamot(pack.id) },
          onDelete = { onDeleteBergamot(pack.id) },
        )
      }

      Spacer(Modifier.height(16.dp))
    }
  }
}

@Composable
private fun BergamotPackCard(
  pack: OfflineModelPack,
  onDownloadOrResume: () -> Unit,
  onPause: () -> Unit,
  onVerify: () -> Unit,
  onDelete: () -> Unit,
) {
  val mbTotal = (pack.estimatedSizeBytes / (1024f * 1024f))
  val mbDone = (pack.downloadedBytes / (1024f * 1024f))

  ElevatedCard(
    shape = RoundedCornerShape(18.dp),
    colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surface),
    modifier = Modifier.fillMaxWidth().testTag("bergamot_pack_${pack.id}"),
  ) {
    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(pack.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
          Text(
            pack.subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Surface(
          color =
            when (pack.status) {
              ModelDownloadStatus.INSTALLED -> MaterialTheme.colorScheme.primaryContainer
              ModelDownloadStatus.CORRUPTED,
              ModelDownloadStatus.ERROR -> MaterialTheme.colorScheme.error.copy(alpha = 0.14f)
              else -> MaterialTheme.colorScheme.surfaceVariant
            },
          shape = RoundedCornerShape(999.dp),
        ) {
          Text(
            text = pack.status.name,
            style = MaterialTheme.typography.labelSmall,
            color =
              when (pack.status) {
                ModelDownloadStatus.INSTALLED -> MaterialTheme.colorScheme.onPrimaryContainer
                ModelDownloadStatus.CORRUPTED,
                ModelDownloadStatus.ERROR -> MaterialTheme.colorScheme.error
                else -> MaterialTheme.colorScheme.onSurfaceVariant
              },
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
          )
        }
      }

      if (pack.status == ModelDownloadStatus.DOWNLOADING || pack.status == ModelDownloadStatus.PAUSED) {
        LinearProgressIndicator(
          progress = { pack.progressFraction },
          modifier = Modifier.fillMaxWidth().height(6.dp),
        )
      }

      Text(
        text =
          "${"%.1f".format(mbDone)} / ${"%.1f".format(mbTotal)} MB • ${pack.compatibilityNote}",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      if (pack.sha256Expected.isNotBlank()) {
        Text(
          text = "Expected SHA-256: ${pack.sha256Expected.take(24)}…",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }

      if (!pack.errorMessage.isNullOrBlank()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
          Text(pack.errorMessage, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
        }
      }

      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        when (pack.status) {
          ModelDownloadStatus.DOWNLOADING -> {
            OutlinedButton(onClick = onPause, modifier = Modifier.testTag("pause_${pack.id}")) {
              Icon(Icons.Default.Pause, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(6.dp))
              Text("Pause")
            }
          }
          ModelDownloadStatus.PAUSED -> {
            Button(onClick = onDownloadOrResume, modifier = Modifier.testTag("resume_${pack.id}")) {
              Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(6.dp))
              Text("Resume")
            }
            OutlinedButton(onClick = onDelete) { Text("Cancel") }
          }
          ModelDownloadStatus.INSTALLED -> {
            FilledTonalButton(onClick = onVerify, modifier = Modifier.testTag("verify_${pack.id}")) {
              Icon(Icons.Default.Security, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(6.dp))
              Text("Verify SHA-256")
            }
            OutlinedButton(onClick = onDelete, modifier = Modifier.testTag("delete_${pack.id}")) {
              Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(6.dp))
              Text("Delete")
            }
          }
          else -> {
            Button(onClick = onDownloadOrResume, modifier = Modifier.testTag("download_${pack.id}")) {
              Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(6.dp))
              Text("Download")
            }
          }
        }
      }
    }
  }
}
