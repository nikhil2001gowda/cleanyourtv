package com.gathin.tvhome;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

/**
 * Full-width frosted recommendations shelf shown directly below the non-dock cards.
 * Displays regional Top 10 Movies, Top 10 Series, and Upcoming This Month titles.
 */
final class RecommendationsView {

    interface Listener {
        void onPosterFocused();
        void onNavigateUpFromTopRow();
        Bitmap getBlurredWallpaper();
    }

    private final Activity activity;
    private final RecommendationFetcher fetcher;
    private final Listener listener;
    private final float d;

    final LinearLayout root;
    private final TextView regionBadge;
    private final PosterAdapter moviesAdapter;
    private final PosterAdapter seriesAdapter;
    private final PosterAdapter upcomingAdapter;
    private final RecyclerView moviesRv;
    private final RecyclerView seriesRv;
    private final RecyclerView upcomingRv;
    private String regionCode = "IN";

    RecommendationsView(Activity activity, RecommendationFetcher fetcher, Listener listener) {
        this.activity = activity;
        this.fetcher = fetcher;
        this.listener = listener;
        this.d = activity.getResources().getDisplayMetrics().density;

        root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setClipChildren(false);
        root.setClipToPadding(false);
        LinearLayout.LayoutParams rootLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rootLp.topMargin = Math.round(18 * d);
        rootLp.bottomMargin = Math.round(24 * d);
        root.setLayoutParams(rootLp);

        GradientDrawable panelBg = new GradientDrawable();
        panelBg.setColor(0x940B0F18);
        panelBg.setCornerRadius(22 * d);
        panelBg.setStroke(Math.max(1, Math.round(d)), 0x2EFFFFFF);
        root.setBackground(panelBg);
        int hp = Math.round(20 * d);
        int vp = Math.round(18 * d);
        root.setPadding(hp, vp, hp, vp);

        // Header bar
        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hLp.bottomMargin = Math.round(12 * d);

        TextView title = new TextView(activity);
        title.setText("Discover & Trending");
        title.setTextColor(Color.WHITE);
        title.setTextSize(17);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(title, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        regionBadge = new TextView(activity);
        regionBadge.setTextColor(0xE6FFFFFF);
        regionBadge.setTextSize(11.5f);
        regionBadge.setTypeface(Typeface.DEFAULT_BOLD);
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setCornerRadius(100 * d);
        badgeBg.setColor(0x26FFFFFF);
        badgeBg.setStroke(Math.max(1, Math.round(d)), 0x33FFFFFF);
        regionBadge.setBackground(badgeBg);
        regionBadge.setPadding(Math.round(12 * d), Math.round(4 * d), Math.round(12 * d), Math.round(4 * d));
        header.addView(regionBadge);
        root.addView(header, hLp);

        moviesAdapter = new PosterAdapter(true);
        seriesAdapter = new PosterAdapter(true);
        upcomingAdapter = new PosterAdapter(false);

        moviesRv = addRow("Top 10 Movies", moviesAdapter, true);
        seriesRv = addRow("Top 10 Series", seriesAdapter, false);
        upcomingRv = addRow("Upcoming This Month", upcomingAdapter, false);
    }

    private RecyclerView addRow(String sectionTitle, PosterAdapter adapter, boolean isTopRow) {
        TextView label = new TextView(activity);
        label.setText(sectionTitle);
        label.setTextColor(0xDDFFFFFF);
        label.setTextSize(13.5f);
        label.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams lblLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lblLp.topMargin = isTopRow ? 0 : Math.round(12 * d);
        lblLp.bottomMargin = Math.round(8 * d);
        root.addView(label, lblLp);

        RecyclerView rv = new RecyclerView(activity);
        rv.setLayoutManager(new LinearLayoutManager(activity, LinearLayoutManager.HORIZONTAL, false));
        rv.setAdapter(adapter);
        rv.setClipChildren(false);
        rv.setClipToPadding(false);
        rv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        rv.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        rv.setPadding(Math.round(4 * d), Math.round(6 * d), Math.round(4 * d), Math.round(6 * d));
        adapter.setOnUpFromRow(isTopRow ? () -> listener.onNavigateUpFromTopRow() : null);

        LinearLayout.LayoutParams rvLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rv.setLayoutParams(rvLp);
        root.addView(rv);
        return rv;
    }

    void bind(RecommendationFetcher.HomeData data) {
        if (data == null) return;
        this.regionCode = data.regionCode;
        regionBadge.setText(data.regionName);
        moviesAdapter.submit(data.topMovies);
        seriesAdapter.submit(data.topSeries);
        upcomingAdapter.submit(data.upcoming);
    }

    boolean focusFirstPoster() {
        if (moviesRv.getChildCount() > 0) {
            View first = moviesRv.getChildAt(0);
            if (first != null) return first.requestFocus();
        }
        return false;
    }

    private final class PosterAdapter extends RecyclerView.Adapter<PosterAdapter.Holder> {
        private final boolean showRank;
        private List<RecommendationFetcher.MediaItem> items = new ArrayList<>();
        private Runnable onUpFromRow;

        PosterAdapter(boolean showRank) {
            this.showRank = showRank;
        }

        void setOnUpFromRow(Runnable r) {
            this.onUpFromRow = r;
        }

        void submit(List<RecommendationFetcher.MediaItem> list) {
            this.items = list != null ? list : new ArrayList<>();
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            int w = Math.round(112 * d);
            int h = Math.round(168 * d);

            LinearLayout container = new LinearLayout(activity);
            container.setOrientation(LinearLayout.VERTICAL);
            container.setFocusable(true);
            container.setFocusableInTouchMode(true);
            container.setClipChildren(false);
            container.setClipToPadding(false);
            RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMarginEnd(Math.round(14 * d));
            container.setLayoutParams(lp);

            FrameLayout posterBox = new FrameLayout(activity);
            posterBox.setClipChildren(true);
            posterBox.setClipToOutline(true);
            float rad = 12 * d;
            posterBox.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), rad);
                }
            });
            GradientDrawable boxBg = new GradientDrawable();
            boxBg.setCornerRadius(rad);
            boxBg.setColor(0xFF181E2C);
            boxBg.setStroke(Math.max(1, Math.round(d)), 0x2EFFFFFF);
            posterBox.setBackground(boxBg);

            ImageView img = new ImageView(activity);
            img.setScaleType(ImageView.ScaleType.CENTER_CROP);
            posterBox.addView(img, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            // Top-left badge (Rank #1..#10 or Release Date)
            TextView topLeftBadge = new TextView(activity);
            topLeftBadge.setTextColor(Color.WHITE);
            topLeftBadge.setTextSize(10.5f);
            topLeftBadge.setTypeface(Typeface.DEFAULT_BOLD);
            GradientDrawable tlBg = new GradientDrawable();
            tlBg.setCornerRadius(8 * d);
            tlBg.setColor(0xCC0B0F18);
            topLeftBadge.setBackground(tlBg);
            topLeftBadge.setPadding(Math.round(6 * d), Math.round(2 * d), Math.round(6 * d), Math.round(2 * d));
            FrameLayout.LayoutParams tlLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
            tlLp.setMargins(Math.round(6 * d), Math.round(6 * d), 0, 0);
            posterBox.addView(topLeftBadge, tlLp);

            // Top-right badge (Rating)
            TextView topRightBadge = new TextView(activity);
            topRightBadge.setTextColor(0xFFFFE082);
            topRightBadge.setTextSize(10f);
            topRightBadge.setTypeface(Typeface.DEFAULT_BOLD);
            GradientDrawable trBg = new GradientDrawable();
            trBg.setCornerRadius(8 * d);
            trBg.setColor(0xCC0B0F18);
            topRightBadge.setBackground(trBg);
            topRightBadge.setPadding(Math.round(5 * d), Math.round(2 * d), Math.round(5 * d), Math.round(2 * d));
            FrameLayout.LayoutParams trLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
            trLp.setMargins(0, Math.round(6 * d), Math.round(6 * d), 0);
            posterBox.addView(topRightBadge, trLp);

            // Focus ring overlay
            View focusRing = new View(activity);
            GradientDrawable ringBg = new GradientDrawable();
            ringBg.setCornerRadius(rad);
            ringBg.setColor(Color.TRANSPARENT);
            ringBg.setStroke(Math.round(2.5f * d), Color.WHITE);
            focusRing.setBackground(ringBg);
            focusRing.setAlpha(0f);
            posterBox.addView(focusRing, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            container.addView(posterBox, new LinearLayout.LayoutParams(w, h));

            TextView titleTv = new TextView(activity);
            titleTv.setTextColor(0xD9FFFFFF);
            titleTv.setTextSize(11.5f);
            titleTv.setMaxLines(1);
            titleTv.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            titleLp.topMargin = Math.round(6 * d);
            container.addView(titleTv, titleLp);

            return new Holder(container, img, topLeftBadge, topRightBadge, focusRing, titleTv);
        }

        @Override
        public void onBindViewHolder(@NonNull Holder h, int position) {
            RecommendationFetcher.MediaItem item = items.get(position);
            h.titleTv.setText(item.title);
            h.img.setImageDrawable(null);
            h.img.setTag(item.posterUrl());
            fetcher.loadBitmap(item.posterUrl(), bmp -> {
                if (bmp != null && item.posterUrl() != null && item.posterUrl().equals(h.img.getTag())) {
                    h.img.setImageBitmap(bmp);
                }
            });

            if (showRank && item.rank > 0) {
                h.topLeftBadge.setText("#" + item.rank);
                h.topLeftBadge.setVisibility(View.VISIBLE);
            } else {
                h.topLeftBadge.setText(RecommendationFetcher.formatShortDate(item.releaseDate));
                h.topLeftBadge.setVisibility(View.VISIBLE);
            }

            if (item.rating > 0) {
                h.topRightBadge.setText(String.format(java.util.Locale.US, "★ %.1f", item.rating));
                h.topRightBadge.setVisibility(View.VISIBLE);
            } else {
                h.topRightBadge.setVisibility(View.GONE);
            }

            h.itemView.setOnFocusChangeListener((v, hasFocus) -> {
                if (hasFocus) listener.onPosterFocused();
                h.focusRing.animate().alpha(hasFocus ? 1f : 0f).setDuration(140).start();
                h.titleTv.setTextColor(hasFocus ? Color.WHITE : 0xB3FFFFFF);
                v.animate()
                        .scaleX(hasFocus ? 1.07f : 1f)
                        .scaleY(hasFocus ? 1.07f : 1f)
                        .translationZ(hasFocus ? 8f * d : 0f)
                        .setDuration(140)
                        .start();
            });

            h.itemView.setOnClickListener(v ->
                    MovieDetailsDialog.show(activity, fetcher, item, regionCode,
                            listener.getBlurredWallpaper(), v));

            if (onUpFromRow != null) {
                h.itemView.setOnKeyListener((v, keyCode, event) -> {
                    if (event.getAction() == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                        onUpFromRow.run();
                        return true;
                    }
                    return false;
                });
            } else {
                h.itemView.setOnKeyListener(null);
            }
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        final class Holder extends RecyclerView.ViewHolder {
            final ImageView img;
            final TextView topLeftBadge;
            final TextView topRightBadge;
            final View focusRing;
            final TextView titleTv;

            Holder(View itemView, ImageView img, TextView tl, TextView tr, View ring, TextView title) {
                super(itemView);
                this.img = img;
                this.topLeftBadge = tl;
                this.topRightBadge = tr;
                this.focusRing = ring;
                this.titleTv = title;
            }
        }
    }
}
