package com.gathin.tvhome;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Rect;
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
 * Builds individual full-span recommendation carousel rows (Top 10 Movies, Top 10 Series,
 * Upcoming This Month) for the main RecyclerView so D-pad Up/Down scrolls cleanly row-by-row
 * without jumping or cutting off titles.
 */
final class RecommendationsView {

    interface Listener {
        void onPosterFocused(View rowRoot, View focusedRow);
        void onNavigateUpFromTopRow();
        Bitmap getBlurredWallpaper();
    }

    static final int ROW_NEW_RELEASES = 0;
    static final int ROW_MOVIES = 1;
    static final int ROW_SERIES = 2;
    static final int ROW_UPCOMING = 3;

    static final class RowHolder extends RecyclerView.ViewHolder {
        final LinearLayout root;
        final TextView titleTv;
        final TextView regionBadge;
        final RecyclerView rv;
        final PosterAdapter adapter;
        final RecyclerView rvSecondary;
        final PosterAdapter adapterSecondary;
        final RecyclerView rvTertiary;
        final PosterAdapter adapterTertiary;

        RowHolder(LinearLayout root, TextView titleTv, TextView regionBadge,
                  RecyclerView rv, PosterAdapter adapter,
                  RecyclerView rvSecondary, PosterAdapter adapterSecondary,
                  RecyclerView rvTertiary, PosterAdapter adapterTertiary) {
            super(root);
            this.root = root;
            this.titleTv = titleTv;
            this.regionBadge = regionBadge;
            this.rv = rv;
            this.adapter = adapter;
            this.rvSecondary = rvSecondary;
            this.adapterSecondary = adapterSecondary;
            this.rvTertiary = rvTertiary;
            this.adapterTertiary = adapterTertiary;
        }

        boolean focusFirstPoster() {
            if (rv.getChildCount() > 0) {
                View first = rv.getChildAt(0);
                if (first != null && first.requestFocus()) return true;
            }
            return rv.requestFocus();
        }
    }

