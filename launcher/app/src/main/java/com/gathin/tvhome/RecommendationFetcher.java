package com.gathin.tvhome;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Fetches regional Top 10 Movies, Top 10 Series, Upcoming This Month titles,
 * and full title details + regional watch providers (Stream / Free / Rent / Buy)
 * using the open TMDB v3 API with automatic TV region detection.
 */
public final class RecommendationFetcher {

    private static final String TMDB_BASE = "https://api.themoviedb.org/3";
    private static final String IMG_POSTER = "https://image.tmdb.org/t/p/w342";
    private static final String IMG_BACKDROP = "https://image.tmdb.org/t/p/w1280";
    private static final String IMG_LOGO_TITLE = "https://image.tmdb.org/t/p/w500";
    private static final String IMG_LOGO = "https://image.tmdb.org/t/p/w92";
    private static final String DEFAULT_TMDB_KEY = "db55323b8d3e4154498498a75642b381";

    private static final long LIST_TTL_MS = 3 * 60 * 60 * 1000L;    // 3 hours
    private static final long DETAIL_TTL_MS = 12 * 60 * 60 * 1000L; // 12 hours

    public static final class MediaItem {
        public final int id;
        public final boolean isTv;
        public final String title;
        public final String posterPath;
        public final String backdropPath;
        public final String releaseDate; // yyyy-MM-dd
        public final double rating;
        public final int rank;           // 1..10 for Top 10, 0 for Upcoming
        public final boolean isUpcoming;

        MediaItem(int id, boolean isTv, String title, String posterPath, String backdropPath,
                  String releaseDate, double rating, int rank, boolean isUpcoming) {
            this.id = id;
            this.isTv = isTv;
            this.title = title;
            this.posterPath = posterPath;
            this.backdropPath = backdropPath;
            this.releaseDate = releaseDate;
            this.rating = rating;
            this.rank = rank;
            this.isUpcoming = isUpcoming;
        }

        public String posterUrl() {
            return posterPath != null && !posterPath.isEmpty() ? IMG_POSTER + posterPath : null;
        }

        public String backdropUrl() {
            return backdropPath != null && !backdropPath.isEmpty() ? IMG_BACKDROP + backdropPath : null;
        }
    }

    public static final class WatchProvider {
        public final int id;
        public final String name;
        public final String logoUrl;

        WatchProvider(int id, String name, String logoPath) {
            this.id = id;
            this.name = name;
            this.logoUrl = logoPath != null && !logoPath.isEmpty() ? IMG_LOGO + logoPath : null;
        }
    }

    public static final class MediaDetails {
        public final int id;
        public final boolean isTv;
        public final String title;
        public final String tagline;
        public final String overview;
        public final String posterUrl;
        public final String backdropUrl;
        public final String logoUrl;
        public final double rating;
        public final String genres;
        public final String metaLine;       // e.g. "2h 18m • UA" or "3 Seasons • TV-MA"
        public final String castLine;       // e.g. "Actor 1, Actor 2, Actor 3"
        public final boolean isUpcoming;
        public final String releaseLabel;   // e.g. "Released • 14 Nov 2026" or "Coming Soon • 19 Dec 2026"
        public final String regionName;
        public final List<WatchProvider> stream = new ArrayList<>();
        public final List<WatchProvider> free = new ArrayList<>();
        public final List<WatchProvider> rent = new ArrayList<>();
        public final List<WatchProvider> buy = new ArrayList<>();

        MediaDetails(int id, boolean isTv, String title, String tagline, String overview,
                     String posterUrl, String backdropUrl, String logoUrl, double rating, String genres,
                     String metaLine, String castLine, boolean isUpcoming, String releaseLabel,
                     String regionName) {
            this.id = id;
            this.isTv = isTv;
            this.title = title;
            this.tagline = tagline;
            this.overview = overview;
            this.posterUrl = posterUrl;
            this.backdropUrl = backdropUrl;
            this.logoUrl = logoUrl;
            this.rating = rating;
            this.genres = genres;
            this.metaLine = metaLine;
            this.castLine = castLine;
            this.isUpcoming = isUpcoming;
            this.releaseLabel = releaseLabel;
            this.regionName = regionName;
        }

        public boolean hasAnyProviders() {
            return !stream.isEmpty() || !free.isEmpty() || !rent.isEmpty() || !buy.isEmpty();
        }
    }

    public static final class HomeData {
        public final String regionCode;
        public final String regionName;
        public final List<MediaItem> newReleasesRow1;
        public final List<MediaItem> newReleasesRow2;
        public final List<MediaItem> newReleasesRow3;
        public final List<MediaItem> topMovies;
        public final List<MediaItem> topSeries;
        public final List<MediaItem> upcomingMovies;
        public final List<MediaItem> upcomingSeries;
        public final List<MediaItem> upcomingMore;
        final long fetchedAt;

