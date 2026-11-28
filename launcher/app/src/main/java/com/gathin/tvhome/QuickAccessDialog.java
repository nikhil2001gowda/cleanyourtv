package com.gathin.tvhome;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.TextUtils;
import java.util.List;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextClock;
import android.widget.TextView;
import android.widget.Toast;

final class QuickAccessDialog implements View.OnClickListener, View.OnFocusChangeListener,
        View.OnLongClickListener, PopupWindow.OnDismissListener, Runnable {

    private static final int ID_POWER = 101;
    private static final int ID_AUDIO = 102;
    private static final int ID_WIFI = 103;
    private static final int ID_DND = 104;
    private static final int ID_TIMER = 105;
    private static final int ID_PREV = 106;
    private static final int ID_PLAY = 107;
    private static final int ID_NEXT = 108;
    private static final int ID_INPUTS = 109;
    private static final int ID_STATS = 110;
    private static final int ID_SETTINGS = 111;
    private static final int ID_APPS = 112;

    private static final Handler TIMER_HANDLER = new Handler(Looper.getMainLooper());
    private static int activeSleepMinutes = 0;

    private final MainActivity activity;
    private final float density;
    private final boolean reducedMotion;
    private final boolean rtl;
    private final PopupWindow popup;
    private final LinearLayout panel;
    private static class ActiveMediaInfo {
        final String title;
        final String subtitle;
        final boolean isPlaying;
        final MediaController controller;

        ActiveMediaInfo(String title, String subtitle, boolean isPlaying, MediaController controller) {
            this.title = title;
            this.subtitle = subtitle;
            this.isPlaying = isPlaying;
            this.controller = controller;
        }
    }

    private ActiveMediaInfo activeMedia;
    private TextView dndStatusText;
    private TextView timerStatusText;
    private TextView mediaSubtitleText;
    private View mediaPlayBtn;

    QuickAccessDialog(MainActivity activity, boolean reducedMotion) {
        this.activity = activity;
        this.reducedMotion = reducedMotion;
        this.rtl = activity.getResources().getBoolean(R.bool.rtl_menu_bar);
        this.density = activity.getResources().getDisplayMetrics().density;

        panel = new LinearLayout(activity);
        panel.setLayoutDirection(rtl ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(18), dp(16), dp(18), dp(18));
        panel.setClipChildren(false);
        panel.setClipToPadding(false);
        panel.setBackground(makePanelBackground());

        buildContent();

        popup = new PopupWindow(panel, dp(364), ViewGroup.LayoutParams.WRAP_CONTENT, true);
        popup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        popup.setOutsideTouchable(true);
        popup.setAnimationStyle(0);
        popup.setElevation(0f);
        popup.setOnDismissListener(this);
    }

    private android.graphics.drawable.Drawable makePanelBackground() {
        final float rad = dp(26);
        return new android.graphics.drawable.Drawable() {
            private final android.graphics.Paint blurP = new android.graphics.Paint(
                    android.graphics.Paint.ANTI_ALIAS_FLAG | android.graphics.Paint.FILTER_BITMAP_FLAG);
            private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            private final android.graphics.Path clip = new android.graphics.Path();
            private final android.graphics.RectF rf = new android.graphics.RectF();
            private final android.graphics.Rect src = new android.graphics.Rect();
            private final int[] loc = new int[2];

            @Override
            public void draw(android.graphics.Canvas c) {
                android.graphics.Rect b = getBounds();
                rf.set(b);
                android.graphics.Bitmap blurred = activity.getBlurredBackdrop();
                View decor = activity.getWindow().getDecorView();
                if (blurred != null && !blurred.isRecycled() && decor.getWidth() > 0 && decor.getHeight() > 0) {
                    panel.getLocationOnScreen(loc);
                    android.graphics.RectF onScreen = new android.graphics.RectF(
                            loc[0] + b.left, loc[1] + b.top, loc[0] + b.right, loc[1] + b.bottom);
                    DockDecoration.mapCenterCropRect(onScreen, decor.getWidth(), decor.getHeight(), blurred, src);
                    clip.reset();
                    clip.addRoundRect(rf, rad, rad, android.graphics.Path.Direction.CW);
                    c.save();
                    c.clipPath(clip);
                    c.drawBitmap(blurred, src, rf, blurP);
                    c.restore();
                }
                p.setShader(null);
                p.setStyle(android.graphics.Paint.Style.FILL);
                p.setColor(0x990D121D);
                c.drawRoundRect(rf, rad, rad, p);
                p.setShader(new android.graphics.LinearGradient(0, rf.top, 0, rf.bottom,
                        0x2EFFFFFF, 0x0DFFFFFF, android.graphics.Shader.TileMode.CLAMP));
                c.drawRoundRect(rf, rad, rad, p);
                p.setShader(null);
                p.setStyle(android.graphics.Paint.Style.STROKE);
                p.setStrokeWidth(Math.max(1f, density));
                p.setColor(0x38FFFFFF);
                c.drawRoundRect(rf, rad, rad, p);
            }

            @Override public void setAlpha(int alpha) {}
            @Override public void setColorFilter(android.graphics.ColorFilter cf) {}
            @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
        };
    }

    void show() {
        popup.showAtLocation(activity.getWindow().getDecorView(),
                (rtl ? Gravity.START : Gravity.END) | Gravity.TOP, dp(56), dp(122));

        View container = panel.getRootView();
        if (container.getLayoutParams() instanceof WindowManager.LayoutParams) {
            WindowManager.LayoutParams params = (WindowManager.LayoutParams) container.getLayoutParams();
            params.flags |= WindowManager.LayoutParams.FLAG_DIM_BEHIND;
            params.dimAmount = 0.25f;
            activity.getWindowManager().updateViewLayout(container, params);
        }

        panel.setAlpha(0f);
        panel.setTranslationY(-dp(10));
        panel.animate().alpha(1f).translationY(0f)
                .setDuration(reducedMotion ? Motion.REDUCED_MS : 200).start();

        panel.post(this);
    }

    @Override
    public void run() {
        if (popup.isShowing()) {
            View wifi = panel.findViewById(ID_WIFI);
            if (wifi != null) wifi.requestFocus();
        } else {
            performSleep();
        }
    }

    @Override
    public void onDismiss() {
        activity.onQuickAccessDismissed();
    }

    void close() {
        if (popup.isShowing()) popup.dismiss();
    }

    private void buildContent() {
        // 1. Header: TextClock & Control Center pill
        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(4), 0, dp(4), dp(12));

        TextClock clock = new TextClock(activity);
        clock.setTextColor(0xFFFFFFFF);
        clock.setTextSize(15);
        clock.setTypeface(UiFont.get(activity, R.string.font_medium));
        header.addView(clock, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView tag = new TextView(activity);
        tag.setText("CONTROL CENTER");
        tag.setTextColor(0xCCFFFFFF);
        tag.setTextSize(10);
        tag.setLetterSpacing(0.10f);
        tag.setTypeface(UiFont.get(activity, R.string.font_medium));
        tag.setPadding(dp(10), dp(4), dp(10), dp(4));
        tag.setBackground(surface(0x1EFFFFFF, 100, 0x26FFFFFF, 1));
        header.addView(tag, new LinearLayout.LayoutParams(-2, -2));
        panel.addView(header);

        // 2. Balanced 2x2 Primary Control Grid
        String ssid = getConnectedSsid();
        LinearLayout row1 = new LinearLayout(activity);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row1.setClipChildren(false);
        row1.setClipToPadding(false);
        View wifi = createTile(ID_WIFI, R.drawable.ic_wifi, 0xFF0A84FF, "Wi-Fi",
                !TextUtils.isEmpty(ssid) ? ssid : "Connected", false, 0);
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(0, dp(58), 1f);
        wlp.setMarginEnd(dp(4));
        wifi.setLayoutParams(wlp);
        row1.addView(wifi);

        View audio = createTile(ID_AUDIO, R.drawable.ic_bluetooth, 0xFF32ADE6, "Audio", "Bluetooth", false, 0);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(0, dp(58), 1f);
        alp.setMarginStart(dp(4));
        audio.setLayoutParams(alp);
        row1.addView(audio);
        panel.addView(row1);

        LinearLayout row2 = new LinearLayout(activity);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        row2.setClipChildren(false);
        row2.setClipToPadding(false);
        LinearLayout.LayoutParams r2lp = new LinearLayout.LayoutParams(-1, -2);
        r2lp.topMargin = dp(8);
        row2.setLayoutParams(r2lp);

        AudioManager am = (AudioManager) activity.getSystemService(Context.AUDIO_SERVICE);
        boolean isMuted = am != null && (am.isStreamMute(AudioManager.STREAM_MUSIC) || am.getStreamVolume(AudioManager.STREAM_MUSIC) == 0);
        View dnd = createTile(ID_DND, R.drawable.ic_moon, 0xFFBF5AF2, "Audio Mute", isMuted ? "Muted" : "Sound On", false, 0);
        dndStatusText = (TextView) ((ViewGroup) ((ViewGroup) dnd).getChildAt(1)).getChildAt(1);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(0, dp(58), 1f);
        dlp.setMarginEnd(dp(4));
        dnd.setLayoutParams(dlp);
        row2.addView(dnd);

        View timer = createTile(ID_TIMER, R.drawable.ic_timer, 0xFFFF9F0A, "Sleep Timer",
                activeSleepMinutes > 0 ? (activeSleepMinutes + " min") : "Off", false, 0);
        timerStatusText = (TextView) ((ViewGroup) ((ViewGroup) timer).getChildAt(1)).getChildAt(1);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, dp(58), 1f);
        tlp.setMarginStart(dp(4));
        timer.setLayoutParams(tlp);
        row2.addView(timer);
        panel.addView(row2);

        // 3. Media Player Widget: Only displayed dynamically when active audio/media playback is detected
        activeMedia = getActiveMediaInfo();
        if (activeMedia != null) {
            buildMediaWidget(activeMedia);
        }

        // 4. Quick Action Row (Inputs, Optimize RAM, Settings, App Library)
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(12);
        row.setLayoutParams(lp);

        row.addView(createButton(ID_INPUTS, R.drawable.ic_input, null, 46));
        row.addView(createButton(ID_STATS, R.drawable.ic_memory, null, 46));
        row.addView(createButton(ID_SETTINGS, R.drawable.ic_settings, null, 46));
        row.addView(createButton(ID_APPS, R.drawable.ic_apps, null, 46));
        panel.addView(row);

        // 5. Bottom Power Pill (Sleep / Hold: Restart)
        View power = createTile(ID_POWER, R.drawable.ic_power, 0xFFFF453A, "Sleep TV", "Tap: Sleep · Hold: Restart", false, 10);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, dp(48));
        plp.topMargin = dp(10);
        power.setLayoutParams(plp);
        power.setOnLongClickListener(this);
        panel.addView(power);
    }

    private View createTile(int id, int iconRes, int iconTint, String titleText, String subText, boolean vertical, int topMarginDp) {
        LinearLayout card = new LinearLayout(activity);
        card.setId(id);
        card.setOrientation(vertical ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        card.setGravity(vertical ? Gravity.CENTER : Gravity.CENTER_VERTICAL);
        card.setFocusable(true);
        card.setFocusableInTouchMode(true);
        card.setClickable(true);
        card.setBackground(surface(0x24FFFFFF, vertical ? 20 : 16, 0x1AFFFFFF, 1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(vertical ? 112 : 52));
        if (topMarginDp > 0) lp.topMargin = dp(topMarginDp);
        card.setLayoutParams(lp);
        card.setOnClickListener(this);
        if (vertical) card.setOnLongClickListener(this);
        card.setOnFocusChangeListener(this);

        ImageView icon = new ImageView(activity);
        icon.setImageResource(iconRes);
        icon.setColorFilter(iconTint);

        TextView title = new TextView(activity);
        title.setText(titleText);
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(vertical ? 13 : 12);
        title.setTypeface(UiFont.get(activity, R.string.font_medium));

        TextView sub = new TextView(activity);
        sub.setText(subText);
        sub.setTextColor(0x8AFFFFFF);
        sub.setTextSize(10);

        if (vertical) {
            FrameLayout iconCircle = new FrameLayout(activity);
            iconCircle.setBackground(surface(0x30FFFFFF, 21));
            iconCircle.addView(icon, new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
            card.addView(iconCircle, new LinearLayout.LayoutParams(dp(42), dp(42)));

            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-2, -2);
            tlp.topMargin = dp(6);
            card.addView(title, tlp);
            card.addView(sub);
        } else {
            card.setPadding(dp(10), dp(6), dp(10), dp(6));
            card.addView(icon, new LinearLayout.LayoutParams(dp(20), dp(20)));

            LinearLayout texts = new LinearLayout(activity);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.setPadding(dp(8), 0, 0, 0);
            title.setSingleLine(true);
            title.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(title);
            sub.setSingleLine(true);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(sub);
            card.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));
        }
        return card;
    }

    private ActiveMediaInfo getActiveMediaInfo() {
        try {
            MediaSessionManager msm = (MediaSessionManager) activity.getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (msm != null) {
                ComponentName cn = new ComponentName(activity, GuardRevival.class);
                List<MediaController> controllers = msm.getActiveSessions(cn);
                if (controllers != null && !controllers.isEmpty()) {
                    for (MediaController mc : controllers) {
                        PlaybackState state = mc.getPlaybackState();
                        if (state != null && (state.getState() == PlaybackState.STATE_PLAYING || state.getState() == PlaybackState.STATE_BUFFERING)) {
                            MediaMetadata mm = mc.getMetadata();
                            String trackTitle = mm != null ? mm.getString(MediaMetadata.METADATA_KEY_TITLE) : null;
                            String artist = mm != null ? mm.getString(MediaMetadata.METADATA_KEY_ARTIST) : null;
                            String appName = null;
                            try {
                                ApplicationInfo ai = activity.getPackageManager().getApplicationInfo(mc.getPackageName(), 0);
                                appName = activity.getPackageManager().getApplicationLabel(ai).toString();
                            } catch (Throwable ignored) {}

                            String title = !TextUtils.isEmpty(trackTitle) ? trackTitle : "Now Playing";
                            String subtitle = !TextUtils.isEmpty(artist) ? (artist + (appName != null ? " · " + appName : ""))
                                    : (appName != null ? appName : "Audio Playing");
                            return new ActiveMediaInfo(title, subtitle, true, mc);
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}

        // Fallback: AudioManager playback check
        AudioManager am = (AudioManager) activity.getSystemService(Context.AUDIO_SERVICE);
        if (am != null && am.isMusicActive()) {
            String source = getActiveAudioSource(am);
            return new ActiveMediaInfo("Now Playing", source, true, null);
        }

        return null;
    }

    private String getActiveAudioSource(AudioManager am) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            try {
                List<android.media.AudioPlaybackConfiguration> configs = am.getActivePlaybackConfigurations();
                if (configs != null) {
                    for (android.media.AudioPlaybackConfiguration config : configs) {
                        try {
                            java.lang.reflect.Method getClientUid = config.getClass().getDeclaredMethod("getClientUid");
                            getClientUid.setAccessible(true);
                            int uid = (int) getClientUid.invoke(config);
                            if (uid > 10000) {
                                String[] pkgs = activity.getPackageManager().getPackagesForUid(uid);
                                if (pkgs != null && pkgs.length > 0) {
                                    ApplicationInfo ai = activity.getPackageManager().getApplicationInfo(pkgs[0], 0);
                                    CharSequence label = activity.getPackageManager().getApplicationLabel(ai);
                                    if (label != null && label.length() > 0) {
                                        return label.toString();
                                    }
                                }
                            }
                        } catch (Throwable ignored) {}
                    }
                }
            } catch (Throwable ignored) {}
        }
        return "Audio Playing";
    }

    private void buildMediaWidget(ActiveMediaInfo info) {
        LinearLayout widget = new LinearLayout(activity);
        widget.setOrientation(LinearLayout.HORIZONTAL);
        widget.setGravity(Gravity.CENTER_VERTICAL);
        widget.setPadding(dp(12), dp(10), dp(12), dp(10));
        widget.setBackground(surface(0x28FFFFFF, 18, 0x24FFFFFF, 1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(64));
        lp.topMargin = dp(10);
        widget.setLayoutParams(lp);

        FrameLayout iconBox = new FrameLayout(activity);
        iconBox.setBackground(surface(0x33FFFFFF, 12));
        ImageView note = new ImageView(activity);
        note.setImageResource(R.drawable.ic_music_note);
        note.setColorFilter(0xFFFF2D55);
        iconBox.addView(note, new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
        widget.addView(iconBox, new LinearLayout.LayoutParams(dp(38), dp(38)));

        LinearLayout texts = new LinearLayout(activity);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(dp(10), 0, dp(6), 0);

        TextView title = new TextView(activity);
        title.setText(info.title);
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(12);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setTypeface(UiFont.get(activity, R.string.font_medium));
        texts.addView(title);

        mediaSubtitleText = new TextView(activity);
        mediaSubtitleText.setText(info.subtitle);
        mediaSubtitleText.setTextColor(0x8AFFFFFF);
        mediaSubtitleText.setTextSize(10);
        mediaSubtitleText.setSingleLine(true);
        mediaSubtitleText.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(mediaSubtitleText);
        widget.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));

        LinearLayout controls = new LinearLayout(activity);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setGravity(Gravity.CENTER_VERTICAL);
        controls.addView(createButton(ID_PREV, 0, "⏮", 28));

        mediaPlayBtn = createButton(ID_PLAY, 0, info.isPlaying ? "❚❚" : "▶", 34);
        LinearLayout.LayoutParams playLp = new LinearLayout.LayoutParams(dp(34), dp(34));
        playLp.setMargins(dp(6), 0, dp(6), 0);
        mediaPlayBtn.setLayoutParams(playLp);
        controls.addView(mediaPlayBtn);

        controls.addView(createButton(ID_NEXT, 0, "⏭", 28));
        widget.addView(controls);
        panel.addView(widget);
    }

    private View createButton(int id, int iconRes, String text, int sizeDp) {
        FrameLayout btn = new FrameLayout(activity);
        btn.setId(id);
        btn.setFocusable(true);
        btn.setFocusableInTouchMode(true);
        btn.setClickable(true);
        btn.setBackground(surface(0x28FFFFFF, sizeDp / 2));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp));
        if (iconRes != 0) lp.setMargins(dp(10), 0, dp(10), 0);
        btn.setLayoutParams(lp);

        if (iconRes != 0) {
            ImageView icon = new ImageView(activity);
            icon.setImageResource(iconRes);
            icon.setColorFilter(0xFFFFFFFF);
            btn.addView(icon, new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
        } else {
            TextView tv = new TextView(activity);
            tv.setText(text);
            tv.setTextColor(0xFFFFFFFF);
            tv.setTextSize(13);
            tv.setGravity(Gravity.CENTER);
            btn.addView(tv, new FrameLayout.LayoutParams(-1, -1));
        }

        btn.setOnClickListener(this);
        btn.setOnFocusChangeListener(this);
        return btn;
    }

    @Override
    public void onClick(View v) {
        int id = v.getId();
        if (id == ID_DND) {
            AudioManager am = (AudioManager) activity.getSystemService(Context.AUDIO_SERVICE);
            if (am != null) {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_SHOW_UI);
                boolean muted = am.isStreamMute(AudioManager.STREAM_MUSIC) || am.getStreamVolume(AudioManager.STREAM_MUSIC) == 0;
                if (dndStatusText != null) dndStatusText.setText(muted ? "Muted" : "Sound On");
            }
            return;
        }
        if (id == ID_TIMER) {
            cycleSleepTimer();
            return;
        }
        if (id == ID_PREV || id == ID_NEXT) {
            if (activeMedia != null && activeMedia.controller != null) {
                if (id == ID_PREV) activeMedia.controller.getTransportControls().skipToPrevious();
                else activeMedia.controller.getTransportControls().skipToNext();
            } else {
                sendMediaKey(id == ID_PREV ? KeyEvent.KEYCODE_MEDIA_PREVIOUS : KeyEvent.KEYCODE_MEDIA_NEXT);
            }
            return;
        }
        if (id == ID_PLAY) {
            boolean willPlay = true;
            if (activeMedia != null && activeMedia.controller != null) {
                PlaybackState state = activeMedia.controller.getPlaybackState();
                if (state != null && state.getState() == PlaybackState.STATE_PLAYING) {
                    activeMedia.controller.getTransportControls().pause();
                    willPlay = false;
                } else {
                    activeMedia.controller.getTransportControls().play();
                    willPlay = true;
                }
            } else {
                sendMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
                AudioManager am = (AudioManager) activity.getSystemService(Context.AUDIO_SERVICE);
                willPlay = am != null && !am.isMusicActive();
            }
            TextView tv = (TextView) ((ViewGroup) mediaPlayBtn).getChildAt(0);
            if (tv != null) tv.setText(willPlay ? "❚❚" : "▶");
            if (mediaSubtitleText != null) {
                if (activeMedia != null && !TextUtils.isEmpty(activeMedia.subtitle)) {
                    mediaSubtitleText.setText(activeMedia.subtitle + (willPlay ? "" : " (Paused)"));
                } else {
                    mediaSubtitleText.setText(willPlay ? "Audio Playing" : "Paused");
                }
            }
            return;
        }
        close();
        if (id == ID_POWER) performSleep();
        else if (id == ID_AUDIO) activity.showBluetoothPanel();
        else if (id == ID_WIFI) activity.showNetworkPanel();
        else if (id == ID_INPUTS) activity.showInputs();
        else if (id == ID_STATS) activity.optimizeRam(true);
        else if (id == ID_SETTINGS) activity.openNativeSettings();
        else if (id == ID_APPS) activity.onLibraryRequested();
    }

    @Override
    public boolean onLongClick(View v) {
        if (v.getId() == ID_POWER) {
            close();
            performRestart();
            return true;
        }
        return false;
    }

    @Override
    public void onFocusChange(View v, boolean hasFocus) {
        v.animate().scaleX(hasFocus ? 1.05f : 1f).scaleY(hasFocus ? 1.05f : 1f)
                .setDuration(reducedMotion ? Motion.REDUCED_MS : 140).start();

        int id = v.getId();
        int radius = (id == ID_POWER || id == ID_AUDIO || id == ID_WIFI || id == ID_DND || id == ID_TIMER) ? 16 : 23;
        v.setBackground(surface(hasFocus ? 0x3DFFFFFF : 0x1EFFFFFF, radius,
                hasFocus ? 0xFFFFFFFF : 0x22FFFFFF, hasFocus ? 2 : 1));
    }

    private void performSleep() {
        if (HomeKeyService.sleep()) return;
        try {
            activity.startActivity(new Intent(activity, ClockActivity.class));
        } catch (Exception ignored) {}
    }

    private void performRestart() {
        try {
            activity.sendBroadcast(new Intent("android.intent.action.REBOOT").putExtra("nowait", 1));
        } catch (Exception ignored) {}
        try {
            activity.startActivity(new Intent(Settings.ACTION_DEVICE_INFO_SETTINGS));
        } catch (Exception ignored) {}
    }

    private void cycleSleepTimer() {
        int[] steps = {0, 15, 30, 60, 120};
        int next = 0;
        for (int s : steps) {
            if (s > activeSleepMinutes) { next = s; break; }
        }
        activeSleepMinutes = next;
        TIMER_HANDLER.removeCallbacksAndMessages(null);
        if (activeSleepMinutes > 0) {
            if (timerStatusText != null) timerStatusText.setText(activeSleepMinutes + " min");
            Toast.makeText(activity, "Sleep in " + activeSleepMinutes + "m", Toast.LENGTH_SHORT).show();
            TIMER_HANDLER.postDelayed(this, (long) activeSleepMinutes * 60000L);
        } else if (timerStatusText != null) {
            timerStatusText.setText("Off");
        }
    }

    private void sendMediaKey(int keyCode) {
        AudioManager am = (AudioManager) activity.getSystemService(Context.AUDIO_SERVICE);
        if (am == null) return;
        long eventTime = SystemClock.uptimeMillis();
        KeyEvent down = new KeyEvent(eventTime, eventTime, KeyEvent.ACTION_DOWN, keyCode, 0);
        KeyEvent up = new KeyEvent(eventTime, eventTime, KeyEvent.ACTION_UP, keyCode, 0);
        am.dispatchMediaKeyEvent(down);
        am.dispatchMediaKeyEvent(up);
    }

    private String getConnectedSsid() {
        try {
            WifiManager wm = (WifiManager) activity.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            WifiInfo info = wm != null ? wm.getConnectionInfo() : null;
            String ssid = info != null ? info.getSSID() : null;
            if (ssid != null && !ssid.equals("<unknown ssid>")) {
                return ssid.replace("\"", "").trim();
            }
        } catch (Exception ignored) {}
        return "Connected";
    }

    private GradientDrawable surface(int color, int radius) {
        return surface(color, radius, 0x18FFFFFF, 1);
    }

    private GradientDrawable surface(int color, int radius, int strokeColor, int strokeWidth) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radius));
        if (strokeWidth > 0) drawable.setStroke(dp(strokeWidth), strokeColor);
        return drawable;
    }

    private int dp(int value) {
        return Math.round(value * density);
    }
}
