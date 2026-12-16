package com.monnaf.myaiworld;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.ContentUris;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.util.Base64;
import android.util.Size;

import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.ActivityCallback;
import com.getcapacitor.annotation.CapacitorPlugin;

import androidx.activity.result.ActivityResult;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

// v5.8: PLAYit-style library. With storage permission, list every video/song
// on the phone from MediaStore (name, size, duration, folder), thumbnails on
// demand. JS falls back to the file picker when permission is denied.
@CapacitorPlugin(name = "MediaScan")
public class MediaScanPlugin extends Plugin {

    private String[] neededPerms() {
        if (Build.VERSION.SDK_INT >= 33) {
            return new String[] {
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_AUDIO
            };
        }
        return new String[] { Manifest.permission.READ_EXTERNAL_STORAGE };
    }

    private boolean granted() {
        for (String p : neededPerms()) {
            if (ContextCompat.checkSelfPermission(getContext(), p)
                    != PackageManager.PERMISSION_GRANTED) return false;
        }
        return true;
    }

    @PluginMethod
    public void checkPermission(PluginCall call) {
        JSObject ret = new JSObject();
        ret.put("granted", granted());
        ret.put("sdk", Build.VERSION.SDK_INT);
        call.resolve(ret);
    }

    @PluginMethod
    public void requestPermission(PluginCall call) {
        JSObject ret = new JSObject();
        if (granted()) {
            ret.put("granted", true);
            call.resolve(ret);
            return;
        }
        try {
            ActivityCompat.requestPermissions(getActivity(), neededPerms(), 5808);
            ret.put("granted", false);
            ret.put("requested", true);
        } catch (Exception e) {
            ret.put("granted", false);
            ret.put("error", e.getMessage());
        }
        call.resolve(ret);
    }

    private String folderOf(String relPath, String dataPath) {
        String p = (relPath != null && !relPath.isEmpty()) ? relPath : dataPath;
        if (p == null || p.isEmpty()) return "ফোন";
        p = p.replace('\\', '/');
        if (p.endsWith("/")) p = p.substring(0, p.length() - 1);
        int slash = p.lastIndexOf('/');
        // For a full file path, folder is the parent dir name.
        if (relPath == null || relPath.isEmpty()) {
            if (slash > 0) {
                String parent = p.substring(0, slash);
                int s2 = parent.lastIndexOf('/');
                return s2 >= 0 ? parent.substring(s2 + 1) : parent;
            }
            return "ফোন";
        }
        return slash >= 0 ? p.substring(slash + 1) : p;
    }

    @PluginMethod
    public void scan(PluginCall call) {
        if (!granted()) {
            call.reject("PERMISSION_DENIED");
            return;
        }
        String kind = call.getString("kind", "video");
        int limit = call.getInt("limit", 500);
        boolean audio = "audio".equals(kind);
        Uri collection = audio
            ? MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            : MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
        String[] cols = audio
            ? new String[] {
                MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DISPLAY_NAME,
                MediaStore.Audio.Media.SIZE, MediaStore.Audio.Media.DURATION,
                MediaStore.Audio.Media.DATE_MODIFIED, MediaStore.Audio.Media.DATA,
                MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ALBUM,
                Build.VERSION.SDK_INT >= 29 ? MediaStore.Audio.Media.RELATIVE_PATH
                                             : MediaStore.Audio.Media.DATA
              }
            : new String[] {
                MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME,
                MediaStore.Video.Media.SIZE, MediaStore.Video.Media.DURATION,
                MediaStore.Video.Media.DATE_MODIFIED, MediaStore.Video.Media.DATA,
                MediaStore.Video.Media.WIDTH, MediaStore.Video.Media.HEIGHT,
                Build.VERSION.SDK_INT >= 29 ? MediaStore.Video.Media.RELATIVE_PATH
                                             : MediaStore.Video.Media.DATA
              };
        JSArray items = new JSArray();
        // Query off the UI thread; large libraries can take a moment.
        new Thread(() -> {
            try (Cursor c = getContext().getContentResolver().query(
                    collection, cols, null, null,
                    MediaStore.MediaColumns.DATE_MODIFIED + " DESC")) {
                if (c != null) {
                    while (c.moveToNext() && items.length() < limit) {
                        long id = c.getLong(0);
                        String name = c.getString(1);
                        long size = c.getLong(2);
                        long dur = c.isNull(3) ? 0 : c.getLong(3);
                        long mod = c.getLong(4);
                        String data = c.isNull(5) ? "" : c.getString(5);
                        String rel = Build.VERSION.SDK_INT >= 29 && !c.isNull(8)
                            ? c.getString(8) : null;
                        JSObject o = new JSObject();
                        o.put("id", id);
                        o.put("name", name == null ? "" : name);
                        o.put("size", size);
                        o.put("dur", dur / 1000.0);
                        o.put("modified", mod * 1000L);
                        o.put("path", data);
                        o.put("uri", ContentUris.withAppendedId(collection, id).toString());
                        o.put("folder", folderOf(rel, data));
                        if (audio) {
                            o.put("artist", c.isNull(6) ? "" : c.getString(6));
                            o.put("album", c.isNull(7) ? "" : c.getString(7));
                        } else {
                            o.put("width", c.isNull(6) ? 0 : c.getInt(6));
                            o.put("height", c.isNull(7) ? 0 : c.getInt(7));
                        }
                        items.put(o);
                    }
                }
                JSObject ret = new JSObject();
                ret.put("items", items);
                ret.put("count", items.length());
                call.resolve(ret);
            } catch (Exception e) {
                call.reject("SCAN_FAILED: " + e.getMessage());
            }
        }).start();
    }

