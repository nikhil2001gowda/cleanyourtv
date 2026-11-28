package com.gathin.tvhome;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Fetches curated 4K/8K SFW 16:9 wallpapers from public APIs (Wallhaven SFW General + Bing UHD fallback)
 * when the TV is online, rotating every 5 minutes. When offline, shows the last fetched wallpaper or
 * invokes onWallpaperFailed() so Home falls back to dynamic app-reactive ambient glow.
 */
final class OnlineWallpaperFetcher {

    interface Callback {
        void onWallpaperLoaded(Bitmap bitmap);
        void onWallpaperFailed();
    }

    private static final String TAG = "OnlineWallpaper";
    static final long ROTATION_INTERVAL_MS = 5 * 60_000L;
    private static final int DIM_SCRIM = 0x40000000;
    private static final String[] QUERIES = {
            "nature landscape",
            "minimalist dark",
            "space nebula",
            "mountain sunset",
            "ocean aerial",
            "abstract dark"
    };

    private final Context context;
    private final Callback callback;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Random random = new Random();
    private final int targetWidth;
    private final int targetHeight;
    private final long intervalMs;
    private final File lastWallpaperFile;
    private final List<String> pool = new ArrayList<>();

    private boolean running;
    private boolean destroyed;
    private int poolIndex = -1;
    private long lastFetchTime;

    private final Runnable rotateRunnable = new Runnable() {
        @Override
        public void run() {
            if (!running || destroyed) return;
            fetchNow();
            mainHandler.postDelayed(this, intervalMs);
        }
    };

    OnlineWallpaperFetcher(Context context, int targetWidth, int targetHeight, long intervalMs, Callback callback) {
        this.context = context.getApplicationContext();
        this.targetWidth = targetWidth > 0 ? targetWidth : 1920;
        this.targetHeight = targetHeight > 0 ? targetHeight : 1080;
        this.intervalMs = intervalMs > 0 ? intervalMs : ROTATION_INTERVAL_MS;
        this.callback = callback;
        File dir = new File(this.context.getFilesDir(), "online_wallpapers");
        if (dir.exists() && !dir.isDirectory()) dir.delete();
        if (!dir.exists()) dir.mkdirs();
        this.lastWallpaperFile = new File(dir, "last_wallpaper.jpg");
    }

    void start() {
        if (running || destroyed) return;
        running = true;
        long now = System.currentTimeMillis();
        if (lastFetchTime == 0 || now - lastFetchTime >= intervalMs) {
            fetchNow();
            mainHandler.removeCallbacks(rotateRunnable);
            mainHandler.postDelayed(rotateRunnable, intervalMs);
        } else {
            long remaining = Math.max(1_000L, intervalMs - (now - lastFetchTime));
            mainHandler.removeCallbacks(rotateRunnable);
            mainHandler.postDelayed(rotateRunnable, remaining);
        }
    }

    void stop() {
        running = false;
        mainHandler.removeCallbacks(rotateRunnable);
    }

    void destroy() {
        stop();
        destroyed = true;
        executor.shutdownNow();
    }

    private void fetchNow() {
        executor.execute(() -> {
            if (destroyed) return;

            if (!isOnline()) {
                Bitmap cached = decodeFile(lastWallpaperFile);
                postResult(cached);
                return;
            }

            // Show cached wallpaper immediately on cold start while downloading a fresh one.
            if (lastFetchTime == 0 && lastWallpaperFile.isFile() && lastWallpaperFile.length() > 4096) {
                Bitmap cached = decodeFile(lastWallpaperFile);
                if (cached != null) postResult(cached);
            }

            Bitmap downloaded = fetchFreshOnline();
            if (downloaded != null) {
                lastFetchTime = System.currentTimeMillis();
                postResult(downloaded);
            } else {
                Bitmap fallback = decodeFile(lastWallpaperFile);
                postResult(fallback);
            }
        });
    }

    private void postResult(Bitmap bitmap) {
        if (destroyed) return;
        mainHandler.post(() -> {
            if (destroyed) return;
            if (bitmap != null) {
                callback.onWallpaperLoaded(bitmap);
            } else {
                callback.onWallpaperFailed();
            }
        });
    }

