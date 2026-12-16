package com.monnaf.myaiworld;

import android.Manifest;
import android.content.ContentUris;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import android.util.Base64;
import android.util.Size;

import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

import java.io.ByteArrayOutputStream;
import java.io.File;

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
}
