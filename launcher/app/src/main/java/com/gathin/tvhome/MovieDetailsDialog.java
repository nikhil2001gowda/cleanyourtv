package com.gathin.tvhome;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;

import java.util.List;

/**
 * Cute tvOS frosted-glass details popup for a recommended movie or series.
 * Shows backdrop, poster, release status ("Released · date" or "Coming Soon · date"),
 * overview, cast, and regional Watch Providers (Stream / Free / Rent / Buy)
 * with zero redirection.
 */
final class MovieDetailsDialog {

    private MovieDetailsDialog() {}

    static void show(Activity activity, RecommendationFetcher fetcher,
                     RecommendationFetcher.MediaItem item, String region,
                     Bitmap blurredWallpaper, View returnFocusTo) {
        if (activity == null || activity.isFinishing()) return;

        float d = activity.getResources().getDisplayMetrics().density;
        Dialog dialog = new Dialog(activity, android.R.style.Theme_Translucent_NoTitleBar_Fullscreen);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        FrameLayout scrim = new FrameLayout(activity);
        scrim.setBackgroundColor(0xFF000000);

        Bitmap screenBlur = captureBlurredScreen(activity);
        if (screenBlur != null) {
            ImageView bgBlurView = new ImageView(activity);
            bgBlurView.setScaleType(ImageView.ScaleType.CENTER_CROP);
            bgBlurView.setImageBitmap(screenBlur);
            scrim.addView(bgBlurView, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }

        View dimLayer = new View(activity);
        dimLayer.setBackgroundColor(screenBlur != null ? 0x88000000 : 0xCC000000);
        dimLayer.setOnClickListener(v -> dialog.dismiss());
        scrim.addView(dimLayer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        int screenW = activity.getResources().getDisplayMetrics().widthPixels;
        int screenH = activity.getResources().getDisplayMetrics().heightPixels;
        int cardW = Math.min(Math.round(screenW * 0.84f), Math.round(860 * d));
        int cardH = Math.min(screenH - Math.round(72 * d), Math.round(450 * d));

        FrameLayout card = new FrameLayout(activity);
        card.setClickable(true);
        card.setClipChildren(true);
        card.setClipToOutline(true);
        float cardRad = 24 * d;
        card.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), cardRad);
            }
        });

        // Solid opaque dark base so home wallpaper never bleeds through
        GradientDrawable solidBase = new GradientDrawable();
        solidBase.setColor(0xFF0A0E17);
        solidBase.setCornerRadius(cardRad);
        card.setBackground(solidBase);

        // Full-bleed Backdrop covering the ENTIRE popup card
        ImageView backdropView = new ImageView(activity);
        backdropView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        backdropView.setAlpha(0.85f);
        card.addView(backdropView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Horizontal cinematic scrim (darker on left for text, open on right for backdrop art)
        View horizScrim = new View(activity);
        horizScrim.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xE60A0E17, 0x8C0A0E17, 0x1A0A0E17}));
        card.addView(horizScrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Vertical cinematic scrim (clear at top so backdrop shines, rich dark at bottom for details + providers)
        View vertScrim = new View(activity);
        vertScrim.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x140A0E17, 0x7A0A0E17, 0xF00A0E17}));
        card.addView(vertScrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Crisp 1dp inner glass border over the full card
        View borderOverlay = new View(activity);
        GradientDrawable borderBg = new GradientDrawable();
        borderBg.setColor(Color.TRANSPARENT);
        borderBg.setCornerRadius(cardRad);
        borderBg.setStroke(Math.max(1, Math.round(d)), 0x44FFFFFF);
        borderOverlay.setBackground(borderBg);
        card.addView(borderOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Content ScrollView anchored at bottom-left so top-right backdrop art breathes
        ScrollView scroll = new ScrollView(activity);
        scroll.setVerticalScrollBarEnabled(false);

        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(22 * d);
        body.setPadding(pad, Math.round(16 * d), pad, pad);

        // Top row: Poster + Info
        LinearLayout topRow = new LinearLayout(activity);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.BOTTOM);

        // Poster
        int posterW = Math.round(112 * d);
        int posterH = Math.round(168 * d);
        ImageView posterView = new ImageView(activity);
        posterView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        posterView.setClipToOutline(true);
        posterView.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), 12 * d);
            }
        });
        GradientDrawable posterBg = new GradientDrawable();
        posterBg.setColor(0xFF1A2030);
        posterBg.setCornerRadius(12 * d);
        posterView.setBackground(posterBg);
        LinearLayout.LayoutParams posterLp = new LinearLayout.LayoutParams(posterW, posterH);
        posterLp.setMarginEnd(Math.round(18 * d));
        topRow.addView(posterView, posterLp);

        // Info Column (left-aligned, compact width so right backdrop art shines)
        LinearLayout infoCol = new LinearLayout(activity);
        infoCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams infoLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        infoLp.setMarginEnd(Math.round(64 * d));

        ImageView logoView = new ImageView(activity);
        logoView.setScaleType(ImageView.ScaleType.FIT_START);
        logoView.setAdjustViewBounds(true);
        logoView.setMaxWidth(Math.round(360 * d));
        logoView.setMaxHeight(Math.round(64 * d));
        logoView.setVisibility(View.GONE);
        LinearLayout.LayoutParams logoLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        logoLp.bottomMargin = Math.round(4 * d);
        infoCol.addView(logoView, logoLp);

        TextView titleTv = new TextView(activity);
        titleTv.setText(item.title);
        titleTv.setTextColor(Color.WHITE);
        titleTv.setTextSize(25);
        try {
            Typeface tf = androidx.core.content.res.ResourcesCompat.getFont(activity, R.font.outfit);
            titleTv.setTypeface(tf != null ? Typeface.create(tf, Typeface.BOLD) : Typeface.create("serif", Typeface.BOLD));
        } catch (Throwable ignored) {
            titleTv.setTypeface(Typeface.create("serif", Typeface.BOLD));
        }
        titleTv.setLetterSpacing(0.03f);
        titleTv.setShadowLayer(8f * d, 0f, 2f * d, 0xCC000000);
        titleTv.setMaxLines(2);
        titleTv.setEllipsize(TextUtils.TruncateAt.END);
        infoCol.addView(titleTv);

        TextView taglineTv = new TextView(activity);
        taglineTv.setTextColor(0xB3FFFFFF);
        taglineTv.setTextSize(13);
        taglineTv.setTypeface(Typeface.DEFAULT, Typeface.ITALIC);
        taglineTv.setVisibility(View.GONE);
        LinearLayout.LayoutParams tagLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tagLp.topMargin = Math.round(3 * d);
        infoCol.addView(taglineTv, tagLp);

        // Badges row: Release Status + Rating + Meta
        LinearLayout badgesRow = new LinearLayout(activity);
        badgesRow.setOrientation(LinearLayout.HORIZONTAL);
        badgesRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams badgesLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        badgesLp.topMargin = Math.round(10 * d);

        String initialRelease = item.isUpcoming
                ? ("Coming Soon" + (item.releaseDate != null && !item.releaseDate.isEmpty()
                        ? "  •  " + RecommendationFetcher.formatDisplayDate(item.releaseDate) : ""))
                : ("Released  •  " + RecommendationFetcher.formatDisplayDate(item.releaseDate));
        TextView statusPill = makePill(activity, initialRelease,
                item.isUpcoming ? 0x38F59E0B : 0x3810B981,
                item.isUpcoming ? 0xFFFCD34D : 0xFF6EE7B7, d);
        LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        spLp.setMarginEnd(Math.round(8 * d));
        badgesRow.addView(statusPill, spLp);

        if (item.rating > 0) {
            TextView ratingPill = makePill(activity,
                    String.format(java.util.Locale.US, "★ %.1f", item.rating),
                    0x2EFFD54F, 0xFFFFE082, d);
            LinearLayout.LayoutParams rpLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rpLp.setMarginEnd(Math.round(8 * d));
            badgesRow.addView(ratingPill, rpLp);
        }

        TextView metaTv = new TextView(activity);
        metaTv.setTextColor(0xCCFFFFFF);
        metaTv.setTextSize(12);
        badgesRow.addView(metaTv);
        infoCol.addView(badgesRow, badgesLp);

        TextView genresTv = new TextView(activity);
        genresTv.setTextColor(0x99FFFFFF);
        genresTv.setTextSize(12);
        genresTv.setVisibility(View.GONE);
        LinearLayout.LayoutParams gLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        gLp.topMargin = Math.round(6 * d);
        infoCol.addView(genresTv, gLp);

        TextView overviewTv = new TextView(activity);
        overviewTv.setTextColor(0xE6FFFFFF);
        overviewTv.setTextSize(13.5f);
        overviewTv.setLineSpacing(Math.round(3 * d), 1f);
        overviewTv.setMaxLines(4);
        overviewTv.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams ovLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ovLp.topMargin = Math.round(10 * d);
        infoCol.addView(overviewTv, ovLp);

        TextView castTv = new TextView(activity);
        castTv.setTextColor(0x99FFFFFF);
        castTv.setTextSize(12);
        castTv.setMaxLines(1);
        castTv.setEllipsize(TextUtils.TruncateAt.END);
        castTv.setVisibility(View.GONE);
        LinearLayout.LayoutParams castLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        castLp.topMargin = Math.round(6 * d);
        infoCol.addView(castTv, castLp);

        topRow.addView(infoCol, infoLp);
        body.addView(topRow);

        // Divider
        View divider = new View(activity);
        divider.setBackgroundColor(0x22FFFFFF);
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Math.round(d)));
        divLp.topMargin = Math.round(18 * d);
        divLp.bottomMargin = Math.round(14 * d);
        body.addView(divider, divLp);

        // Where to Watch Container
        LinearLayout providersContainer = new LinearLayout(activity);
        providersContainer.setOrientation(LinearLayout.VERTICAL);

        ProgressBar loader = new ProgressBar(activity, null, android.R.attr.progressBarStyleSmall);
        LinearLayout.LayoutParams loadLp = new LinearLayout.LayoutParams(
                Math.round(24 * d), Math.round(24 * d));
        loadLp.gravity = Gravity.CENTER_HORIZONTAL;
        providersContainer.addView(loader, loadLp);

        body.addView(providersContainer);
        scroll.addView(body);
        FrameLayout.LayoutParams scrollLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        card.addView(scroll, scrollLp);

        // Floating Close pill at top-right over backdrop
        TextView closeBtn = makePill(activity, "Close", 0x440A0E17, Color.WHITE, d);
        closeBtn.setFocusable(true);
        closeBtn.setFocusableInTouchMode(true);
        closeBtn.setOnFocusChangeListener((v, hasFocus) -> {
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(100 * d);
            bg.setColor(hasFocus ? Color.WHITE : 0x550A0E17);
            bg.setStroke(Math.round(1.5f * d), hasFocus ? Color.WHITE : 0x66FFFFFF);
            closeBtn.setBackground(bg);
            closeBtn.setTextColor(hasFocus ? 0xFF0A0E17 : Color.WHITE);
            v.animate().scaleX(hasFocus ? 1.06f : 1f).scaleY(hasFocus ? 1.06f : 1f).setDuration(140).start();
        });
        closeBtn.setOnClickListener(v -> dialog.dismiss());
        FrameLayout.LayoutParams closeLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        closeLp.setMargins(0, Math.round(18 * d), Math.round(20 * d), 0);
        card.addView(closeBtn, closeLp);

        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(cardW, cardH);
        cardLp.gravity = Gravity.CENTER;
        cardLp.topMargin = Math.round(28 * d);
        cardLp.bottomMargin = Math.round(28 * d);
        scrim.addView(card, cardLp);

        dialog.setContentView(scrim);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            dialog.getWindow().setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
        }
        dialog.setOnKeyListener((dlg, keyCode, event) -> {
            if (event.getAction() == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_BACK) {
                dialog.dismiss();
                return true;
            }
            return false;
        });
        dialog.setOnDismissListener(d1 -> {
            if (returnFocusTo != null) returnFocusTo.post(returnFocusTo::requestFocus);
        });

        // Load initial poster/backdrop immediately (fallback to poster if no backdrop)
        fetcher.loadBitmap(item.posterUrl(), bmp -> {
            if (bmp != null) posterView.setImageBitmap(bmp);
        });
        String initialBg = item.backdropUrl() != null ? item.backdropUrl() : item.posterUrl();
        fetcher.loadBitmap(initialBg, bmp -> {
            if (bmp != null) backdropView.setImageBitmap(bmp);
        });

        // Fetch full details + regional watch providers
        fetcher.fetchDetails(item, region, new RecommendationFetcher.DetailsCallback() {
            @Override
            public void onLoaded(RecommendationFetcher.MediaDetails details) {
                if (!dialog.isShowing()) return;
                if (!details.tagline.isEmpty()) {
                    taglineTv.setText(details.tagline);
                    taglineTv.setVisibility(View.VISIBLE);
                }
                if (!details.genres.isEmpty()) {
                    genresTv.setText(details.genres);
                    genresTv.setVisibility(View.VISIBLE);
                }
                if (!details.metaLine.isEmpty()) {
                    metaTv.setText(details.metaLine);
                }
                if (!details.overview.isEmpty()) {
                    overviewTv.setText(details.overview);
                }
                if (!details.castLine.isEmpty()) {
                    castTv.setText("Starring: " + details.castLine);
                    castTv.setVisibility(View.VISIBLE);
                }
                // Update exact regional release badge
                statusPill.setText(details.releaseLabel);
                GradientDrawable stBg = new GradientDrawable();
                stBg.setCornerRadius(100 * d);
                stBg.setColor(details.isUpcoming ? 0x38F59E0B : 0x3810B981);
                statusPill.setBackground(stBg);
                statusPill.setTextColor(details.isUpcoming ? 0xFFFCD34D : 0xFF6EE7B7);

                if (details.backdropUrl != null && backdropView.getDrawable() == null) {
                    fetcher.loadBitmap(details.backdropUrl, bmp -> {
                        if (bmp != null) backdropView.setImageBitmap(bmp);
                    });
                }
                if (details.logoUrl != null) {
                    fetcher.loadBitmap(details.logoUrl, bmp -> {
                        if (bmp != null && dialog.isShowing()) {
                            logoView.setImageBitmap(bmp);
                            logoView.setVisibility(View.VISIBLE);
                            titleTv.setVisibility(View.GONE);
                        }
                    });
                }

                // Render Watch Providers (no redirection!)
                providersContainer.removeAllViews();
                TextView wpHeader = new TextView(activity);
                wpHeader.setText("Where to Watch in " + details.regionName);
                wpHeader.setTextColor(Color.WHITE);
                wpHeader.setTextSize(14);
                wpHeader.setTypeface(Typeface.DEFAULT_BOLD);
                LinearLayout.LayoutParams wpLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                wpLp.bottomMargin = Math.round(10 * d);
                providersContainer.addView(wpHeader, wpLp);

                if (!details.hasAnyProviders()) {
                    TextView emptyTv = new TextView(activity);
                    emptyTv.setText(details.isUpcoming
                            ? "Not yet streaming, renting, or available to buy in " + details.regionName + "."
                            : "No streaming, rent, or buy listings found in " + details.regionName + " yet.");
                    emptyTv.setTextColor(0x99FFFFFF);
                    emptyTv.setTextSize(13);
                    providersContainer.addView(emptyTv);
                } else {
                    addProviderRow(activity, fetcher, providersContainer, "Stream", details.stream, d);
                    addProviderRow(activity, fetcher, providersContainer, "Free / Ads", details.free, d);
                    addProviderRow(activity, fetcher, providersContainer, "Rent", details.rent, d);
                    addProviderRow(activity, fetcher, providersContainer, "Buy", details.buy, d);
                }
            }

            @Override
            public void onError() {
                if (!dialog.isShowing()) return;
                providersContainer.removeAllViews();
                TextView errTv = new TextView(activity);
                errTv.setText("Unable to load watch availability right now.");
                errTv.setTextColor(0x99FFFFFF);
                errTv.setTextSize(13);
                providersContainer.addView(errTv);
            }
        });

        dialog.show();
        closeBtn.post(closeBtn::requestFocus);
    }

    private static void addProviderRow(Activity activity, RecommendationFetcher fetcher,
                                       LinearLayout parent, String label,
                                       List<RecommendationFetcher.WatchProvider> list, float d) {
        if (list == null || list.isEmpty()) return;

        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.bottomMargin = Math.round(8 * d);

        TextView catTv = new TextView(activity);
        catTv.setText(label);
        catTv.setTextColor(0xAAFFFFFF);
        catTv.setTextSize(12);
        catTv.setTypeface(Typeface.DEFAULT_BOLD);
        row.addView(catTv, new LinearLayout.LayoutParams(
                Math.round(78 * d), ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout chips = new LinearLayout(activity);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        chips.setGravity(Gravity.CENTER_VERTICAL);

        int maxShow = Math.min(5, list.size());
        for (int i = 0; i < maxShow; i++) {
            RecommendationFetcher.WatchProvider wp = list.get(i);
            LinearLayout chip = new LinearLayout(activity);
            chip.setOrientation(LinearLayout.HORIZONTAL);
            chip.setGravity(Gravity.CENTER_VERTICAL);
            GradientDrawable chipBg = new GradientDrawable();
            chipBg.setColor(0x1FFFFFFF);
            chipBg.setCornerRadius(12 * d);
            chipBg.setStroke(Math.max(1, Math.round(d)), 0x2EFFFFFF);
            chip.setBackground(chipBg);
            int hp = Math.round(8 * d), vp = Math.round(5 * d);
            chip.setPadding(hp, vp, Math.round(10 * d), vp);

            ImageView icon = new ImageView(activity);
            icon.setScaleType(ImageView.ScaleType.CENTER_CROP);
            icon.setClipToOutline(true);
            icon.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), 6 * d);
                }
            });
            LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(
                    Math.round(22 * d), Math.round(22 * d));
            iconLp.setMarginEnd(Math.round(6 * d));
            chip.addView(icon, iconLp);

            if (wp.logoUrl != null) {
                fetcher.loadBitmap(wp.logoUrl, bmp -> {
                    if (bmp != null) icon.setImageBitmap(bmp);
                });
            }

            TextView nameTv = new TextView(activity);
            nameTv.setText(wp.name);
            nameTv.setTextColor(Color.WHITE);
            nameTv.setTextSize(12);
            nameTv.setMaxLines(1);
            chip.addView(nameTv);

            LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            chipLp.setMarginEnd(Math.round(8 * d));
            chips.addView(chip, chipLp);
        }

        row.addView(chips);
        parent.addView(row, rowLp);
    }

    private static Bitmap captureBlurredScreen(Activity activity) {
        try {
            View root = activity.getWindow().getDecorView().getRootView();
            int rw = root.getWidth();
            int rh = root.getHeight();
            if (rw <= 0 || rh <= 0) return null;
            int bw = 192;
            int bh = Math.max(108, Math.round(bw * (rh / (float) rw)));
            Bitmap small = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(small);
            c.scale(bw / (float) rw, bh / (float) rh);
            root.draw(c);

            // Fast 2-pass box blur on 192x108 (< 5ms) for complete smooth background blur on API 26+
            int[] pix = new int[bw * bh];
            int[] tmp = new int[bw * bh];
            small.getPixels(pix, 0, bw, 0, 0, bw, bh);
            int r = 4;
            for (int pass = 0; pass < 2; pass++) {
                for (int y = 0; y < bh; y++) {
                    int row = y * bw;
                    for (int x = 0; x < bw; x++) {
                        int rs = 0, gs = 0, bs = 0, cnt = 0;
                        int x0 = Math.max(0, x - r), x1 = Math.min(bw - 1, x + r);
                        for (int k = x0; k <= x1; k++) {
                            int p = pix[row + k];
                            rs += (p >> 16) & 0xff;
                            gs += (p >> 8) & 0xff;
                            bs += p & 0xff;
                            cnt++;
                        }
                        tmp[row + x] = 0xff000000 | ((rs / cnt) << 16) | ((gs / cnt) << 8) | (bs / cnt);
                    }
                }
                for (int x = 0; x < bw; x++) {
                    for (int y = 0; y < bh; y++) {
                        int rs = 0, gs = 0, bs = 0, cnt = 0;
                        int y0 = Math.max(0, y - r), y1 = Math.min(bh - 1, y + r);
                        for (int k = y0; k <= y1; k++) {
                            int p = tmp[k * bw + x];
                            rs += (p >> 16) & 0xff;
                            gs += (p >> 8) & 0xff;
                            bs += p & 0xff;
                            cnt++;
                        }
                        pix[y * bw + x] = 0xff000000 | ((rs / cnt) << 16) | ((gs / cnt) << 8) | (bs / cnt);
                    }
                }
            }
            small.setPixels(pix, 0, bw, 0, 0, bw, bh);
            return small;
        } catch (Throwable t) {
            return null;
        }
    }

    private static TextView makePill(Activity activity, String text, int bgColor, int textColor, float d) {
        TextView tv = new TextView(activity);
        tv.setText(text);
        tv.setTextColor(textColor);
        tv.setTextSize(11.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(100 * d);
        bg.setColor(bgColor);
        tv.setBackground(bg);
        tv.setPadding(Math.round(10 * d), Math.round(4 * d), Math.round(10 * d), Math.round(4 * d));
        return tv;
    }
}