        HomeData(String regionCode, String regionName,
                 List<MediaItem> newReleasesRow1, List<MediaItem> newReleasesRow2,
                 List<MediaItem> newReleasesRow3, List<MediaItem> topMovies,
                 List<MediaItem> topSeries, List<MediaItem> upcomingMovies,
                 List<MediaItem> upcomingSeries, List<MediaItem> upcomingMore) {
            this.regionCode = regionCode;
            this.regionName = regionName;
            this.newReleasesRow1 = newReleasesRow1;
            this.newReleasesRow2 = newReleasesRow2;
            this.newReleasesRow3 = newReleasesRow3;
            this.topMovies = topMovies;
            this.topSeries = topSeries;
            this.upcomingMovies = upcomingMovies;
            this.upcomingSeries = upcomingSeries;
            this.upcomingMore = upcomingMore;
            this.fetchedAt = System.currentTimeMillis();
        }

        public boolean isEmpty() {
            return newReleasesRow1.isEmpty() && topMovies.isEmpty() && topSeries.isEmpty()
                    && upcomingMovies.isEmpty() && upcomingSeries.isEmpty() && upcomingMore.isEmpty();
        }
    }

    public interface HomeCallback {
        void onLoaded(HomeData data);
    }

    public interface DetailsCallback {
        void onLoaded(MediaDetails details);
        void onError();
    }

    public interface ImageCallback {
        void onBitmap(Bitmap bmp);
    }

    private final Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService netPool = Executors.newFixedThreadPool(4);
    private final ExecutorService imgPool = Executors.newFixedThreadPool(3);