    @PluginMethod
    public void thumb(PluginCall call) {
        long id = call.getLong("id", 0L);
        String kind = call.getString("kind", "video");
        Uri collection = "audio".equals(kind)
            ? MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            : MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
        Uri uri = ContentUris.withAppendedId(collection, id);
        new Thread(() -> {
            JSObject ret = new JSObject();
            try {
                Bitmap bmp = null;
                if (Build.VERSION.SDK_INT >= 29) {
                    bmp = getContext().getContentResolver()
                        .loadThumbnail(uri, new Size(192, 120), null);
                } else if (!"audio".equals(kind)) {
                    bmp = MediaStore.Video.Thumbnails.getThumbnail(
                        getContext().getContentResolver(), id,
                        MediaStore.Video.Thumbnails.MINI_KIND, null);
                }
                if (bmp != null) {
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    bmp.compress(Bitmap.CompressFormat.JPEG, 70, out);
                    ret.put("data", "data:image/jpeg;base64," +
                        Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP));
                }
            } catch (Exception ignored) {
                // No thumbnail: JS shows the 🎬/🎵 placeholder.
            }
            call.resolve(ret);
        }).start();
    }

    // v9.2: AI subtitle from speech. Decode ONE chunk of the video's audio
    // track to 16kHz mono WAV (base64) so JS can send it to Gemini for
    // transcription + Bengali translation. Chunked calls keep memory bounded
    // even for multi-GB videos; JS loops chunk by chunk with progress.
    @PluginMethod
    public void audioChunk(PluginCall call) {
        String path = call.getString("path", "");
        String uri = call.getString("uri", "");
        double start = call.getDouble("start", 0.0);
        double dur = call.getDouble("dur", 60.0);
        new Thread(() -> {
            try {
                call.resolve(extractAudioChunk(path, uri, start, dur));
            } catch (Exception e) {
                String m = e.getMessage();
                call.reject(m == null || m.isEmpty() ? "AUDIO_EXTRACT_FAILED" : m);
            }
        }).start();
    }

    private JSObject extractAudioChunk(String path, String uriS, double start, double dur) throws Exception {
        if (dur <= 0) dur = 60;
        if (dur > 240) dur = 240;
        if (start < 0) start = 0;
        MediaExtractor ex = new MediaExtractor();
        MediaCodec codec = null;
        try {
            if (path != null && !path.isEmpty() && new File(path).exists()) {
                ex.setDataSource(path);
            } else if (uriS != null && !uriS.isEmpty()) {
                ex.setDataSource(getContext(), Uri.parse(uriS), null);
            } else {
                throw new Exception("NO_SOURCE");
            }
            int track = -1;
            MediaFormat fmt = null;
            String mime = "";
            for (int i = 0; i < ex.getTrackCount(); i++) {
                MediaFormat f = ex.getTrackFormat(i);
                String m = f.getString(MediaFormat.KEY_MIME);
                if (m != null && m.startsWith("audio/")) { track = i; fmt = f; mime = m; break; }
            }
            if (track < 0 || fmt == null) throw new Exception("NO_AUDIO_TRACK");
            long durationUs = fmt.containsKey(MediaFormat.KEY_DURATION)
                ? fmt.getLong(MediaFormat.KEY_DURATION) : 0;
            int outRate = fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)
                ? fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) : 44100;
            int outCh = fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)
                ? fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) : 1;
            int pcmEnc = AudioFormat.ENCODING_PCM_16BIT;
            ex.selectTrack(track);
            if (start > 0) ex.seekTo((long) (start * 1000000.0), MediaExtractor.SEEK_TO_CLOSEST_SYNC);
            try {
                codec = MediaCodec.createDecoderByType(mime);
            } catch (Exception e) {
                throw new Exception("AUDIO_CODEC_UNSUPPORTED: " + mime);
            }
            codec.configure(fmt, null, null, 0);
            codec.start();
            long startUs = (long) (start * 1000000.0);
            long endUs = (long) ((start + dur) * 1000000.0);
            ByteArrayOutputStream mono = new ByteArrayOutputStream();
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inDone = false, outDone = false;
            long firstPts = -1, lastPts = -1;
            int guard = 0;
            int idle = 0;
            while (!outDone && guard++ < 200000) {
                if (!inDone) {
                    int inIdx = codec.dequeueInputBuffer(10000);
                    if (inIdx >= 0) {
                        ByteBuffer inBuf = codec.getInputBuffer(inIdx);
                        int n = -1;
                        long pts = -1;
                        if (inBuf != null) {
                            inBuf.clear();
                            n = ex.readSampleData(inBuf, 0);
                            pts = ex.getSampleTime();
                        }
                        if (n < 0 || pts < 0 || pts >= endUs) {
                            codec.queueInputBuffer(inIdx, 0, 0, Math.max(pts, 0),
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inDone = true;
                        } else {
                            codec.queueInputBuffer(inIdx, 0, n, pts, 0);
                            ex.advance();
                        }
                    }
                }
                int outIdx = codec.dequeueOutputBuffer(info, 10000);
                if (outIdx < 0 && inDone) { if (++idle > 500) break; } else if (outIdx >= 0) { idle = 0; }
                if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat of = codec.getOutputFormat();
                    if (of.containsKey(MediaFormat.KEY_SAMPLE_RATE))
                        outRate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    if (of.containsKey(MediaFormat.KEY_CHANNEL_COUNT))
                        outCh = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                    if (of.containsKey(MediaFormat.KEY_PCM_ENCODING))
                        pcmEnc = of.getInteger(MediaFormat.KEY_PCM_ENCODING);
                } else if (outIdx >= 0) {
                    if (info.size > 0 && info.presentationTimeUs < endUs) {
                        ByteBuffer ob = codec.getOutputBuffer(outIdx);
                        if (ob != null) {
                            ob.order(ByteOrder.LITTLE_ENDIAN);
                            ob.position(info.offset);
                            ob.limit(info.offset + info.size);
                            boolean isFloat = pcmEnc == AudioFormat.ENCODING_PCM_FLOAT;
                            int bytesPer = isFloat ? 4 : 2;
                            int ch = Math.max(1, outCh);
                            int frames = info.size / (bytesPer * ch);
                            int skip = 0;
                            if (info.presentationTimeUs < startUs && outRate > 0) {
                                skip = (int) Math.min(frames,
                                    (startUs - info.presentationTimeUs) * outRate / 1000000L);
                            }
                            for (int fr = 0; fr < frames; fr++) {
                                double sum = 0;
                                for (int c = 0; c < ch; c++) {
                                    sum += isFloat ? ob.getFloat() : ob.getShort() / 32768.0;
                                }
                                if (fr < skip) continue;
                                double v = Math.max(-1.0, Math.min(1.0, sum / ch));
                                int s16 = (int) Math.round(v * 32767.0);
                                mono.write(s16 & 0xff);
                                mono.write((s16 >> 8) & 0xff);
                            }
                            if (frames > skip) {
                                if (firstPts < 0) firstPts = info.presentationTimeUs;
                                lastPts = info.presentationTimeUs;
                            }
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outDone = true;
                }
            }
            byte[] monoBytes = mono.toByteArray();
            int inSamples = monoBytes.length / 2;
            int targetRate = 16000;
            int outSamples = outRate > 0 ? (int) ((long) inSamples * targetRate / outRate) : 0;
            ByteArrayOutputStream wav = new ByteArrayOutputStream();
            writeWavHeader(wav, outSamples * 2, targetRate);
            for (int i = 0; i < outSamples; i++) {
                double pos = outRate > 0 ? (double) i * outRate / targetRate : 0;
                int i0 = (int) Math.floor(pos);
                int i1 = Math.min(inSamples - 1, i0 + 1);
                double frac = pos - i0;
                int s0 = i0 < inSamples ? sampleAt(monoBytes, i0) : 0;
                int s1 = i1 >= 0 && i1 < inSamples ? sampleAt(monoBytes, i1) : s0;
                int v = (int) Math.round(s0 + (s1 - s0) * frac);
                wav.write(v & 0xff);
                wav.write((v >> 8) & 0xff);
            }
            double base = firstPts > startUs ? firstPts / 1000000.0 : start;
            JSObject ret = new JSObject();
            ret.put("data", Base64.encodeToString(wav.toByteArray(), Base64.NO_WRAP));
            ret.put("mime", "audio/wav");
            ret.put("base", base);
            ret.put("seconds", targetRate > 0 ? (double) outSamples / targetRate : 0);
            ret.put("duration", durationUs > 0 ? durationUs / 1000000.0 : 0);
            ret.put("codec", mime);
            ret.put("empty", outSamples == 0);
            return ret;
        } finally {
            if (codec != null) {
                try { codec.stop(); } catch (Exception ignored) {}
                try { codec.release(); } catch (Exception ignored) {}
            }
            try { ex.release(); } catch (Exception ignored) {}
        }
    }

    // v9.3: native document picker. A WebView <input type=file> only gives JS
    // a Blob (no path/URI), so audioChunk/frameChunk cannot reach large picked
    // files. ACTION_OPEN_DOCUMENT returns a content URI (persistable read
    // grant) that MediaExtractor/MediaMetadataRetriever can open directly,
    // however large the file is.
    @PluginMethod
    public void pickVideo(PluginCall call) {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("video/*");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
            | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(call, intent, "pickVideoResult");
    }

    @ActivityCallback
    private void pickVideoResult(PluginCall call, ActivityResult result) {
        if (call == null) return;
        if (result.getResultCode() != Activity.RESULT_OK
                || result.getData() == null || result.getData().getData() == null) {
            call.reject("PICK_CANCELLED");
            return;
        }
        Uri uri = result.getData().getData();
        try {
            getContext().getContentResolver().takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Exception ignored) {}
        String name = "video";
        long size = 0;
        try (Cursor c = getContext().getContentResolver().query(
                uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                int si = c.getColumnIndex(OpenableColumns.SIZE);
                if (ni >= 0 && !c.isNull(ni)) name = c.getString(ni);
                if (si >= 0 && !c.isNull(si)) size = c.getLong(si);
            }
        } catch (Exception ignored) {}
        double duration = 0;
        MediaMetadataRetriever mmr = new MediaMetadataRetriever();
        try {
            mmr.setDataSource(getContext(), uri);
            String d = mmr.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_DURATION);
            if (d != null) duration = Long.parseLong(d) / 1000.0;
        } catch (Exception ignored) {
        } finally {
            try { mmr.release(); } catch (Exception ignored) {}
        }
        JSObject ret = new JSObject();
        ret.put("uri", uri.toString());
        ret.put("name", name);
        ret.put("size", size);
        ret.put("duration", duration);
        call.resolve(ret);
    }

    // v9.3: OCR of burnt-in subtitles. Return bottom-half frames (JPEG b64)
    // every `step` seconds inside [start, start+dur) so JS can send them to
    // Gemini vision, which reads the on-screen subtitle text and translates
    // it to Bengali. Works for library files and native-picked URIs alike.
    @PluginMethod
    public void frameChunk(PluginCall call) {
        String path = call.getString("path", "");
        String uri = call.getString("uri", "");
        double start = call.getDouble("start", 0.0);
        double dur = call.getDouble("dur", 60.0);
        double step = call.getDouble("step", 3.0);
        new Thread(() -> {
            try {
                call.resolve(extractFrames(path, uri, start, dur, step));
            } catch (Exception e) {
                String m = e.getMessage();
                call.reject(m == null || m.isEmpty() ? "FRAME_EXTRACT_FAILED" : m);
            }
        }).start();
    }

    private JSObject extractFrames(String path, String uriS,
            double start, double dur, double step) throws Exception {
        if (dur <= 0) dur = 60;
        if (dur > 180) dur = 180;
        if (step < 1) step = 1;
        if (start < 0) start = 0;
        MediaMetadataRetriever mmr = new MediaMetadataRetriever();
        try {
            if (path != null && !path.isEmpty() && new File(path).exists()) {
                mmr.setDataSource(path);
            } else if (uriS != null && !uriS.isEmpty()) {
                mmr.setDataSource(getContext(), Uri.parse(uriS));
            } else {
                throw new Exception("NO_SOURCE");
            }
            double duration = 0;
            String d = mmr.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_DURATION);
            if (d != null) duration = Long.parseLong(d) / 1000.0;
            JSArray frames = new JSArray();
            for (double t = start; t < start + dur; t += step) {
                if (duration > 0 && t >= duration) break;
                Bitmap bmp = null;
                try {
                    bmp = mmr.getFrameAtTime((long) (t * 1000000.0),
                        MediaMetadataRetriever.OPTION_CLOSEST);
                } catch (Exception ignored) {}
                if (bmp == null) {
                    try {
                        bmp = mmr.getFrameAtTime((long) (t * 1000000.0),
                            MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                    } catch (Exception ignored) {}
                }
                if (bmp == null) continue;
                int w = bmp.getWidth(), h = bmp.getHeight();
                // Burnt-in subtitles sit in the bottom half; crop to it so
                // the text is larger for OCR and the JPEG stays small.
                int cropY = (int) (h * 0.45);
                Bitmap crop = Bitmap.createBitmap(bmp, 0, cropY, w, h - cropY);
                if (crop != bmp) bmp.recycle();
                int targetW = Math.min(960, crop.getWidth());
                if (crop.getWidth() > targetW) {
                    int targetH = Math.max(1,
                        crop.getHeight() * targetW / crop.getWidth());
                    Bitmap scaled = Bitmap.createScaledBitmap(
                        crop, targetW, targetH, true);
                    if (scaled != crop) crop.recycle();
                    crop = scaled;
                }
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                crop.compress(Bitmap.CompressFormat.JPEG, 72, out);
                crop.recycle();
                JSObject fr = new JSObject();
                fr.put("t", t);
                fr.put("data", Base64.encodeToString(
                    out.toByteArray(), Base64.NO_WRAP));
                frames.put(fr);
            }
            JSObject ret = new JSObject();
            ret.put("frames", frames);
            ret.put("duration", duration);
            ret.put("empty", frames.length() == 0);
            return ret;
        } finally {
            try { mmr.release(); } catch (Exception ignored) {}
        }
    }

    private int sampleAt(byte[] b, int i) {
        int lo = b[i * 2] & 0xff;
        int hi = b[i * 2 + 1];
        return (hi << 8) | lo;
    }

    private void writeWavHeader(ByteArrayOutputStream out, int dataLen, int rate) {
        writeAscii(out, "RIFF"); writeIntLE(out, 36 + dataLen);
        writeAscii(out, "WAVEfmt "); writeIntLE(out, 16);
        writeShortLE(out, 1); writeShortLE(out, 1);
        writeIntLE(out, rate); writeIntLE(out, rate * 2);
        writeShortLE(out, 2); writeShortLE(out, 16);
        writeAscii(out, "data"); writeIntLE(out, dataLen);
    }
    private void writeAscii(ByteArrayOutputStream out, String t) {
        for (int i = 0; i < t.length(); i++) out.write((byte) t.charAt(i));
    }
    private void writeIntLE(ByteArrayOutputStream out, int v) {
        out.write(v & 0xff); out.write((v >> 8) & 0xff);
        out.write((v >> 16) & 0xff); out.write((v >> 24) & 0xff);
    }
    private void writeShortLE(ByteArrayOutputStream out, int v) {
        out.write(v & 0xff); out.write((v >> 8) & 0xff);
    }
}