    static RowHolder createRow(Activity activity, RecommendationFetcher fetcher,
                               Listener listener, int rowKind) {
        float d = activity.getResources().getDisplayMetrics().density;

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setClipChildren(true);
        root.setClipToPadding(true);
        root.setClipToOutline(true);
        final float cardRad = 18 * d;
        root.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), cardRad);
            }
        });
        RecyclerView.LayoutParams rootLp = new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rootLp.topMargin = Math.round((rowKind == ROW_NEW_RELEASES ? 18 : 10) * d);
        rootLp.bottomMargin = Math.round((rowKind == ROW_UPCOMING ? 24 : 4) * d);
        root.setLayoutParams(rootLp);

        GradientDrawable panelBg = new GradientDrawable();
        panelBg.setColor(0x940B0F18);
        panelBg.setCornerRadius(cardRad);
        panelBg.setStroke(Math.max(1, Math.round(d)), 0x2EFFFFFF);
        root.setBackground(panelBg);
        root.setPadding(Math.round(14 * d), Math.round(12 * d), Math.round(14 * d), Math.round(12 * d));

        // Row header
        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hLp.bottomMargin = Math.round(8 * d);

        TextView titleTv = new TextView(activity);
        titleTv.setText(rowKind == ROW_NEW_RELEASES ? "New Releases to Watch"
                : rowKind == ROW_MOVIES ? "Top 10 Movies"
                : rowKind == ROW_SERIES ? "Top 10 Series" : "Upcoming This Month");
        titleTv.setTextColor(Color.WHITE);
        titleTv.setTextSize(15);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(titleTv, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView regionBadge = new TextView(activity);
        regionBadge.setTextColor(0xE6FFFFFF);
        regionBadge.setTextSize(11f);
        regionBadge.setTypeface(Typeface.DEFAULT_BOLD);
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setCornerRadius(100 * d);
        badgeBg.setColor(0x26FFFFFF);
        badgeBg.setStroke(Math.max(1, Math.round(d)), 0x33FFFFFF);
        regionBadge.setBackground(badgeBg);
        regionBadge.setPadding(Math.round(10 * d), Math.round(3 * d), Math.round(10 * d), Math.round(3 * d));
        if (rowKind == ROW_UPCOMING) {
            regionBadge.setText("Movies & Series");
            regionBadge.setVisibility(View.VISIBLE);
        } else if (rowKind == ROW_NEW_RELEASES) {
            regionBadge.setText("Last 3 Months");
            regionBadge.setVisibility(View.VISIBLE);
        } else {
            regionBadge.setVisibility(rowKind == ROW_MOVIES ? View.VISIBLE : View.GONE);
        }
        header.addView(regionBadge);
        root.addView(header, hLp);

        boolean isThreeRow = (rowKind == ROW_NEW_RELEASES || rowKind == ROW_UPCOMING);
        boolean showRank = (rowKind == ROW_MOVIES || rowKind == ROW_SERIES);
        // Uniform 2:3 poster ratio (104x156dp) and 6.5 posters per row across every card
        int posterW = Math.round(104 * d);
        int posterH = Math.round(156 * d);
        int gapPx = Math.round(16 * d);

        PosterAdapter adapter = new PosterAdapter(activity, fetcher, listener, root, showRank, posterW, posterH, gapPx);
        if (rowKind == ROW_NEW_RELEASES) adapter.setOnUpFromRow(listener::onNavigateUpFromTopRow);

        RecyclerView rv = new RecyclerView(activity);
        rv.setLayoutManager(new LinearLayoutManager(activity, LinearLayoutManager.HORIZONTAL, false));
        rv.setAdapter(adapter);
        rv.setClipChildren(true);
        rv.setClipToPadding(false);
        rv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        rv.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        rv.setPadding(Math.round(6 * d), Math.round(4 * d), Math.round(6 * d), Math.round(4 * d));
        adapter.setFocusTarget(rv);
        root.addView(rv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        RecyclerView rvSecondary = null;
        PosterAdapter adapterSecondary = null;
        RecyclerView rvTertiary = null;
        PosterAdapter adapterTertiary = null;
        if (isThreeRow) {
            adapterSecondary = new PosterAdapter(activity, fetcher, listener, root, false, posterW, posterH, gapPx);
            rvSecondary = new RecyclerView(activity);
            rvSecondary.setLayoutManager(new LinearLayoutManager(activity, LinearLayoutManager.HORIZONTAL, false));
            rvSecondary.setAdapter(adapterSecondary);
            rvSecondary.setClipChildren(true);
            rvSecondary.setClipToPadding(false);
            rvSecondary.setOverScrollMode(View.OVER_SCROLL_NEVER);
            rvSecondary.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            rvSecondary.setPadding(Math.round(6 * d), Math.round(4 * d), Math.round(6 * d), Math.round(4 * d));
            adapterSecondary.setFocusTarget(rvSecondary);
            LinearLayout.LayoutParams rv2Lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rv2Lp.topMargin = Math.round(6 * d);
            root.addView(rvSecondary, rv2Lp);

            adapterTertiary = new PosterAdapter(activity, fetcher, listener, root, false, posterW, posterH, gapPx);
            rvTertiary = new RecyclerView(activity);
            rvTertiary.setLayoutManager(new LinearLayoutManager(activity, LinearLayoutManager.HORIZONTAL, false));
            rvTertiary.setAdapter(adapterTertiary);
            rvTertiary.setClipChildren(true);
            rvTertiary.setClipToPadding(false);
            rvTertiary.setOverScrollMode(View.OVER_SCROLL_NEVER);
            rvTertiary.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            rvTertiary.setPadding(Math.round(6 * d), Math.round(4 * d), Math.round(6 * d), Math.round(4 * d));
            adapterTertiary.setFocusTarget(rvTertiary);
            LinearLayout.LayoutParams rv3Lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rv3Lp.topMargin = Math.round(6 * d);
            root.addView(rvTertiary, rv3Lp);
        }

        return new RowHolder(root, titleTv, regionBadge, rv, adapter, rvSecondary, adapterSecondary, rvTertiary, adapterTertiary);
    }

    static void bindRow(RowHolder holder, RecommendationFetcher.HomeData data, int rowKind) {
        if (data == null) return;
        holder.adapter.setRegionCode(data.regionCode);
        if (rowKind == ROW_NEW_RELEASES) {
            holder.regionBadge.setText("Last 3 Months · " + data.regionName);
            holder.adapter.submit(data.newReleasesRow1);
            if (holder.adapterSecondary != null) {
                holder.adapterSecondary.setRegionCode(data.regionCode);
                holder.adapterSecondary.submit(data.newReleasesRow2);
            }
            if (holder.adapterTertiary != null) {
                holder.adapterTertiary.setRegionCode(data.regionCode);
                holder.adapterTertiary.submit(data.newReleasesRow3);
            }
        } else if (rowKind == ROW_MOVIES) {
            holder.regionBadge.setText(data.regionName);
            holder.adapter.submit(data.topMovies);
        } else if (rowKind == ROW_SERIES) {
            holder.adapter.submit(data.topSeries);
        } else {
            holder.adapter.submit(data.upcomingMovies);
            if (holder.adapterSecondary != null) {
                holder.adapterSecondary.setRegionCode(data.regionCode);
                holder.adapterSecondary.submit(data.upcomingSeries);
            }
            if (holder.adapterTertiary != null) {
                holder.adapterTertiary.setRegionCode(data.regionCode);
                holder.adapterTertiary.submit(data.upcomingMore);
            }
        }
    }

    static final class PosterAdapter extends RecyclerView.Adapter<PosterAdapter.Holder> {
        private final Activity activity;
        private final RecommendationFetcher fetcher;
        private final Listener listener;
        private final View rowRoot;
        private final boolean showRank;
        private final int posterW;
        private final int posterH;
        private final int gapPx;
        private final float d;
        private View focusTarget;
        private String regionCode = "IN";
        private List<RecommendationFetcher.MediaItem> items = new ArrayList<>();
        private Runnable onUpFromRow;

        PosterAdapter(Activity activity, RecommendationFetcher fetcher, Listener listener,
                      View rowRoot, boolean showRank, int posterW, int posterH, int gapPx) {
            this.activity = activity;
            this.fetcher = fetcher;
            this.listener = listener;
            this.rowRoot = rowRoot;
            this.focusTarget = rowRoot;
            this.showRank = showRank;
            this.posterW = posterW;
            this.posterH = posterH;
            this.gapPx = gapPx;
            this.d = activity.getResources().getDisplayMetrics().density;
        }

        void setFocusTarget(View target) {
            if (target != null) this.focusTarget = target;
        }

        void setRegionCode(String code) {
            if (code != null && !code.isEmpty()) this.regionCode = code;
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
            int w = posterW;
            int h = posterH;

            LinearLayout container = new LinearLayout(activity);
            container.setOrientation(LinearLayout.VERTICAL);
            container.setFocusable(true);
            container.setFocusableInTouchMode(true);
            container.setClickable(true);
            container.setClipChildren(false);
            container.setClipToPadding(false);
            RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMarginEnd(gapPx);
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

            return new Holder(container, img, topLeftBadge, topRightBadge, focusRing);
        }

        @Override
        public void onBindViewHolder(@NonNull Holder h, int position) {
            RecommendationFetcher.MediaItem item = items.get(position);
            h.img.setImageDrawable(null);
            h.img.setTag(item.posterUrl());
            fetcher.loadBitmap(item.posterUrl(), bmp -> {
                if (bmp != null && item.posterUrl() != null && item.posterUrl().equals(h.img.getTag())) {
                    h.img.setImageBitmap(bmp);
                }
            });

            if (showRank && item.rank > 0) {
                h.topLeftBadge.setText("#" + item.rank);
            } else {
                h.topLeftBadge.setText(RecommendationFetcher.formatShortDate(item.releaseDate));
            }
            h.topLeftBadge.setVisibility(View.VISIBLE);

            if (showRank && item.rating > 0) {
                h.topRightBadge.setText(String.format(java.util.Locale.US, "★ %.1f", item.rating));
                h.topRightBadge.setVisibility(View.VISIBLE);
            } else {
                h.topRightBadge.setVisibility(View.GONE);
            }

            h.itemView.setOnFocusChangeListener((v, hasFocus) -> {
                if (hasFocus) listener.onPosterFocused(rowRoot, focusTarget);
                h.focusRing.animate().alpha(hasFocus ? 1f : 0f).setDuration(140).start();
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

            Holder(View itemView, ImageView img, TextView tl, TextView tr, View ring) {
                super(itemView);
                this.img = img;
                this.topLeftBadge = tl;
                this.topRightBadge = tr;
                this.focusRing = ring;
            }
        }
    }
}
