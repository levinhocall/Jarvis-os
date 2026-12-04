package com.jarvis.assistant.audio

import android.content.Context
import android.content.res.AssetManager
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.jarvis.assistant.audio.wake.ModelArchive
import com.jarvis.assistant.audio.wake.OfflineSpeechPack
import org.vosk.Model
import org.vosk.SpeakerModel
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/** Bundled offline model, unpacked atomically and loaded only for explicit audio features. */
object VoskModelManager {
    private val ready = MutableStateFlow(false)
    val isModelReady = ready.asStateFlow()
    private val speakerReady = MutableStateFlow(false)
    val isSpeakerModelReady = speakerReady.asStateFlow()
    private val state = MutableStateFlow("Bundled offline model · not loaded")
    val status = state.asStateFlow()
    @Volatile var model: Model? = null; private set
    @Volatile var speakerModel: SpeakerModel? = null; private set
    private val initializing = AtomicBoolean(false)
    internal val installationMutex = Mutex()
    @Volatile internal var loadedPath: String? = null; private set

    fun init(context: Context, scope: CoroutineScope, includeSpeaker: Boolean = true) {
        if (model != null && (!includeSpeaker || speakerModel != null)) return
        if (!initializing.compareAndSet(false, true)) return
        scope.launch(Dispatchers.IO) {
            try {
                if (model == null) {
                    state.value = "Preparing bundled offline speech model…"
                    installationMutex.withLock {
                        val downloaded = File(context.filesDir,"vosk-downloaded")
                        val required = com.jarvis.assistant.audio.wake.ModelArchive.required
                        var folder = if (File(downloaded,".jarvis-complete").isFile && required.all { File(downloaded,it).length()>0 }) downloaded
                            else unpack(context,"model-en-us","vosk-model",required)
                        val loaded = try { Model(folder.absolutePath) } catch (_: Exception) {
                            // Only disposable speech-model files are repaired; no user database is touched.
                            folder.deleteRecursively()
                            folder = unpack(context,"model-en-us","vosk-model",required)
                            Model(folder.absolutePath)
                        }
                        loadedPath = folder.absolutePath
                        model = loaded
                        ready.value = true
                    }
                }
                if (includeSpeaker && speakerModel == null) {
                    var folder = unpack(context, "model-spk", "vosk-spk-model", listOf("final.ext.raw"))
                    speakerModel = try { SpeakerModel(folder.absolutePath) } catch (_: Exception) {
                        folder.deleteRecursively()
                        folder = unpack(context,"model-spk","vosk-spk-model",listOf("final.ext.raw"))
                        SpeakerModel(folder.absolutePath)
                    }
                    speakerReady.value = true
                }
                state.value = "Offline Vosk model ready"
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { state.value = "Offline model could not load (${error.javaClass.simpleName}). Retry from Wake Word." }
            catch (_: OutOfMemoryError) { state.value = "Not enough free memory for offline speech. Close other apps and retry." }
            catch (error: LinkageError) { state.value = "Offline speech native library unavailable on this device (${error.javaClass.simpleName})." }
        }.invokeOnCompletion { initializing.set(false) }
    }
    fun isHindiSpeechInstalled(context: Context): Boolean {
        val pack = OfflineSpeechPack.HINDI
        val folder = File(context.filesDir, pack.installDirectory)
        val marker = File(folder, ".jarvis-complete")
        return runCatching {
            marker.isFile && marker.length() in 1L..128L && marker.readText() == pack.installMarker &&
                ModelArchive.required.all { File(folder, it).length() > 0L }
        }.getOrDefault(false)
    }

    /** Hindi is separate from the English wake model and closes when this decode finishes. */
    suspend fun <T> withOfflineSpeechModel(context: Context, useHindi: Boolean, decode: (Model) -> T): T? {
        if (!useHindi) return model?.let(decode)
        return installationMutex.withLock {
            if (!isHindiSpeechInstalled(context)) return@withLock null
            val folder = File(context.filesDir, OfflineSpeechPack.HINDI.installDirectory)
            val hindi = Model(folder.absolutePath)
            try {
                decode(hindi)
            } finally {
                hindi.close()
            }
        }
    }

    private fun unpack(context: Context, asset: String, name: String, required: List<String>): File {
        val target = File(context.filesDir, name)
        if (File(target, ".jarvis-complete").isFile && required.all { File(target, it).let { f -> f.isFile && f.length() > 0 } }) return target
        val staging = File(context.filesDir, "$name.staging")
        staging.deleteRecursively(); check(staging.mkdirs())
        try {
            copy(context.assets, asset, staging)
            check(required.all { File(staging, it).length() > 0 }) { "Incomplete model assets" }
            File(staging, ".jarvis-complete").writeText("bundled-v1")
            check(!target.exists() || target.deleteRecursively())
            check(staging.renameTo(target)) { "Model installation could not complete" }
            return target
        } finally { staging.deleteRecursively() }
    }
    private fun copy(assets: AssetManager, path: String, target: File) {
        val children = assets.list(path).orEmpty()
        if (children.isEmpty()) {
            target.parentFile?.mkdirs()
            assets.open(path).use { input -> target.outputStream().use { input.copyTo(it) } }
        } else {
            target.mkdirs()
            children.forEach { copy(assets, "$path/$it", File(target, it)) }
        }
    }
}
