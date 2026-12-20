package zckymc.tvguide.playback

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import zckymc.tvguide.data.PlaybackTarget
import zckymc.tvguide.data.ProviderProgrammeIntent
import zckymc.tvguide.data.ProviderId
import zckymc.tvguide.data.BbcIplayerProgrammeLink

sealed interface LaunchResult {
    data class Opened(val destination: String) : LaunchResult
    data class Failed(val message: String) : LaunchResult
}

class AppHandoffLauncher(private val context: Context) {
    /**
     * Selection is supplied from the immutable app state rather than read from a
     * second preference store. This keeps routing deterministic and testable.
     */
    fun launch(target: PlaybackTarget.ProviderHandoff, selectedPackage: String? = null): LaunchResult {
        val provider = target.provider

        // Prefer explicit provider mappings only; do not infer app packages.
        if (provider.packageCandidates.isEmpty()) {
            return LaunchResult.Failed("No ${provider.displayName} app is mapped.")
        }

        val packages = buildList {
            selectedPackage?.let(::add)
            addAll(provider.packageCandidates)
        }.distinct()

        // Exact provider-issued links take precedence over live-channel fallbacks.
        val verifiedProgrammeIntent = target.programmeIntent
            ?: target.contentUri
                ?.takeIf { provider.id == ProviderId.BBC_IPLAYER }
                ?.let(BbcIplayerProgrammeLink::intentOrNull)
        verifiedProgrammeIntent
            ?.takeIf { it.isComplete() && it.matchesSelectedPackage(selectedPackage) }
            ?.takeIf { it.providerPackageName in packages }
            ?.let { programmeIntent ->
                if (tryStart(programmeIntent.toIntent())) {
                    return LaunchResult.Opened("${provider.displayName} episode")
                }
            }

        target.contentUri?.let { uri ->
            packages.forEach { packageName ->
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uri)).apply {
                    setPackage(packageName)
                    addCategory(Intent.CATEGORY_BROWSABLE)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (tryStart(intent)) return LaunchResult.Opened("${provider.displayName} episode")
            }
        }

        // Only send a channel link to an installed app that declares it can handle it.
        target.channelUri?.let { uri ->
            packages.forEach { packageName ->
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uri)).apply {
                    setPackage(packageName)
                    addCategory(Intent.CATEGORY_BROWSABLE)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (tryStart(intent)) return LaunchResult.Opened("${provider.displayName} live channel")
            }
        }

        // Fallback to the installed provider app. Never redirect a Freeview Play TV
        // to a retail Play Store build that may be incompatible with the device.
        packages.forEach { packageName ->
            context.packageManager.getLeanbackLaunchIntentForPackage(packageName)?.let { intent ->
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (tryStart(intent)) return LaunchResult.Opened(provider.displayName)
            }
            context.packageManager.getLaunchIntentForPackage(packageName)?.let { intent ->
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (tryStart(intent)) return LaunchResult.Opened(provider.displayName)
            }
        }

        return LaunchResult.Failed("No ${provider.displayName} app is mapped.")
    }

    private fun tryStart(intent: Intent): Boolean = try {
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

}

// Inside apply, Intent's own members (e.g. categories) shadow this receiver's, so qualify them.
private fun ProviderProgrammeIntent.toIntent(): Intent = Intent(action).apply {
    val spec = this@toIntent
    setPackage(spec.packageName)
    spec.componentClassName?.let { component = ComponentName(spec.packageName, it) }
    spec.dataUri?.let { data = Uri.parse(it) }
    spec.mimeType?.let { type = it }
    spec.categories.forEach(::addCategory)
    spec.stringExtras.forEach { (key, value) -> putExtra(key, value) }
    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}
