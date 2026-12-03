package com.voxnatural.lab.zonos;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.Settings;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.json.JSONArray;
import org.json.JSONObject;

public final class ZonosPilot extends Instrumentation {
    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        start();
    }

    @Override public void onStart() {
        try {
            var context = getTargetContext();
            if (Settings.Global.getInt(context.getContentResolver(), Settings.Global.AIRPLANE_MODE_ON) != 1) {
                throw new IllegalStateException("The device is not in airplane mode");
            }
            System.loadLibrary("zonos_pilot");
            var input = new File(context.getFilesDir(), "models/gguf");
            var output = context.getCacheDir();
            var texts = Files.readAllLines(new File(input, "pilot-es.txt").toPath());
            if (texts.size() != 2) throw new IllegalArgumentException("Expected exactly two laboratory excerpts");
            long start = SystemClock.elapsedRealtime();
            long session = load(path(new File(input, "backbone-ptq.gguf")), path(new File(input, "zac-keep2.gguf")), 2);
            var report = new JSONObject().put("initialization_ms", SystemClock.elapsedRealtime() - start)
                .put("native_library_dir", context.getApplicationInfo().nativeLibraryDir).put("threads", 2);
            var samples = new JSONArray();
            try {
                int number = 1;
                for (String text : texts) {
                    var wave = new File(output, "zonos-" + number++ + ".wav");
                    long[] times = synthesize(session, text.getBytes(StandardCharsets.UTF_8), path(wave));
                    if (wave.length() <= 44 || times[4] < 1000) throw new IllegalStateException("Truncated WAV");
                    samples.put(new JSONObject().put("text", text).put("first_code_ms", times[0])
                        .put("generation_ms", times[1]).put("decode_and_write_ms", times[2])
                        .put("frames", times[3]).put("duration_ms", times[4]));
                }
                try (var status = Files.lines(new File("/proc/self/status").toPath())) {
                    report.put("peak_rss", status.filter(line -> line.startsWith("VmHWM:")).findFirst().orElse(""));
                }
            } finally {
                close(session);
            }
            byte[] json = report.put("samples", samples).toString(2).getBytes(StandardCharsets.UTF_8);
            Files.write(new File(output, "zonos-android.json").toPath(), json);
            var result = new Bundle();
            result.putString("status", "ok");
            finish(Activity.RESULT_OK, result);
        } catch (Throwable error) {
            var result = new Bundle();
            result.putString("stream", android.util.Log.getStackTraceString(error));
            finish(Activity.RESULT_CANCELED, result);
        }
    }

    private static byte[] path(File file) {
        return file.getAbsolutePath().getBytes(StandardCharsets.UTF_8);
    }

    private static native long load(byte[] backbone, byte[] decoder, int threads);
    private static native long[] synthesize(long handle, byte[] text, byte[] output);
    private static native void close(long handle);
}
