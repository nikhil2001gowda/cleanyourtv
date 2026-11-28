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
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Fetches curated 4K UHD wallpapers from Microsoft Bing Daily across regional markets when the TV
 * is online, rotating every 5 minutes. When offline, shows the last fetched wallpaper or invokes
 * onWallpaperFailed() so Home falls back to dynamic app-reactive ambient glow.
 */
final class OnlineWallpaperFetcher {

    interface Callback {
        void onWallpaperLoaded(Bitmap bitmap, Bitmap blurred);
        void onWallpaperFailed();
    }

    private static final String TAG = "OnlineWallpaper";
    static final long ROTATION_INTERVAL_MS = 5 * 60_000L;
    private static final int DIM_SCRIM = 0x40000000;
    private static final String[] BING_MARKETS = {
            "en-US", "en-IN", "en-GB", "ja-JP", "de-DE", "fr-FR", "en-CA", "en-AU"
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
        final Bitmap blurred = bitmap != null ? createBlurredBackdrop(bitmap) : null;
        mainHandler.post(() -> {
            if (destroyed) return;
            if (bitmap != null) {
                callback.onWallpaperLoaded(bitmap, blurred);
            } else {
                callback.onWallpaperFailed();
            }
        });
    }

    /** Fast downscaled 2-pass box blur (~160x90) for zero-lag tvOS frosted glass on any Android TV (API 26+). */
    static Bitmap createBlurredBackdrop(Bitmap src) {
        if (src == null || src.isRecycled()) return null;
        try {
            int bw = 160;
            int bh = Math.max(45, Math.round(bw * (src.getHeight() / (float) Math.max(1, src.getWidth()))));
            Bitmap small = Bitmap.createScaledBitmap(src, bw, bh, true);
            Bitmap out = small.copy(Bitmap.Config.ARGB_8888, true);
            if (small != src) small.recycle();
            int[] pix = new int[bw * bh];
            int[] tmp = new int[bw * bh];
            out.getPixels(pix, 0, bw, 0, 0, bw, bh);
            int r = 6;
            for (int pass = 0; pass < 2; pass++) {
                // Horizontal
                for (int y = 0; y < bh; y++) {
                    int row = y * bw;
                    for (int x = 0; x < bw; x++) {
                        int rs = 0, gs = 0, bs = 0, c = 0;
                        int x0 = Math.max(0, x - r), x1 = Math.min(bw - 1, x + r);
                        for (int k = x0; k <= x1; k++) {
                            int p = pix[row + k];
                            rs += (p >> 16) & 0xff;
                            gs += (p >> 8) & 0xff;
                            bs += p & 0xff;
                            c++;
                        }
                        tmp[row + x] = 0xff000000 | ((rs / c) << 16) | ((gs / c) << 8) | (bs / c);
                    }
                }
                // Vertical
                for (int x = 0; x < bw; x++) {
                    for (int y = 0; y < bh; y++) {
                        int rs = 0, gs = 0, bs = 0, c = 0;
                        int y0 = Math.max(0, y - r), y1 = Math.min(bh - 1, y + r);
                        for (int k = y0; k <= y1; k++) {
                            int p = tmp[k * bw + x];
                            rs += (p >> 16) & 0xff;
                            gs += (p >> 8) & 0xff;
                            bs += p & 0xff;
                            c++;
                        }
                        pix[y * bw + x] = 0xff000000 | ((rs / c) << 16) | ((gs / c) << 8) | (bs / c);
                    }
                }
            }
            out.setPixels(pix, 0, bw, 0, 0, bw, bh);
            return out;
        } catch (Throwable t) {
            return null;
        }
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
                refillPoolFromBing();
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

    private void refillPoolFromBing() {
        try {
            Set<String> unique = new LinkedHashSet<>();
            int start = random.nextInt(BING_MARKETS.length);
            for (int m = 0; m < 3; m++) {
                String mkt = BING_MARKETS[(start + m) % BING_MARKETS.length];
                String body = httpGetText("https://www.bing.com/HPImageArchive.aspx?format=js&idx=0&n=8&uhd=1&mkt=" + mkt);
                if (body == null) continue;
                JSONObject root = new JSONObject(body);
                JSONArray images = root.optJSONArray("images");
                if (images == null) continue;
                for (int i = 0; i < images.length(); i++) {
                    JSONObject im = images.optJSONObject(i);
                    if (im == null) continue;
                    String base = im.optString("urlbase");
                    if (!base.isEmpty()) unique.add("https://www.bing.com" + base + "_UHD.jpg");
                }
            }
            if (!unique.isEmpty()) {
                List<String> fresh = new ArrayList<>(unique);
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