    private boolean isOnline() {
        try {
            ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                Network net = cm.getActiveNetwork();
                if (net == null) return false;
                NetworkCapabilities caps = cm.getNetworkCapabilities(net);
                return caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
            }
            NetworkInfo info = cm.getActiveNetworkInfo();
            return info != null && info.isConnected();
        } catch (Throwable t) {
            return false;
        }
    }

    private Bitmap fetchFreshOnline() {
        try {
            if (pool.isEmpty() || poolIndex >= pool.size() - 1) {
                refillPoolFromWallhaven();
                if (pool.isEmpty()) refillPoolFromBing();
                poolIndex = -1;
            }
            for (int attempts = 0; attempts < 3 && !pool.isEmpty(); attempts++) {
                poolIndex = (poolIndex + 1) % pool.size();
                String url = pool.get(poolIndex);
                if (downloadToCache(url)) {
                    Bitmap bmp = decodeFile(lastWallpaperFile);
                    if (bmp != null) return bmp;
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "Online wallpaper fetch failed: " + t.getMessage());
        }
        return null;
    }

    private void refillPoolFromWallhaven() {
        try {
            String q = URLEncoder.encode(QUERIES[random.nextInt(QUERIES.length)], "UTF-8");
            String api = "https://wallhaven.cc/api/v1/search?q=" + q
                    + "&categories=100&purity=100&atleast=3840x2160&ratios=16x9&sorting=toplist&topRange=1y";
            String body = httpGetText(api);
            if (body == null) return;
            JSONObject root = new JSONObject(body);
            JSONArray data = root.optJSONArray("data");
            if (data == null || data.length() == 0) return;

            List<String> fresh = new ArrayList<>();
            for (int i = 0; i < data.length(); i++) {
                JSONObject item = data.optJSONObject(i);
                if (item == null) continue;
                if (!"sfw".equals(item.optString("purity"))) continue;
                if (!"general".equals(item.optString("category"))) continue;
                String path = item.optString("path");
                if (path.startsWith("https://")) fresh.add(path);
            }
            if (!fresh.isEmpty()) {
                java.util.Collections.shuffle(fresh, random);
                pool.clear();
                pool.addAll(fresh);
            }
        } catch (Throwable t) {
            Log.w(TAG, "Wallhaven API failed: " + t.getMessage());
        }
    }

    private void refillPoolFromBing() {
        try {
            String body = httpGetText("https://www.bing.com/HPImageArchive.aspx?format=js&idx=0&n=8&mkt=en-US");
            if (body == null) return;
            JSONObject root = new JSONObject(body);
            JSONArray images = root.optJSONArray("images");
            if (images == null || images.length() == 0) return;

            List<String> fresh = new ArrayList<>();
            for (int i = 0; i < images.length(); i++) {
                JSONObject im = images.optJSONObject(i);
                if (im == null) continue;
                String base = im.optString("urlbase");
                if (!base.isEmpty()) fresh.add("https://www.bing.com" + base + "_UHD.jpg");
            }
            if (!fresh.isEmpty()) {
                java.util.Collections.shuffle(fresh, random);
                pool.clear();
                pool.addAll(fresh);
            }
        } catch (Throwable t) {
            Log.w(TAG, "Bing API failed: " + t.getMessage());
        }
    }

    private String httpGetText(String urlStr) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(10000);
            conn.setRequestProperty("User-Agent", "CleanMyTV/3.6 (Android TV)");
            if (conn.getResponseCode() != 200) return null;
            try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
                return sb.toString();
            }
        } catch (Throwable t) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private boolean downloadToCache(String urlStr) {
        File tmp = new File(lastWallpaperFile.getParentFile(), "last_wallpaper.tmp");
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(20000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "CleanMyTV/3.6 (Android TV)");
            if (conn.getResponseCode() != 200) return false;
            try (InputStream in = conn.getInputStream(); FileOutputStream out = new FileOutputStream(tmp)) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            }
            if (tmp.length() < 8192) {
                tmp.delete();
                return false;
            }
            if (lastWallpaperFile.exists()) lastWallpaperFile.delete();
            return tmp.renameTo(lastWallpaperFile);
        } catch (Throwable t) {
            if (tmp.exists()) tmp.delete();
            return false;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private Bitmap decodeFile(File file) {
        if (file == null || !file.isFile() || file.length() < 4096) return null;
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;

            int sample = 1;
            while ((bounds.outWidth / sample) > targetWidth * 2 || (bounds.outHeight / sample) > targetHeight * 2) {
                sample *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            opts.inPreferredConfig = Bitmap.Config.RGB_565;
            opts.inMutable = true;
            Bitmap bmp = BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
            if (bmp == null) return null;
            if (bmp.isMutable()) {
                new Canvas(bmp).drawColor(DIM_SCRIM);
            }
            return bmp;
        } catch (Throwable t) {
            return null;
        }
    }
}