    // Bounded 10 MB bitmap cache for posters, backdrops, and provider icons (1 GB TV safe)
    private final LruCache<String, Bitmap> imageCache = new LruCache<String, Bitmap>(10 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value.getByteCount();
        }
    };

    private final Map<String, MediaDetails> detailCache = new HashMap<>();
    private final Map<String, Long> detailTimes = new HashMap<>();
    private HomeData cachedHome;
    private boolean fetchingHome;

    public RecommendationFetcher(Context ctx) {
        this.ctx = ctx.getApplicationContext();
    }

    public void trimMemory() {
        imageCache.evictAll();
    }

    public void fetchHome(HomeCallback callback) {
        if (cachedHome != null && (System.currentTimeMillis() - cachedHome.fetchedAt) < LIST_TTL_MS) {
            main.post(() -> callback.onLoaded(cachedHome));
            return;
        }
        if (fetchingHome) return;
        fetchingHome = true;

        netPool.execute(() -> {
            try {
                String region = detectRegion();
                String regionName = new Locale("", region).getDisplayCountry(Locale.ENGLISH);
                if (regionName.isEmpty()) regionName = region;
                String langs = regionalLanguages(region);

                SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
                Calendar cal = Calendar.getInstance();
                String today = fmt.format(cal.getTime());

                Calendar threeMonthsCal = Calendar.getInstance();
                threeMonthsCal.add(Calendar.MONTH, -3);
                String threeMonthsAgo = fmt.format(threeMonthsCal.getTime());

                cal.add(Calendar.DAY_OF_YEAR, 1);
                String tomorrow = fmt.format(cal.getTime());

                // Upcoming window: rest of this month, or at least +25 days so end-of-month isn't empty
                Calendar endMonth = Calendar.getInstance();
                endMonth.set(Calendar.DAY_OF_MONTH, endMonth.getActualMaximum(Calendar.DAY_OF_MONTH));
                Calendar minEnd = Calendar.getInstance();
                minEnd.add(Calendar.DAY_OF_YEAR, 25);
                if (endMonth.before(minEnd)) endMonth = minEnd;
                String endDate = fmt.format(endMonth.getTime());

                Future<List<List<MediaItem>>> fNewRel = netPool.submit(() -> fetchNewReleases3Rows(region, langs, threeMonthsAgo, today));
                Future<List<MediaItem>> fMovies = netPool.submit(() -> fetchTopMovies(region, langs, today));
                Future<List<MediaItem>> fSeries = netPool.submit(() -> fetchTopSeries(region, langs, today));
                Future<List<MediaItem>> fUpMovies = netPool.submit(() -> fetchUpcomingMovies(region, langs, tomorrow, endDate));
                Future<List<MediaItem>> fUpSeries = netPool.submit(() -> fetchUpcomingSeries(region, langs, tomorrow, endDate));

                List<List<MediaItem>> newRel = fNewRel.get();
                List<MediaItem> movies = fMovies.get();
                List<MediaItem> series = fSeries.get();
                List<MediaItem> upMovies = fUpMovies.get();
                List<MediaItem> upSeries = fUpSeries.get();

                List<MediaItem> upMore = new ArrayList<>();
                Set<String> seenUp = new HashSet<>();
                for (MediaItem m : upMovies) seenUp.add("m_" + m.id);
                for (MediaItem s : upSeries) seenUp.add("t_" + s.id);
                if (upMovies.size() > 15) {
                    upMore.addAll(upMovies.subList(15, upMovies.size()));
                    upMovies = new ArrayList<>(upMovies.subList(0, 15));
                }
                if (upSeries.size() > 15) {
                    upMore.addAll(upSeries.subList(15, upSeries.size()));
                    upSeries = new ArrayList<>(upSeries.subList(0, 15));
                }

                HomeData data = new HomeData(region, regionName,
                        newRel.get(0), newRel.get(1), newRel.get(2),
                        movies, series, upMovies, upSeries, upMore);
                if (!data.isEmpty()) {
                    cachedHome = data;
                    main.post(() -> callback.onLoaded(data));
                }
            } catch (Throwable ignored) {
            } finally {
                fetchingHome = false;
            }
        });
    }

    public void fetchDetails(MediaItem item, String region, DetailsCallback callback) {
        String key = (item.isTv ? "tv_" : "mv_") + item.id + "_" + region;
        synchronized (detailCache) {
            MediaDetails cached = detailCache.get(key);
            Long ts = detailTimes.get(key);
            if (cached != null && ts != null && (System.currentTimeMillis() - ts) < DETAIL_TTL_MS) {
                main.post(() -> callback.onLoaded(cached));
                return;
            }
        }
        netPool.execute(() -> {
            try {
                String tmdbType = item.isTv ? "tv" : "movie";
                String append = item.isTv ? "watch/providers,content_ratings,credits,images" : "watch/providers,release_dates,credits,images";
                String json = tmdbGet(TMDB_BASE + "/" + tmdbType + "/" + item.id
                        + "?append_to_response=" + append
                        + "&include_image_language=en,hi,ta,te,ml,kn,null&region=" + region);
                if (json == null) {
                    main.post(callback::onError);
                    return;
                }
                JSONObject obj = new JSONObject(json);
                MediaDetails details = parseDetails(obj, item.isTv, region);
                synchronized (detailCache) {
                    detailCache.put(key, details);
                    detailTimes.put(key, System.currentTimeMillis());
                }
                main.post(() -> callback.onLoaded(details));
            } catch (Throwable t) {
                main.post(callback::onError);
            }
        });
    }

    public void loadBitmap(String url, ImageCallback cb) {
        if (url == null || url.isEmpty()) {
            cb.onBitmap(null);
            return;
        }
        Bitmap cached = imageCache.get(url);
        if (cached != null && !cached.isRecycled()) {
            cb.onBitmap(cached);
            return;
        }
        imgPool.execute(() -> {
            Bitmap bmp = downloadBitmap(url);
            if (bmp != null) imageCache.put(url, bmp);
            main.post(() -> cb.onBitmap(bmp));
        });
    }

    /**
     * Fetches regional titles released in the last 3 months in the TV's region,
     * prioritizing popular/famous hits and sorting strictly latest -> oldest (left to right):
     * Row 1: Regional & Popular Movies (origin_country, regional languages, now_playing)
     * Row 2: Regional Series (origin_country, regional languages)
     * Row 3: Popular Regional & English OTT/Theatrical Releases in this region
     */
    private List<List<MediaItem>> fetchNewReleases3Rows(String region, String langs, String fromDate, String today) {
        String langParam = langs.isEmpty() ? "" : "&with_original_language=" + langs;
        String langPlusEn = langs.isEmpty() ? "en" : langs + "|en";

        // Row 1: Fetch popular regional + now_playing + latest so famous titles (e.g. Ramayana) are never crowded out by 0-vote indies
        List<MediaItem> mvList = new ArrayList<>();
        Set<Integer> seenMv = new HashSet<>();
        addFilteredByDate(mvList, seenMv, parseList(tmdbGet(TMDB_BASE + "/discover/movie?region=" + region
                + "&with_origin_country=" + region
                + "&primary_release_date.gte=" + fromDate + "&primary_release_date.lte=" + today
                + "&sort_by=popularity.desc&include_adult=false&page=1"), false, false, today), fromDate, today);
        if (!langParam.isEmpty()) {
            addFilteredByDate(mvList, seenMv, parseList(tmdbGet(TMDB_BASE + "/discover/movie?region=" + region
                    + langParam + "&primary_release_date.gte=" + fromDate + "&primary_release_date.lte=" + today
                    + "&sort_by=popularity.desc&include_adult=false&page=1"), false, false, today), fromDate, today);
        }
        addFilteredByDate(mvList, seenMv, parseList(tmdbGet(TMDB_BASE + "/movie/now_playing?region=" + region + "&page=1"), false, false, today), fromDate, today);
        addFilteredByDate(mvList, seenMv, parseList(tmdbGet(TMDB_BASE + "/discover/movie?region=" + region
                + "&with_origin_country=" + region
                + "&primary_release_date.gte=" + fromDate + "&primary_release_date.lte=" + today
                + "&sort_by=primary_release_date.desc&vote_count.gte=1&include_adult=false&page=1"), false, false, today), fromDate, today);
        mvList.sort((a, b) -> b.releaseDate.compareTo(a.releaseDate));

        // Row 2: Popular regional series + latest regional series
        List<MediaItem> tvList = new ArrayList<>();
        Set<Integer> seenTv = new HashSet<>();
        addFilteredByDate(tvList, seenTv, parseList(tmdbGet(TMDB_BASE + "/discover/tv?watch_region=" + region
                + "&with_origin_country=" + region
                + "&first_air_date.gte=" + fromDate + "&first_air_date.lte=" + today
                + "&sort_by=popularity.desc&include_adult=false&page=1"), true, false, today), fromDate, today);
        if (!langParam.isEmpty()) {
            addFilteredByDate(tvList, seenTv, parseList(tmdbGet(TMDB_BASE + "/discover/tv?watch_region=" + region
                    + langParam + "&first_air_date.gte=" + fromDate + "&first_air_date.lte=" + today
                    + "&sort_by=popularity.desc&include_adult=false&page=1"), true, false, today), fromDate, today);
        }
        addFilteredByDate(tvList, seenTv, parseList(tmdbGet(TMDB_BASE + "/discover/tv?watch_region=" + region
                + "&with_origin_country=" + region
                + "&first_air_date.gte=" + fromDate + "&first_air_date.lte=" + today
                + "&sort_by=first_air_date.desc&include_adult=false&page=1"), true, false, today), fromDate, today);
        tvList.sort((a, b) -> b.releaseDate.compareTo(a.releaseDate));

        // Row 3: Popular Regional & English OTT / Theatrical Releases in this region
        List<MediaItem> regOttList = new ArrayList<>();
        Set<String> seenOtt = new HashSet<>();
        for (MediaItem m : parseList(tmdbGet(TMDB_BASE + "/discover/movie?watch_region=" + region
                + "&with_watch_monetization_types=flatrate|free|ads|rent|buy"
                + "&with_original_language=" + langPlusEn
                + "&primary_release_date.gte=" + fromDate + "&primary_release_date.lte=" + today
                + "&sort_by=popularity.desc&vote_count.gte=5&include_adult=false&page=1"), false, false, today)) {
            if (inDateRange(m.releaseDate, fromDate, today) && !seenMv.contains(m.id) && seenOtt.add("m_" + m.id)) {
                regOttList.add(m);
            }
        }
        for (MediaItem t : parseList(tmdbGet(TMDB_BASE + "/discover/tv?watch_region=" + region
                + "&with_watch_monetization_types=flatrate|free|ads"
                + "&with_original_language=" + langPlusEn
                + "&first_air_date.gte=" + fromDate + "&first_air_date.lte=" + today
                + "&sort_by=popularity.desc&vote_count.gte=3&include_adult=false&page=1"), true, false, today)) {
            if (inDateRange(t.releaseDate, fromDate, today) && !seenTv.contains(t.id) && seenOtt.add("t_" + t.id)) {
                regOttList.add(t);
            }
        }
        if (regOttList.size() < 20) {
            for (int i = 30; i < mvList.size() && regOttList.size() < 30; i++) {
                MediaItem m = mvList.get(i);
                if (seenOtt.add("m_" + m.id)) regOttList.add(m);
            }
            for (int i = 30; i < tvList.size() && regOttList.size() < 30; i++) {
                MediaItem t = tvList.get(i);
                if (seenOtt.add("t_" + t.id)) regOttList.add(t);
            }
        }
        regOttList.sort((a, b) -> b.releaseDate.compareTo(a.releaseDate));

        List<List<MediaItem>> rows = new ArrayList<>(3);
        rows.add(mvList.size() > 35 ? mvList.subList(0, 35) : mvList);
        rows.add(tvList.size() > 35 ? tvList.subList(0, 35) : tvList);
        rows.add(regOttList.size() > 35 ? regOttList.subList(0, 35) : regOttList);
        return rows;
    }

    private static void addFilteredByDate(List<MediaItem> out, Set<Integer> seen,
                                          List<MediaItem> src, String fromDate, String toDate) {
        for (MediaItem m : src) {
            if (inDateRange(m.releaseDate, fromDate, toDate) && seen.add(m.id)) {
                out.add(m);
            }
        }
    }

    private static boolean inDateRange(String d, String fromDate, String toDate) {
        return d != null && d.length() >= 10 && d.compareTo(fromDate) >= 0 && d.compareTo(toDate) <= 0;
    }

    private List<MediaItem> fetchTopMovies(String region, String langs, String today) {
        List<MediaItem> regional = new ArrayList<>();
        if (!langs.isEmpty()) {
            regional = parseList(tmdbGet(TMDB_BASE + "/discover/movie?watch_region=" + region
                    + "&region=" + region + "&with_original_language=" + langs
                    + "&primary_release_date.lte=" + today
                    + "&sort_by=popularity.desc&include_adult=false&page=1"), false, false, today);
        }
        List<MediaItem> nowPlaying = parseList(tmdbGet(TMDB_BASE + "/movie/now_playing?region=" + region + "&page=1"),
                false, false, today);
        if (nowPlaying.isEmpty()) {
            nowPlaying = parseList(tmdbGet(TMDB_BASE + "/discover/movie?watch_region=" + region
                    + "&primary_release_date.lte=" + today
                    + "&sort_by=popularity.desc&include_adult=false&page=1"), false, false, today);
        }
        return interleaveAndRank(regional, nowPlaying, 10);
    }

    private List<MediaItem> fetchTopSeries(String region, String langs, String today) {
        List<MediaItem> regional = new ArrayList<>();
        if (!langs.isEmpty()) {
            regional = parseList(tmdbGet(TMDB_BASE + "/discover/tv?watch_region=" + region
                    + "&with_original_language=" + langs
                    + "&first_air_date.lte=" + today
                    + "&sort_by=popularity.desc&include_adult=false&page=1"), true, false, today);
        }
        List<MediaItem> global = parseList(tmdbGet(TMDB_BASE + "/discover/tv?watch_region=" + region
                + "&first_air_date.lte=" + today
                + "&sort_by=popularity.desc&include_adult=false&page=1"), true, false, today);
        if (global.isEmpty()) {
            global = parseList(tmdbGet(TMDB_BASE + "/trending/tv/week?region=" + region), true, false, today);
        }
        return interleaveAndRank(regional, global, 10);
    }

    private List<MediaItem> fetchUpcomingMovies(String region, String langs, String fromDate, String toDate) {
        List<MediaItem> regional = new ArrayList<>();
        if (!langs.isEmpty()) {
            regional = parseList(tmdbGet(TMDB_BASE + "/discover/movie?region=" + region
                    + "&with_original_language=" + langs
                    + "&primary_release_date.gte=" + fromDate + "&primary_release_date.lte=" + toDate
                    + "&sort_by=popularity.desc&include_adult=false&page=1"), false, true, fromDate);
        }
        List<MediaItem> p1 = parseList(tmdbGet(TMDB_BASE + "/discover/movie?region=" + region
                + "&primary_release_date.gte=" + fromDate + "&primary_release_date.lte=" + toDate
                + "&sort_by=popularity.desc&include_adult=false&page=1"), false, true, fromDate);
        List<MediaItem> p2 = parseList(tmdbGet(TMDB_BASE + "/discover/movie?region=" + region
                + "&primary_release_date.gte=" + fromDate + "&primary_release_date.lte=" + toDate
                + "&sort_by=popularity.desc&include_adult=false&page=2"), false, true, fromDate);
        List<MediaItem> upEndpoint = parseList(tmdbGet(TMDB_BASE + "/movie/upcoming?region=" + region + "&page=1"),
                false, true, fromDate);

        List<MediaItem> out = new ArrayList<>();
        Set<Integer> seen = new HashSet<>();
        for (MediaItem m : regional) {
            if (seen.add(m.id)) out.add(m);
        }
        for (MediaItem m : p1) {
            if (seen.add(m.id)) out.add(m);
        }
        for (MediaItem m : p2) {
            if (seen.add(m.id)) out.add(m);
        }
        for (MediaItem m : upEndpoint) {
            if (m.releaseDate != null && m.releaseDate.compareTo(fromDate) >= 0
                    && m.releaseDate.compareTo(toDate) <= 0 && seen.add(m.id)) {
                out.add(m);
            }
        }
        return out.size() > 30 ? out.subList(0, 30) : out;
    }

    private List<MediaItem> fetchUpcomingSeries(String region, String langs, String fromDate, String toDate) {
        List<MediaItem> regional = new ArrayList<>();
        if (!langs.isEmpty()) {
            regional = parseList(tmdbGet(TMDB_BASE + "/discover/tv?watch_region=" + region
                    + "&with_original_language=" + langs
                    + "&first_air_date.gte=" + fromDate + "&first_air_date.lte=" + toDate
                    + "&sort_by=popularity.desc&include_adult=false&page=1"), true, true, fromDate);
        }
        List<MediaItem> p1 = parseList(tmdbGet(TMDB_BASE + "/discover/tv?watch_region=" + region
                + "&first_air_date.gte=" + fromDate + "&first_air_date.lte=" + toDate
                + "&sort_by=popularity.desc&include_adult=false&page=1"), true, true, fromDate);
        List<MediaItem> p2 = parseList(tmdbGet(TMDB_BASE + "/discover/tv?watch_region=" + region
                + "&first_air_date.gte=" + fromDate + "&first_air_date.lte=" + toDate
                + "&sort_by=popularity.desc&include_adult=false&page=2"), true, true, fromDate);

        List<MediaItem> out = new ArrayList<>();
        Set<Integer> seen = new HashSet<>();
        for (MediaItem m : regional) {
            if (seen.add(m.id)) out.add(m);
        }
        for (MediaItem m : p1) {
            if (seen.add(m.id)) out.add(m);
        }
        for (MediaItem m : p2) {
            if (seen.add(m.id)) out.add(m);
        }
        return out.size() > 30 ? out.subList(0, 30) : out;
    }

    private List<MediaItem> interleaveAndRank(List<MediaItem> regional, List<MediaItem> primary, int limit) {
        List<MediaItem> merged = new ArrayList<>();
        Set<Integer> seen = new HashSet<>();
        int r = 0, p = 0;
        while (merged.size() < limit && (r < regional.size() || p < primary.size())) {
            if (r < regional.size()) {
                MediaItem m = regional.get(r++);
                if (seen.add(m.id)) merged.add(withRank(m, merged.size() + 1));
            }
            if (merged.size() < limit && p < primary.size()) {
                MediaItem m = primary.get(p++);
                if (seen.add(m.id)) merged.add(withRank(m, merged.size() + 1));
            }
            if (merged.size() < limit && p < primary.size()) {
                MediaItem m = primary.get(p++);
                if (seen.add(m.id)) merged.add(withRank(m, merged.size() + 1));
            }
        }
        return merged;
    }

    private static MediaItem withRank(MediaItem m, int rank) {
        return new MediaItem(m.id, m.isTv, m.title, m.posterPath, m.backdropPath,
                m.releaseDate, m.rating, rank, m.isUpcoming);
    }

    private List<MediaItem> parseList(String json, boolean isTv, boolean upcomingOnly, String refDate) {
        List<MediaItem> list = new ArrayList<>();
        if (json == null) return list;
        try {
            JSONObject root = new JSONObject(json);
            JSONArray arr = root.optJSONArray("results");
            if (arr == null) return list;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                int id = o.optInt("id", 0);
                String title = o.optString(isTv ? "name" : "title", "");
                String poster = o.optString("poster_path", "");
                String backdrop = o.optString("backdrop_path", "");
                String date = o.optString(isTv ? "first_air_date" : "release_date", "");
                double rating = o.optDouble("vote_average", 0.0);
                if (id == 0 || title.isEmpty() || poster.isEmpty() || "null".equals(poster)) continue;
                boolean isUp = upcomingOnly || (!date.isEmpty() && date.compareTo(refDate) > 0);
                list.add(new MediaItem(id, isTv, title, poster,
                        "null".equals(backdrop) ? "" : backdrop, date, rating, 0, isUp));
            }
        } catch (Throwable ignored) {}
        return list;
    }

    private MediaDetails parseDetails(JSONObject obj, boolean isTv, String region) {
        int id = obj.optInt("id");
        String title = obj.optString(isTv ? "name" : "title", "");
        String tagline = obj.optString("tagline", "");
        if ("null".equals(tagline)) tagline = "";
        String overview = obj.optString("overview", "");
        if ("null".equals(overview)) overview = "";
        String poster = obj.optString("poster_path", "");
        String backdrop = obj.optString("backdrop_path", "");
        double rating = obj.optDouble("vote_average", 0.0);

        // Genres
        StringBuilder genresSb = new StringBuilder();
        JSONArray genresArr = obj.optJSONArray("genres");
        if (genresArr != null) {
            for (int i = 0; i < Math.min(3, genresArr.length()); i++) {
                JSONObject gObj = genresArr.optJSONObject(i);
                String g = gObj != null ? gObj.optString("name", "") : "";
                if (!g.isEmpty()) {
                    if (genresSb.length() > 0) genresSb.append(" · ");
                    genresSb.append(g);
                }
            }
        }

        // Runtime / Seasons + Regional Certification
        List<String> metaParts = new ArrayList<>();
        if (isTv) {
            int seasons = obj.optInt("number_of_seasons", 0);
            if (seasons > 0) metaParts.add(seasons + (seasons == 1 ? " Season" : " Seasons"));
            JSONArray runtimes = obj.optJSONArray("episode_run_time");
            if (runtimes != null && runtimes.length() > 0 && runtimes.optInt(0) > 0) {
                metaParts.add(runtimes.optInt(0) + "m/ep");
            }
            String cert = extractTvCert(obj.optJSONObject("content_ratings"), region);
            if (!cert.isEmpty()) metaParts.add(cert);
        } else {
            int runtime = obj.optInt("runtime", 0);
            if (runtime > 0) {
                int h = runtime / 60, m = runtime % 60;
                metaParts.add(h > 0 ? (h + "h " + m + "m") : (m + "m"));
            }
            String cert = extractMovieCert(obj.optJSONObject("release_dates"), region);
            if (!cert.isEmpty()) metaParts.add(cert);
        }
        StringBuilder metaSb = new StringBuilder();
        for (String p : metaParts) {
            if (metaSb.length() > 0) metaSb.append("  •  ");
            metaSb.append(p);
        }

        // Cast
        StringBuilder castSb = new StringBuilder();
        JSONObject credits = obj.optJSONObject("credits");
        if (credits != null) {
            JSONArray cast = credits.optJSONArray("cast");
            if (cast != null) {
                for (int i = 0; i < Math.min(4, cast.length()); i++) {
                    JSONObject cObj = cast.optJSONObject(i);
                    String name = cObj != null ? cObj.optString("name", "") : "";
                    if (!name.isEmpty()) {
                        if (castSb.length() > 0) castSb.append(", ");
                        castSb.append(name);
                    }
                }
            }
        }

        // Regional release date & status (inspired by NextCue's calculateReleaseStatus)
        String rawDate = obj.optString(isTv ? "first_air_date" : "release_date", "");
        if (!isTv) {
            String regionalDate = extractRegionalMovieDate(obj.optJSONObject("release_dates"), region);
            if (!regionalDate.isEmpty()) rawDate = regionalDate;
        }
        if ("null".equals(rawDate)) rawDate = "";

        String status = obj.optString("status", "");
        String today = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
        boolean isUnreleasedStatus = "Planned".equalsIgnoreCase(status)
                || "In Production".equalsIgnoreCase(status)
                || "Post Production".equalsIgnoreCase(status)
                || "Rumored".equalsIgnoreCase(status);
        boolean futureDate = !rawDate.isEmpty() && rawDate.compareTo(today) > 0;
        boolean isUpcoming = isUnreleasedStatus || futureDate || rawDate.isEmpty();

        String formattedDate = formatDisplayDate(rawDate);
        String releaseLabel;
        if (isUpcoming) {
            releaseLabel = formattedDate.isEmpty()
                    ? "Coming Soon"
                    : "Coming Soon  •  " + formattedDate;
        } else {
            releaseLabel = "Released  •  " + formattedDate;
        }

        String regionName = new Locale("", region).getDisplayCountry(Locale.ENGLISH);
        if (regionName.isEmpty()) regionName = region;

        String posterUrl = !poster.isEmpty() && !"null".equals(poster) ? IMG_POSTER + poster : null;
        String backdropUrl = !backdrop.isEmpty() && !"null".equals(backdrop) ? IMG_BACKDROP + backdrop : null;
        String logoUrl = extractBestLogo(obj.optJSONObject("images"));

        MediaDetails details = new MediaDetails(id, isTv, title, tagline, overview, posterUrl,
                backdropUrl, logoUrl, rating, genresSb.toString(), metaSb.toString(), castSb.toString(),
                isUpcoming, releaseLabel, regionName);

        // Regional Watch Providers
        JSONObject wp = obj.optJSONObject("watch/providers");
        if (wp != null) {
            JSONObject results = wp.optJSONObject("results");
            if (results != null) {
                JSONObject regObj = results.optJSONObject(region);
                if (regObj != null) {
                    parseProviders(regObj.optJSONArray("flatrate"), details.stream);
                    Set<Integer> freeIds = new HashSet<>();
                    parseProvidersDedup(regObj.optJSONArray("free"), details.free, freeIds);
                    parseProvidersDedup(regObj.optJSONArray("ads"), details.free, freeIds);
                    parseProviders(regObj.optJSONArray("rent"), details.rent);
                    parseProviders(regObj.optJSONArray("buy"), details.buy);
                }
            }
        }
        // Fallback for TV series: if regional watch/providers has no stream/free entries, show official networks
        if (isTv && details.stream.isEmpty() && details.free.isEmpty()) {
            JSONArray networks = obj.optJSONArray("networks");
            if (networks != null) {
                Set<Integer> netSeen = new HashSet<>();
                for (int i = 0; i < networks.length(); i++) {
                    JSONObject n = networks.optJSONObject(i);
                    if (n == null) continue;
                    int nid = n.optInt("id", 0);
                    String name = n.optString("name", "");
                    String logo = n.optString("logo_path", "");
                    if (nid != 0 && !name.isEmpty() && netSeen.add(nid)) {
                        details.stream.add(new WatchProvider(nid, name, "null".equals(logo) ? "" : logo));
                    }
                }
            }
        }
        return details;
    }

    private static String extractBestLogo(JSONObject images) {
        if (images == null) return null;
        JSONArray logos = images.optJSONArray("logos");
        if (logos == null || logos.length() == 0) return null;
        String bestEn = null;
        double bestEnScore = -1;
        String bestAny = null;
        double bestAnyScore = -1;
        for (int i = 0; i < logos.length(); i++) {
            JSONObject l = logos.optJSONObject(i);
            if (l == null) continue;
            String path = l.optString("file_path", "");
            if (path.isEmpty() || "null".equals(path) || path.endsWith(".svg")) continue;
            String lang = l.optString("iso_639_1", "");
            double score = l.optDouble("vote_average", 0) * 100 + l.optInt("width", 0) / 100.0;
            if ("en".equalsIgnoreCase(lang) && score > bestEnScore) {
                bestEnScore = score;
                bestEn = path;
            }
            if (score > bestAnyScore) {
                bestAnyScore = score;
                bestAny = path;
            }
        }
        String chosen = bestEn != null ? bestEn : bestAny;
        return chosen != null ? IMG_LOGO_TITLE + chosen : null;
    }

    private static void parseProviders(JSONArray arr, List<WatchProvider> out) {
        parseProvidersDedup(arr, out, new HashSet<>());
    }

    private static void parseProvidersDedup(JSONArray arr, List<WatchProvider> out, Set<Integer> seen) {
        if (arr == null) return;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject p = arr.optJSONObject(i);
            if (p == null) continue;
            int pid = p.optInt("provider_id", 0);
            String name = p.optString("provider_name", "");
            String logo = p.optString("logo_path", "");
            if (pid != 0 && !name.isEmpty() && seen.add(pid)) {
                out.add(new WatchProvider(pid, name, "null".equals(logo) ? "" : logo));
            }
        }
    }

    private static String extractMovieCert(JSONObject releaseDates, String region) {
        if (releaseDates == null) return "";
        JSONArray results = releaseDates.optJSONArray("results");
        if (results == null) return "";
        for (int i = 0; i < results.length(); i++) {
            JSONObject r = results.optJSONObject(i);
            if (r != null && region.equalsIgnoreCase(r.optString("iso_3166_1"))) {
                JSONArray list = r.optJSONArray("release_dates");
                if (list != null) {
                    for (int j = 0; j < list.length(); j++) {
                        String cert = list.optJSONObject(j).optString("certification", "").trim();
                        if (!cert.isEmpty()) return cert;
                    }
                }
            }
        }
        return "";
    }

    private static String extractRegionalMovieDate(JSONObject releaseDates, String region) {
        if (releaseDates == null) return "";
        JSONArray results = releaseDates.optJSONArray("results");
        if (results == null) return "";
        String fallback = "";
        for (int i = 0; i < results.length(); i++) {
            JSONObject r = results.optJSONObject(i);
            if (r != null && region.equalsIgnoreCase(r.optString("iso_3166_1"))) {
                JSONArray list = r.optJSONArray("release_dates");
                if (list != null) {
                    for (int j = 0; j < list.length(); j++) {
                        JSONObject item = list.optJSONObject(j);
                        int type = item.optInt("type", 0);
                        String d = item.optString("release_date", "");
                        if (d.length() >= 10) d = d.substring(0, 10);
                        if (type == 3 && !d.isEmpty()) return d; // Theatrical
                        if (fallback.isEmpty() && !d.isEmpty()) fallback = d;
                    }
                }
            }
        }
        return fallback;
    }

    private static String extractTvCert(JSONObject ratings, String region) {
        if (ratings == null) return "";
        JSONArray results = ratings.optJSONArray("results");
        if (results == null) return "";
        for (int i = 0; i < results.length(); i++) {
            JSONObject r = results.optJSONObject(i);
            if (r != null && region.equalsIgnoreCase(r.optString("iso_3166_1"))) {
                String rating = r.optString("rating", "").trim();
                if (!rating.isEmpty()) return rating;
            }
        }
        return "";
    }

    static String formatDisplayDate(String yyyyMmDd) {
        if (yyyyMmDd == null || yyyyMmDd.length() < 10) return "";
        try {
            Date d = new SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(yyyyMmDd.substring(0, 10));
            return d != null ? new SimpleDateFormat("d MMM yyyy", Locale.ENGLISH).format(d) : yyyyMmDd;
        } catch (Throwable t) {
            return yyyyMmDd;
        }
    }

    static String formatShortDate(String yyyyMmDd) {
        if (yyyyMmDd == null || yyyyMmDd.length() < 10) return "Soon";
        try {
            Date d = new SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(yyyyMmDd.substring(0, 10));
            return d != null ? new SimpleDateFormat("d MMM", Locale.ENGLISH).format(d) : "Soon";
        } catch (Throwable t) {
            return "Soon";
        }
    }

    private String detectRegion() {
        SharedPreferences sp = ctx.getSharedPreferences("tvhome_weather", Context.MODE_PRIVATE);
        String saved = sp.getString("weather_country_code", "");
        if (saved != null && saved.length() == 2) return saved.toUpperCase(Locale.US);

        try {
            String geo = fetchRaw("https://ipwho.is/");
            if (geo != null) {
                JSONObject o = new JSONObject(geo);
                String cc = o.optString("country_code", "");
                if (cc.length() == 2) {
                    cc = cc.toUpperCase(Locale.US);
                    sp.edit().putString("weather_country_code", cc).apply();
                    return cc;
                }
            }
        } catch (Throwable ignored) {}

        String tz = TimeZone.getDefault().getID();
        if ("Asia/Kolkata".equals(tz) || "Asia/Calcutta".equals(tz)) return "IN";
        if (tz != null && tz.startsWith("Europe/London")) return "GB";
        if (tz != null && tz.startsWith("Asia/Tokyo")) return "JP";
        if (tz != null && tz.startsWith("Asia/Seoul")) return "KR";

        String country = Locale.getDefault().getCountry();
        return (country != null && country.length() == 2) ? country.toUpperCase(Locale.US) : "US";
    }

    private static String regionalLanguages(String region) {
        switch (region.toUpperCase(Locale.US)) {
            case "IN": return "hi|ta|te|ml|kn|mr|bn|pa|gu";
            case "JP": return "ja";
            case "KR": return "ko";
            case "FR": return "fr";
            case "DE": return "de";
            case "ES":
            case "MX":
            case "AR": return "es";
            case "IT": return "it";
            case "BR":
            case "PT": return "pt";
            default: return "";
        }
    }

    private String tmdbGet(String urlStr) {
        String sep = urlStr.contains("?") ? "&" : "?";
        return fetchRaw(urlStr + sep + "api_key=" + DEFAULT_TMDB_KEY);
    }

    private String fetchRaw(String urlStr) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(8000);
            conn.setRequestProperty("Accept", "application/json");
            if (conn.getResponseCode() != 200) return null;
            BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream()));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            br.close();
            return sb.toString();
        } catch (Throwable t) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private Bitmap downloadBitmap(String urlStr) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(8000);
            if (conn.getResponseCode() != 200) return null;
            InputStream is = conn.getInputStream();
            Bitmap bmp = BitmapFactory.decodeStream(is);
            is.close();
            return bmp;
        } catch (Throwable t) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }
}
