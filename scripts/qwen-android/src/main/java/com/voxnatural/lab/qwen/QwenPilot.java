package com.voxnatural.lab.qwen;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.Settings;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.json.JSONObject;

public final class QwenPilot extends Instrumentation {
    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        start();
    }

    @Override public void onStart() {
        var result = new Bundle();
        try {
            var context = getTargetContext();
            if (Settings.Global.getInt(context.getContentResolver(), Settings.Global.AIRPLANE_MODE_ON) != 1) {
                throw new IllegalStateException("Airplane mode is required");
            }
            System.loadLibrary("qwen_android_probe");
            var wave = new File(context.getCacheDir(), "qwen-android.wav");
            long start = SystemClock.elapsedRealtime();
            long[] times = synthesize(new File(context.getFilesDir(), "models").getAbsolutePath(), wave.getAbsolutePath());
            if (wave.length() <= 44 || times[4] <= times[5]) throw new IllegalStateException("Incomplete WAV");
            var report = new JSONObject().put("load_ms", times[0]).put("generate_ms", times[1])
                .put("decode_ms", times[2]).put("first_code_ms", times[3]).put("frames", times[4])
                .put("sample_rate", times[5]).put("first_audio_ms", times[6])
                .put("wall_ms", SystemClock.elapsedRealtime() - start).put("threads", 1);
            try (var status = Files.lines(new File("/proc/self/status").toPath())) {
                report.put("peak_rss", status.filter(line -> line.startsWith("VmHWM:")).findFirst().orElse(""));
            }
            Files.write(new File(context.getCacheDir(), "qwen-android.json").toPath(),
                report.toString(2).getBytes(StandardCharsets.UTF_8));
            result.putString("status", "ok");
            finish(Activity.RESULT_OK, result);
        } catch (Throwable error) {
            result.putString("stream", android.util.Log.getStackTraceString(error));
            finish(Activity.RESULT_CANCELED, result);
        }
    }

    private static native long[] synthesize(String models, String output);
}
