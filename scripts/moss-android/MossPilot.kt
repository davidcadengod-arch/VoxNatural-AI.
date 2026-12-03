package com.openmoss.ttsnano.onnxruntime

import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

class MossPilot : Instrumentation() {
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        try {
            check(Settings.Global.getInt(targetContext.contentResolver, Settings.Global.AIRPLANE_MODE_ON) == 1)
            System.loadLibrary("vox_moss_tokenizer")
            val root = File(targetContext.getExternalFilesDir(null), "moss_tts_onnx")
            val tokenizer = File(root, "MOSS-TTS-Nano-100M-ONNX/tokenizer.model")
            val output = targetContext.cacheDir
            val receivedText = File(root, "pilot-es.txt").readLines().filter(String::isNotBlank)
            require(receivedText.size == 2)
            val nativeLibraries = targetContext.applicationInfo.nativeLibraryDir
            val report = JSONObject().put("native_library_dir", nativeLibraries)
                .put("offline", true).put("threads", 2)
            val measures = JSONArray()
            val started = SystemClock.elapsedRealtime()
            MossOnnxDemoEngine(root, output, cpuThreads = 2).use { engine ->
                report.put("initialization_ms", SystemClock.elapsedRealtime() - started)
                for ((index, text) in receivedText.withIndex()) {
                    val tokens = encode(tokenizer.path.toByteArray(), text.toByteArray())
                    val wave = File(output, "sample-${index + 1}.wav")
                    val result = engine.synthesize(tokens, wave, maxFrames = 512, seed = 724L)
                    check(result.generatedFrames in 1..511) { "Decoder reached the safety limit" }
                    check(wave.length() > 44 && result.durationMs > 1000) { "Empty or truncated output" }
                    measures.put(JSONObject().put("tokens", JSONArray(tokens.toList()))
                        .put("text", text).put("elapsed_ms", result.elapsedMs)
                        .put("duration_ms", result.durationMs).put("frames", result.generatedFrames)
                        .put("rtf", result.elapsedMs.toDouble() / result.durationMs))
                }
            }
            val highWater = File("/proc/self/status").useLines { lines -> lines.firstOrNull { it.startsWith("VmHWM:") } }
            File(output, "moss-android.json").writeText(report.put("samples", measures).put("peak_rss", highWater).toString(2))
            finish(Activity.RESULT_OK, Bundle().apply { putString("status", "ok") })
        } catch (error: Throwable) {
            finish(Activity.RESULT_CANCELED, Bundle().apply { putString("stream", error.stackTraceToString()) })
        }
    }

    private external fun encode(path: ByteArray, text: ByteArray): IntArray
}
