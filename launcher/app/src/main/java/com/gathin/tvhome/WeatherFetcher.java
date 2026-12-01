package com.gathin.tvhome;

import android.content.Context;
import android.content.SharedPreferences;
import android.location.Location;
import android.location.LocationManager;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Lightweight, zero-dependency weather and location manager.
 * Detects user's precise location (via LocationManager or IP geolocation fallback)
 * and retrieves current weather via free Open-Meteo API.
 */
public final class WeatherFetcher {
    private static final String PREFS = "weather_prefs";
    private static final String KEY_TEMP = "temp";
    private static final String KEY_COND = "cond";
    private static final String KEY_ICON = "icon";
    private static final String KEY_LOC = "loc";
    private static final String KEY_TIME = "time";
    private static final long CACHE_TTL_MS = 20 * 60_000L; // 20 minutes

    public interface WeatherCallback {
        void onWeatherUpdated(String temp, String condition, String icon, String location);
    }

    private final Context context;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    public WeatherFetcher(Context context) {
        this.context = context.getApplicationContext();
    }

    @SuppressWarnings("MissingPermission")
    public void updateWeather(WeatherCallback callback) {
        SharedPreferences sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String cachedTemp = sp.getString(KEY_TEMP, null);
        String cachedCond = sp.getString(KEY_COND, null);
        String cachedIcon = sp.getString(KEY_ICON, null);
        String cachedLoc = sp.getString(KEY_LOC, null);
        long lastTime = sp.getLong(KEY_TIME, 0);

        if (cachedTemp != null && callback != null) {
            callback.onWeatherUpdated(cachedTemp, cachedCond, cachedIcon, cachedLoc);
        }

        if (System.currentTimeMillis() - lastTime < CACHE_TTL_MS && cachedTemp != null) {
            return;
        }

        executor.execute(() -> {
            try {
                double lat = 0;
                double lon = 0;
                String city = null;

                // 1. Try system LocationManager first
                try {
                    LocationManager lm = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
                    if (lm != null && (context.checkCallingOrSelfPermission("android.permission.ACCESS_FINE_LOCATION") == android.content.pm.PackageManager.PERMISSION_GRANTED
                            || context.checkCallingOrSelfPermission("android.permission.ACCESS_COARSE_LOCATION") == android.content.pm.PackageManager.PERMISSION_GRANTED)) {
                        Location loc = lm.getLastKnownLocation(LocationManager.PASSIVE_PROVIDER);
                        if (loc == null) loc = lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER);
                        if (loc != null) {
                            lat = loc.getLatitude();
                            lon = loc.getLongitude();
                        }
                    }
                } catch (Throwable ignored) {}

                // 2. Fallback to precise HTTPS IP geolocation if coordinates unavailable
                String countryCode = sp.getString("weather_country_code", null);
                if (lat == 0 && lon == 0 || city == null || countryCode == null) {
                    try {
                        String geoJson = fetchUrl("https://ipwho.is/");
                        JSONObject obj = new JSONObject(geoJson);
                        if (obj.optBoolean("success", true)) {
                            lat = obj.optDouble("latitude", lat);
                            lon = obj.optDouble("longitude", lon);
                            city = obj.optString("city", city);
                            String cc = obj.optString("country_code", "");
                            if (cc.length() == 2) countryCode = cc.toUpperCase(Locale.US);
                        }
                    } catch (Throwable e) {
                        // secondary fallback
                        try {
                            String geoJson = fetchUrl("http://ip-api.com/json");
                            JSONObject obj = new JSONObject(geoJson);
                            if ("success".equalsIgnoreCase(obj.optString("status"))) {
                                lat = obj.optDouble("lat", lat);
                                lon = obj.optDouble("lon", lon);
                                city = obj.optString("city", city);
                                String cc = obj.optString("countryCode", "");
                                if (cc.length() == 2) countryCode = cc.toUpperCase(Locale.US);
                            }
                        } catch (Throwable ignored) {}
                    }
                }

                if (lat == 0 && lon == 0) return;
                if (city == null || city.isEmpty()) city = "Nearby";

                // 3. Fetch current weather from Open-Meteo
                String weatherUrl = "https://api.open-meteo.com/v1/forecast?latitude="
                        + lat + "&longitude=" + lon
                        + "&current=temperature_2m,weather_code,is_day&timezone=auto";
                String weatherJson = fetchUrl(weatherUrl);
                JSONObject wObj = new JSONObject(weatherJson);
                JSONObject cur = wObj.getJSONObject("current");

                double tempRaw = cur.getDouble("temperature_2m");
                int tempRounded = (int) Math.round(tempRaw);
                String tempStr = tempRounded + "°C";
                int code = cur.optInt("weather_code", 0);
                boolean isDay = cur.optInt("is_day", 1) == 1;

                String icon = getWeatherIcon(code, isDay);
                String condition = getWeatherCondition(code);
                String finalCity = city;

                sp.edit()
                        .putString(KEY_TEMP, tempStr)
                        .putString(KEY_COND, condition)
                        .putString(KEY_ICON, icon)
                        .putString(KEY_LOC, finalCity)
                        .putString("weather_country_code", countryCode != null ? countryCode : "")
                        .putLong(KEY_TIME, System.currentTimeMillis())
                        .apply();

                if (callback != null) {
                    mainHandler.post(() -> callback.onWeatherUpdated(tempStr, condition, icon, finalCity));
                }
            } catch (Throwable ignored) {
            }
        });
    }

    private static String fetchUrl(String urlStr) throws Exception {
        URL url = new URL(urlStr);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setConnectTimeout(6000);
        conn.setReadTimeout(6000);
        conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Android TV)");
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream()))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line);
            }
            return sb.toString();
        } finally {
            conn.disconnect();
        }
    }

    private static String getWeatherIcon(int code, boolean isDay) {
        switch (code) {
            case 0:
                return isDay ? "☀️" : "🌙";
            case 1:
            case 2:
                return isDay ? "🌤️" : "☁️";
            case 3:
                return "☁️";
            case 45:
            case 48:
                return "🌫️";
            case 51:
            case 53:
            case 55:
            case 80:
                return "🌦️";
            case 61:
            case 63:
            case 65:
            case 81:
            case 82:
                return "🌧️";
            case 71:
            case 73:
            case 75:
            case 85:
            case 86:
                return "🌨️";
            case 95:
            case 96:
            case 99:
                return "⛈️";
            default:
                return "⛅";
        }
    }

    private static String getWeatherCondition(int code) {
        switch (code) {
            case 0:
                return "Clear";
            case 1:
                return "Mainly Clear";
            case 2:
                return "Partly Cloudy";
            case 3:
                return "Overcast";
            case 45:
            case 48:
                return "Fog";
            case 51:
            case 53:
            case 55:
                return "Drizzle";
            case 61:
            case 63:
            case 65:
                return "Rain";
            case 71:
            case 73:
            case 75:
                return "Snow";
            case 80:
            case 81:
            case 82:
                return "Rain Showers";
            case 85:
            case 86:
                return "Snow Showers";
            case 95:
            case 96:
            case 99:
                return "Thunderstorm";
            default:
                return "Fair";
        }
    }
}
