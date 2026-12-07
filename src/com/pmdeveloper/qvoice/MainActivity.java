package com.pmdeveloper.qvoice;

import android.Manifest;
import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * QVoice MainActivity — Velvet Midnight & Pearl 3D Liquid Glass Studio,
 * OpenThai2.1-ASR-Edge ONNX Runtime (16KB aligned), Live Waveform Recorder,
 * Long-Meeting Pause Chunking & LINE Minutes PNG / Markdown Exporter.
 */
public class MainActivity extends Activity implements ProEntitlementManager.Listener {
    private static final String PREFS = "qvoice_ui_prefs";
    private static final String KEY_LIGHT = "theme_light";
    private static final int REQ_AUDIO_PERM = 901;
    private static final int REQ_PICK_WAV = 902;

    private static final int PAGE_STUDIO = 0;
    private static final int PAGE_LIBRARY = 1;

    private boolean lightTheme = false; // Dark Studio default for QVoice
    private int currentPage = PAGE_STUDIO;
    private String searchQuery = "";
    private boolean transcribing = false;
    private boolean preparingAudio = false;
    private boolean downloading = false;
    private int downloadPct = 0;
    private int recElapsedSec = 0;
    private String transcribeStatusText = "";

    private OpenThaiAsrEngine asrEngine;
    private VoiceRecorder recorder;
    private ProEntitlementManager proManager;
    private AdMobRewardedManager adMobManager;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final ExecutorService liveAsrExec = Executors.newSingleThreadExecutor();
    private final StringBuilder liveTranscriptBuf = new StringBuilder();

    private VoiceCanvasViews.StudioWaveformView waveformView;
    private TextView heroSubTv;
    private TextView heroStopLabelTv;
    private TextView bannerStatusTv;
    private TextView fabLabelTv;
    private ScrollView liveScroll;
    private TextView liveTranscriptTv;
    private LinearLayout libraryHost;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        lightTheme = getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_LIGHT, false);
        asrEngine = new OpenThaiAsrEngine(this);
        recorder = new VoiceRecorder();
        proManager = new ProEntitlementManager(this, this);
        if (!ProEntitlementManager.isPro(this)) {
            adMobManager = new AdMobRewardedManager(this);
        }

        applySystemBars();
        rebuildUi();
        handleIncomingIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleIncomingIntent(intent);
    }

    private void handleIncomingIntent(Intent intent) {
        if (intent != null && Intent.ACTION_SEND.equals(intent.getAction())) {
            Uri uri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
            if (uri != null) importAndTranscribeUri(uri);
        }
    }

    @Override
    protected void onDestroy() {
        if (recorder != null && recorder.isRecording()) recorder.stop();
        RecordingKeepAliveService.stop(this);
        if (proManager != null) proManager.destroy();
        final OpenThaiAsrEngine eng = asrEngine;
        asrEngine = null;
        if (eng != null) {
            new Thread(() -> {
                try { eng.close(); } catch (Throwable ignored) {}
            }, "qvoice-ort-close").start();
        }
        executor.shutdownNow();
        liveAsrExec.shutdownNow();
        super.onDestroy();
    }

    @Override public void onProStateChanged(boolean isPro) { runOnUiThread(this::rebuildUi); }
    @Override public void onBillingMessage(String msg) { runOnUiThread(() -> Toast.makeText(this, msg, Toast.LENGTH_LONG).show()); }

    private String t(String key) { return AppLang.t(this, key); }
    private String tf(String key, Object... args) { return AppLang.tf(this, key, args); }
    private int dp(int v) { return VoiceTheme.dp(this, v); }

    private void applySystemBars() {
        Window w = getWindow();
        if (w == null) return;
        int col = VoiceTheme.bg(lightTheme);
        w.setStatusBarColor(col);
        w.setNavigationBarColor(col);
        if (Build.VERSION.SDK_INT >= 23) {
            int flags = w.getDecorView().getSystemUiVisibility();
            if (lightTheme) flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            else flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            w.getDecorView().setSystemUiVisibility(flags);
        }
    }

    private void rebuildUi() {
        applySystemBars();
        waveformView = null;
        heroSubTv = null;
        bannerStatusTv = null;
        fabLabelTv = null;
        liveScroll = null;
        liveTranscriptTv = null;

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(VoiceTheme.bg(lightTheme));
        root.setFitsSystemWindows(true);
        root.setClipChildren(false);
        root.addView(new VoiceCanvasViews.Aurora3DBackdropView(this, lightTheme),
                new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout shell = new LinearLayout(this);
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.setClipChildren(false);
        shell.setClipToPadding(false);
        shell.setPadding(dp(16), dp(10), dp(16), dp(8));

        shell.addView(buildTopHeader());
        shell.addView(spaceV(10));

        if (downloading || transcribing || preparingAudio) {
            LinearLayout banner = new LinearLayout(this);
            banner.setOrientation(LinearLayout.HORIZONTAL);
            banner.setGravity(Gravity.CENTER_VERTICAL);
            banner.setBackground(VoiceTheme.amberBento(this, 16, lightTheme));
            banner.setElevation(dp(8));
            banner.setPadding(dp(14), dp(10), dp(14), dp(10));
            banner.addView(VoiceTheme.vectorIcon(this, R.drawable.ic_mic, 18, VoiceTheme.amberTxt(lightTheme)));
            banner.addView(spaceH(8));
            TextView st = new TextView(this);
            bannerStatusTv = st;
            st.setText(downloading
                    ? tf("Downloading OpenThai2.1... %d%%", downloadPct)
                    : (preparingAudio
                        ? t("Preparing audio...")
                        : (transcribeStatusText.isEmpty() ? t("Transcribing locally on CPU...") : transcribeStatusText)));
            st.setTextSize(13f);
            st.setTypeface(Typeface.DEFAULT_BOLD);
            st.setTextColor(VoiceTheme.amberTxt(lightTheme));
            banner.addView(st);
            shell.addView(banner);
            shell.addView(spaceV(10));
        }

        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipChildren(false);
        scroll.setClipToPadding(false);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setClipChildren(false);
        body.setClipToPadding(false);
        body.setPadding(dp(2), dp(2), dp(2), dp(102));

        if (currentPage == PAGE_STUDIO) buildStudioPage(body);
        else buildLibraryPage(body);

        scroll.addView(body);
        shell.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(shell, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        View dock = buildFloatingDock();
        FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.gravity = Gravity.BOTTOM;
        dlp.setMargins(dp(16), 0, dp(16), dp(12));
        root.addView(dock, dlp);

        setContentView(root);
    }

    private View buildTopHeader() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setClipChildren(false);

        FrameLayout logo = new FrameLayout(this);
        logo.setElevation(dp(8));
        ImageView logoImg = new ImageView(this);
        logoImg.setImageResource(R.drawable.ic_app_logo_3d);
        logoImg.setScaleType(ImageView.ScaleType.FIT_CENTER);
        logo.addView(logoImg, new FrameLayout.LayoutParams(dp(44), dp(44)));
        row.addView(logo, new LinearLayout.LayoutParams(dp(44), dp(44)));
        row.addView(spaceH(10));

        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView appTitle = new TextView(this);
        appTitle.setText("QVoice");
        appTitle.setTextSize(20f);
        appTitle.setTypeface(Typeface.DEFAULT_BOLD);
        appTitle.setTextColor(VoiceTheme.textPrimary(lightTheme));
        titles.addView(appTitle);

        boolean isPro = ProEntitlementManager.isPro(this);
        TextView quotaTv = new TextView(this);
        quotaTv.setText(isPro ? t("Pro Active") : tf("Free %d/5 today", DailyQuotaManager.getRemaining(this, false)));
        quotaTv.setTextSize(11.5f);
        quotaTv.setTextColor(isPro ? VoiceTheme.cyan(lightTheme) : VoiceTheme.textMuted(lightTheme));
        titles.addView(quotaTv);
        row.addView(titles);

        FrameLayout menuBtn = new FrameLayout(this);
        VoiceTheme.applyGlassDepth(menuBtn, 14, lightTheme, 8);
        VoiceTheme.attachPressScale(menuBtn);
        menuBtn.addView(VoiceTheme.vectorIcon(this, R.drawable.ic_menu, 20, VoiceTheme.textPrimary(lightTheme)),
                new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
        menuBtn.setClickable(true);
        menuBtn.setOnClickListener(v -> showMenuSheet());
        row.addView(menuBtn, new LinearLayout.LayoutParams(dp(48), dp(48)));
        return row;
    }

    private View buildFloatingDock() {
        FrameLayout container = new FrameLayout(this);
        container.setClipChildren(false);
        container.setClipToPadding(false);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackground(VoiceTheme.floatingDockBg(this, lightTheme));
        bar.setPadding(dp(8), dp(6), dp(8), dp(6));
        bar.setElevation(dp(12));
        if (Build.VERSION.SDK_INT >= 28) {
            int sc = lightTheme ? Color.parseColor("#3A6D28D9") : Color.parseColor("#77000000");
            bar.setOutlineAmbientShadowColor(sc);
            bar.setOutlineSpotShadowColor(sc);
        }

        bar.addView(dockTab(R.drawable.ic_mic, t("Studio"), currentPage == PAGE_STUDIO, () -> {
            if (currentPage != PAGE_STUDIO) { currentPage = PAGE_STUDIO; rebuildUi(); }
        }));
        bar.addView(spaceH(134));
        bar.addView(dockTab(R.drawable.ic_cards, t("Library"), currentPage == PAGE_LIBRARY, () -> {
            if (currentPage != PAGE_LIBRARY) { currentPage = PAGE_LIBRARY; rebuildUi(); }
        }));

        FrameLayout.LayoutParams barLp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(62));
        barLp.gravity = Gravity.BOTTOM;
        barLp.topMargin = dp(10);
        container.addView(bar, barLp);

        boolean rec = recorder.isRecording();
        LinearLayout fab = new LinearLayout(this);
        fab.setOrientation(LinearLayout.HORIZONTAL);
        fab.setGravity(Gravity.CENTER);
        fab.setBackground(rec ? VoiceTheme.solidPill(this, 24, VoiceTheme.ACCENT_ROSE) : VoiceTheme.luminousPill(this, 24));
        fab.setPadding(dp(18), 0, dp(18), 0);
        fab.setElevation(dp(14));
        fab.setClickable(true);
        VoiceTheme.attachPressScale(fab);
        fab.addView(VoiceTheme.vectorIcon(this, rec ? R.drawable.ic_stop : R.drawable.ic_mic, 18, Color.WHITE));
        fab.addView(spaceH(6));
        fabLabelTv = new TextView(this);
        int mins = recElapsedSec / 60, secs = recElapsedSec % 60;
        fabLabelTv.setText(rec ? tf("Stop %02d:%02d", mins, secs) : t("Record"));
        fabLabelTv.setTextSize(13f);
        fabLabelTv.setTypeface(Typeface.DEFAULT_BOLD);
        fabLabelTv.setTextColor(Color.WHITE);
        fab.addView(fabLabelTv);
        fab.setOnClickListener(v -> toggleRecording());

        FrameLayout.LayoutParams fabLp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48));
        fabLp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        container.addView(fab, fabLp);
        return container;
    }

    private View dockTab(int iconRes, String label, boolean active, Runnable onTap) {
        LinearLayout tab = new LinearLayout(this);
        tab.setOrientation(LinearLayout.VERTICAL);
        tab.setGravity(Gravity.CENTER);
        tab.setClickable(true);
        tab.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        int col = active ? VoiceTheme.cyan(lightTheme) : VoiceTheme.textMuted(lightTheme);

        ImageView iv = VoiceTheme.vectorIcon(this, iconRes, 20, col);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(20), dp(20));
        ilp.gravity = Gravity.CENTER_HORIZONTAL;
        tab.addView(iv, ilp);

        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(11f);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setGravity(Gravity.CENTER);
        tv.setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        tv.setTextColor(col);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.gravity = Gravity.CENTER_HORIZONTAL;
        tlp.topMargin = dp(2);
        tab.addView(tv, tlp);
        tab.setOnClickListener(v -> onTap.run());
        return tab;
    }

    private void buildStudioPage(LinearLayout parent) {
        boolean ready = asrEngine.isModelReady();

        // 1. Live 3D Studio Waveform Card
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setClipChildren(false);
        hero.setClipToPadding(false);
        VoiceTheme.applyGlassDepth(hero, 22, lightTheme, 12);
        hero.setPadding(dp(16), dp(14), dp(16), dp(16));

        LinearLayout statusRow = new LinearLayout(this);
        statusRow.setOrientation(LinearLayout.HORIZONTAL);
        statusRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView badge = new TextView(this);
        badge.setText(ready ? t("OpenThai2.1-ASR-Edge Ready (Offline 100%)") : t("AI ENGINE STATUS"));
        badge.setTextSize(11f);
        badge.setTypeface(Typeface.DEFAULT_BOLD);
        badge.setTextColor(ready ? VoiceTheme.ACCENT_MINT : VoiceTheme.cyan(lightTheme));
        badge.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        statusRow.addView(badge);

        if (!ready && !downloading) {
            TextView dlPill = new TextView(this);
            dlPill.setText("162 MB");
            dlPill.setTextSize(11f);
            dlPill.setTypeface(Typeface.DEFAULT_BOLD);
            dlPill.setTextColor(Color.WHITE);
            dlPill.setBackground(VoiceTheme.luminousPill(this, 12));
            VoiceTheme.applyButtonDepth(dlPill, true, lightTheme);
            dlPill.setPadding(dp(10), dp(4), dp(10), dp(4));
            dlPill.setOnClickListener(v -> startModelDownload());
            statusRow.addView(dlPill);
            statusRow.addView(spaceH(8));
        }

        FrameLayout gearBtn = new FrameLayout(this);
        gearBtn.setBackground(VoiceTheme.mutedPill(this, 11, lightTheme));
        VoiceTheme.applyButtonDepth(gearBtn, false, lightTheme);
        VoiceTheme.attachPressScale(gearBtn);
        gearBtn.addView(VoiceTheme.vectorIcon(this, R.drawable.ic_settings, 18, VoiceTheme.textPrimary(lightTheme)),
                new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER));
        gearBtn.setClickable(true);
        gearBtn.setOnClickListener(v -> showTranscriptionSettingsDialog());
        statusRow.addView(gearBtn, new LinearLayout.LayoutParams(dp(48), dp(48)));

        hero.addView(statusRow);
        hero.addView(spaceV(10));

        waveformView = new VoiceCanvasViews.StudioWaveformView(this);
        waveformView.setTheme(lightTheme);
        hero.addView(waveformView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(72)));
        hero.addView(spaceV(10));

        boolean rec = recorder.isRecording();
        if (rec && ready) {
            LinearLayout capBox = new LinearLayout(this);
            capBox.setOrientation(LinearLayout.VERTICAL);
            VoiceTheme.applyGlassDepth(capBox, 14, lightTheme, 4);
            capBox.setPadding(dp(12), dp(8), dp(12), dp(8));

            TextView capHdr = new TextView(this);
            capHdr.setText(t("LIVE CAPTION · ON-DEVICE"));
            capHdr.setTextSize(10.5f);
            capHdr.setTypeface(Typeface.DEFAULT_BOLD);
            capHdr.setTextColor(VoiceTheme.ACCENT_MINT);
            capBox.addView(capHdr);
            capBox.addView(spaceV(4));

            liveScroll = new ScrollView(this);
            liveScroll.setVerticalScrollBarEnabled(false);
            liveTranscriptTv = new TextView(this);
            String snap;
            synchronized (liveTranscriptBuf) { snap = liveTranscriptBuf.toString(); }
            liveTranscriptTv.setText(snap.isEmpty() ? t("Listening... speak near mic for live captions") : snap);
            liveTranscriptTv.setTextSize(13f);
            liveTranscriptTv.setLineSpacing(0f, 1.25f);
            liveTranscriptTv.setTextColor(VoiceTheme.textPrimary(lightTheme));
            liveScroll.addView(liveTranscriptTv);
            capBox.addView(liveScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(96)));
            if (!snap.isEmpty()) liveScroll.post(() -> liveScroll.fullScroll(View.FOCUS_DOWN));
            hero.addView(capBox);
            hero.addView(spaceV(10));
        }

        heroSubTv = new TextView(this);
        heroSubTv.setText(rec
                ? tf("Recording... %02d:%02d", recElapsedSec / 60, recElapsedSec % 60)
                : t("Tap Record or Import Audio to transcribe confidential meetings locally."));
        heroSubTv.setTextSize(12.5f);
        heroSubTv.setTextColor(VoiceTheme.textMuted(lightTheme));
        hero.addView(heroSubTv);
        hero.addView(spaceV(12));

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setClipChildren(false);
        btnRow.setClipToPadding(false);
        View heroRecBtn = actionButton(rec ? R.drawable.ic_stop : R.drawable.ic_mic,
                rec ? tf("Stop %02d:%02d", recElapsedSec / 60, recElapsedSec % 60) : t("Record"),
                true, v -> toggleRecording());
        heroStopLabelTv = (rec && heroRecBtn instanceof ViewGroup && ((ViewGroup) heroRecBtn).getChildCount() >= 3
                && ((ViewGroup) heroRecBtn).getChildAt(2) instanceof TextView)
                ? (TextView) ((ViewGroup) heroRecBtn).getChildAt(2) : null;
        btnRow.addView(heroRecBtn, new LinearLayout.LayoutParams(0, dp(48), 1.1f));
        btnRow.addView(spaceH(8));
        btnRow.addView(actionButton(R.drawable.ic_download, t("Import Audio"), false, v -> pickAudioFile()),
                new LinearLayout.LayoutParams(0, dp(48), 1f));
        hero.addView(btnRow);
        parent.addView(hero);
        parent.addView(spaceV(14));

        // 2. Recent Transcriptions (or 3D Mic Medallion Empty Card)
        List<VoiceModels.VoiceNote> notes = VoiceRepository.list(this);
        if (notes.isEmpty()) {
            LinearLayout empty = new LinearLayout(this);
            empty.setOrientation(LinearLayout.VERTICAL);
            empty.setGravity(Gravity.CENTER);
            VoiceTheme.applyGlassDepth(empty, 20, lightTheme, 9);
            empty.setPadding(dp(20), dp(26), dp(20), dp(26));

            ImageView mic3d = new ImageView(this);
            mic3d.setImageResource(R.drawable.ic_app_logo_3d);
            mic3d.setScaleType(ImageView.ScaleType.FIT_CENTER);
            empty.addView(mic3d, new LinearLayout.LayoutParams(dp(74), dp(74)));
            empty.addView(spaceV(10));

            TextView et = new TextView(this);
            et.setText(t("No recordings yet — tap + Record or Import Audio"));
            et.setTextSize(13.5f);
            et.setGravity(Gravity.CENTER);
            et.setTextColor(VoiceTheme.textMuted(lightTheme));
            empty.addView(et);
            parent.addView(empty);
        } else {
            for (int i = 0; i < Math.min(8, notes.size()); i++) {
                parent.addView(buildNoteCard(notes.get(i)));
                parent.addView(spaceV(9));
            }
        }
    }

    private void buildLibraryPage(LinearLayout parent) {
        LinearLayout searchCard = new LinearLayout(this);
        searchCard.setOrientation(LinearLayout.HORIZONTAL);
        searchCard.setGravity(Gravity.CENTER_VERTICAL);
        VoiceTheme.applyGlassDepth(searchCard, 16, lightTheme, 8);
        searchCard.setPadding(dp(12), dp(2), dp(12), dp(2));
        searchCard.addView(VoiceTheme.vectorIcon(this, R.drawable.ic_search, 18, VoiceTheme.textMuted(lightTheme)));
        searchCard.addView(spaceH(8));

        EditText searchEt = new EditText(this);
        searchEt.setHint(t("Search transcripts or action items..."));
        searchEt.setText(searchQuery);
        searchEt.setSingleLine(true);
        searchEt.setBackground(null);
        searchEt.setTextSize(13.5f);
        searchEt.setTextColor(VoiceTheme.textPrimary(lightTheme));
        searchEt.setHintTextColor(VoiceTheme.textMuted(lightTheme));
        searchEt.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {
                searchQuery = s.toString();
                refreshLibrary();
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        searchCard.addView(searchEt, new LinearLayout.LayoutParams(0, dp(42), 1f));
        parent.addView(searchCard);
        parent.addView(spaceV(12));

        libraryHost = new LinearLayout(this);
        libraryHost.setOrientation(LinearLayout.VERTICAL);
        libraryHost.setClipChildren(false);
        libraryHost.setClipToPadding(false);
        parent.addView(libraryHost);
        refreshLibrary();
    }

    private void refreshLibrary() {
        if (libraryHost == null) return;
        libraryHost.removeAllViews();
        List<VoiceModels.VoiceNote> notes = VoiceRepository.list(this);
        String q = searchQuery.trim().toLowerCase(Locale.US);
        int shown = 0;
        for (VoiceModels.VoiceNote n : notes) {
            if (!q.isEmpty() && !n.title.toLowerCase(Locale.US).contains(q)
                    && !n.transcript.toLowerCase(Locale.US).contains(q)) continue;
            libraryHost.addView(buildNoteCard(n));
            libraryHost.addView(spaceV(9));
            shown++;
        }
        if (shown == 0) {
            TextView empty = new TextView(this);
            empty.setText(t("No recordings yet — tap + Record or Import Audio"));
            empty.setTextSize(13.5f);
            empty.setGravity(Gravity.CENTER);
            empty.setTextColor(VoiceTheme.textMuted(lightTheme));
            empty.setPadding(dp(16), dp(28), dp(16), dp(28));
            libraryHost.addView(empty);
        }
    }

    private View buildNoteCard(VoiceModels.VoiceNote n) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        VoiceTheme.applyGlassDepth(card, 18, lightTheme, 9);
        VoiceTheme.attachPressScale(card);
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        card.setClickable(true);
        card.setOnClickListener(v -> showNoteModal(n));

        TextView ttl = new TextView(this);
        ttl.setText(n.title);
        ttl.setTextSize(15f);
        ttl.setTypeface(Typeface.DEFAULT_BOLD);
        ttl.setTextColor(VoiceTheme.textPrimary(lightTheme));
        ttl.setMaxLines(1);
        ttl.setEllipsize(TextUtils.TruncateAt.END);
        card.addView(ttl);

        TextView meta = new TextView(this);
        String durStr = AppLang.formatDuration(this, n.durationSec);
        meta.setText(n.speakerCount > 0
                ? tf("%d speakers · %s · %d actions", n.speakerCount, durStr, n.actionItems.size())
                : tf("%s · %d action items", durStr, n.actionItems.size()));
        meta.setTextSize(12f);
        meta.setTextColor(VoiceTheme.cyan(lightTheme));
        card.addView(meta);

        if (!n.transcript.isEmpty()) {
            card.addView(spaceV(4));
            TextView preview = new TextView(this);
            String shortPrev = n.transcript.length() > 180 ? n.transcript.substring(0, 179) + "…" : n.transcript;
            preview.setText(shortPrev);
            preview.setTextSize(12.5f);
            preview.setTextColor(VoiceTheme.textMuted(lightTheme));
            preview.setMaxLines(2);
            preview.setEllipsize(TextUtils.TruncateAt.END);
            card.addView(preview);
        }
        return card;
    }

    private void showNoteModal(VoiceModels.VoiceNote n) {
        Dialog dlg = new Dialog(this);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setBackground(VoiceTheme.modalSurface(this, 24, lightTheme));
        outer.setElevation(dp(18));
        outer.setPadding(dp(18), dp(18), dp(18), dp(18));

        TextView title = new TextView(this);
        title.setText(n.title);
        title.setTextSize(17.5f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(VoiceTheme.textPrimary(lightTheme));
        outer.addView(title);
        outer.addView(spaceV(8));

        final MediaPlayer[] mpRef = new MediaPlayer[1];
        final Handler uiTick = new Handler(Looper.getMainLooper());
        final Runnable[] tickRef = new Runnable[1];
        File audioFile = (n.audioPath != null && !n.audioPath.isEmpty()) ? new File(n.audioPath) : null;
        if (audioFile != null && audioFile.exists() && audioFile.length() > 44) {
            LinearLayout playerBar = new LinearLayout(this);
            playerBar.setOrientation(LinearLayout.HORIZONTAL);
            playerBar.setGravity(Gravity.CENTER_VERTICAL);
            playerBar.setBackground(VoiceTheme.modalInput(this, 14, lightTheme));
            playerBar.setPadding(dp(10), dp(6), dp(12), dp(6));

            FrameLayout playBtn = new FrameLayout(this);
            playBtn.setBackground(VoiceTheme.luminousPill(this, 24));
            ImageView playIcon = VoiceTheme.vectorIcon(this, R.drawable.ic_play, 18, Color.WHITE);
            playBtn.addView(playIcon, new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER));
            playerBar.addView(playBtn, new LinearLayout.LayoutParams(dp(48), dp(48)));
            playerBar.addView(spaceH(8));

            SeekBar seek = new SeekBar(this);
            ColorStateList violetTint = ColorStateList.valueOf(VoiceTheme.ACCENT_VIOLET);
            seek.setThumbTintList(violetTint);
            seek.setProgressTintList(violetTint);
            playerBar.addView(seek, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            playerBar.addView(spaceH(6));

            TextView timeTv = new TextView(this);
            timeTv.setText("00:00 / " + fmtMmSs(n.durationSec));
            timeTv.setTextSize(11f);
            timeTv.setTextColor(VoiceTheme.textMuted(lightTheme));
            playerBar.addView(timeTv);

            try {
                MediaPlayer mp = new MediaPlayer();
                mp.setDataSource(audioFile.getAbsolutePath());
                mp.prepare();
                mpRef[0] = mp;
                int totalMs = Math.max(1000, mp.getDuration());
                seek.setMax(totalMs);
                timeTv.setText("00:00 / " + fmtMmSs(totalMs / 1000));

                tickRef[0] = new Runnable() {
                    @Override public void run() {
                        MediaPlayer p = mpRef[0];
                        if (p == null) return;
                        try {
                            int posMs = p.getCurrentPosition();
                            seek.setProgress(posMs);
                            timeTv.setText(fmtMmSs(posMs / 1000) + " / " + fmtMmSs(totalMs / 1000));
                            if (p.isPlaying()) uiTick.postDelayed(this, 250);
                        } catch (Throwable ignored) {}
                    }
                };
                mp.setOnCompletionListener(p -> {
                    playIcon.setImageResource(R.drawable.ic_play);
                    seek.setProgress(0);
                    timeTv.setText("00:00 / " + fmtMmSs(totalMs / 1000));
                });
                seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                    @Override public void onProgressChanged(SeekBar sb, int prog, boolean fromUser) {
                        if (fromUser && mpRef[0] != null) {
                            try { mpRef[0].seekTo(prog); timeTv.setText(fmtMmSs(prog / 1000) + " / " + fmtMmSs(totalMs / 1000)); } catch (Throwable ignored) {}
                        }
                    }
                    @Override public void onStartTrackingTouch(SeekBar sb) {}
                    @Override public void onStopTrackingTouch(SeekBar sb) {}
                });
                playBtn.setOnClickListener(v -> {
                    MediaPlayer p = mpRef[0];
                    if (p == null) return;
                    if (p.isPlaying()) {
                        p.pause();
                        playIcon.setImageResource(R.drawable.ic_play);
                    } else {
                        p.start();
                        playIcon.setImageResource(R.drawable.ic_pause);
                        uiTick.post(tickRef[0]);
                    }
                });
            } catch (Throwable ignored) {}

            outer.addView(playerBar);
            outer.addView(spaceV(8));
        }

        dlg.setOnDismissListener(d -> {
            if (tickRef[0] != null) uiTick.removeCallbacks(tickRef[0]);
            if (mpRef[0] != null) {
                try { if (mpRef[0].isPlaying()) mpRef[0].stop(); } catch (Throwable ignored) {}
                try { mpRef[0].release(); } catch (Throwable ignored) {}
                mpRef[0] = null;
            }
        });

        ScrollView sv = new ScrollView(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);

        if (!n.keywords.isEmpty()) {
            TextView kh = new TextView(this);
            kh.setText(t("KEYWORDS"));
            kh.setTextSize(11f);
            kh.setTypeface(Typeface.DEFAULT_BOLD);
            kh.setTextColor(VoiceTheme.ACCENT_MINT);
            content.addView(kh);
            content.addView(spaceV(6));

            android.widget.HorizontalScrollView hsv = new android.widget.HorizontalScrollView(this);
            hsv.setHorizontalScrollBarEnabled(false);
            LinearLayout chips = new LinearLayout(this);
            chips.setOrientation(LinearLayout.HORIZONTAL);
            for (int i = 0; i < n.keywords.size(); i++) {
                TextView chip = new TextView(this);
                chip.setText(n.keywords.get(i));
                chip.setTextSize(11.5f);
                chip.setTypeface(Typeface.DEFAULT_BOLD);
                chip.setTextColor(VoiceTheme.textPrimary(lightTheme));
                chip.setBackground(VoiceTheme.modalInput(this, 12, lightTheme));
                chip.setPadding(dp(10), dp(5), dp(10), dp(5));
                chips.addView(chip);
                if (i + 1 < n.keywords.size()) chips.addView(spaceH(6));
            }
            hsv.addView(chips);
            content.addView(hsv);
            content.addView(spaceV(10));
        }

        if (!n.summaryBullets.isEmpty()) {
            TextView sh = new TextView(this);
            sh.setText(t("KEY SUMMARY"));
            sh.setTextSize(11f);
            sh.setTypeface(Typeface.DEFAULT_BOLD);
            sh.setTextColor(VoiceTheme.ACCENT_MINT);
            content.addView(sh);
            content.addView(spaceV(4));
            for (String b : n.summaryBullets) {
                TextView row = new TextView(this);
                row.setText("• " + b);
                row.setTextSize(12.5f);
                row.setTextColor(VoiceTheme.textMuted(lightTheme));
                content.addView(row);
                content.addView(spaceV(2));
            }
            content.addView(spaceV(8));
        }

        if (!n.actionItems.isEmpty()) {
            TextView ah = new TextView(this);
            ah.setText(t("ACTION ITEMS"));
            ah.setTextSize(11f);
            ah.setTypeface(Typeface.DEFAULT_BOLD);
            ah.setTextColor(VoiceTheme.cyan(lightTheme));
            content.addView(ah);
            content.addView(spaceV(4));
            for (String a : n.actionItems) {
                TextView row = new TextView(this);
                row.setText("• " + a);
                row.setTextSize(13f);
                row.setTextColor(VoiceTheme.textPrimary(lightTheme));
                content.addView(row);
            }
            content.addView(spaceV(10));
        }

        TextView th = new TextView(this);
        th.setText(t("FULL TRANSCRIPT"));
        th.setTextSize(11f);
        th.setTypeface(Typeface.DEFAULT_BOLD);
        th.setTextColor(VoiceTheme.primary(lightTheme));
        content.addView(th);
        content.addView(spaceV(4));

        LinearLayout box = new LinearLayout(this);
        box.setBackground(VoiceTheme.modalInput(this, 14, lightTheme));
        box.setPadding(dp(12), dp(10), dp(12), dp(10));
        TextView txtTv = new TextView(this);
        txtTv.setText(n.transcript.isEmpty() ? "-" : n.transcript);
        txtTv.setTextSize(13.5f);
        txtTv.setTextColor(VoiceTheme.textPrimary(lightTheme));
        box.addView(txtTv);
        content.addView(box);

        sv.addView(content);
        outer.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        outer.addView(spaceV(10));

        outer.addView(actionButton(R.drawable.ic_share, t("Share Minutes (LINE)"), true, v -> shareMinutesPng(n)));
        outer.addView(spaceV(8));

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        row2.setClipChildren(false);
        row2.setClipToPadding(false);
        row2.addView(actionButton(R.drawable.ic_doc, t("Export .docx"), false, v -> shareDocx(n)),
                new LinearLayout.LayoutParams(0, dp(48), 1f));
        row2.addView(spaceH(8));
        row2.addView(actionButton(R.drawable.ic_book, t("Export .md"), false, v -> shareMarkdown(n)),
                new LinearLayout.LayoutParams(0, dp(48), 1f));
        outer.addView(row2);
        outer.addView(spaceV(8));

        LinearLayout row3 = new LinearLayout(this);
        row3.setOrientation(LinearLayout.HORIZONTAL);
        row3.setClipChildren(false);
        row3.setClipToPadding(false);
        row3.addView(actionButton(R.drawable.ic_cards, t("Copy Text"), false, v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("Transcript", n.transcript));
            Toast.makeText(this, t("Copied!"), Toast.LENGTH_SHORT).show();
        }), new LinearLayout.LayoutParams(0, dp(48), 1f));
        row3.addView(spaceH(8));
        row3.addView(actionButton(R.drawable.ic_edit, t("Edit Text"), false, v -> {
            dlg.dismiss();
            showEditNoteDialog(n);
        }), new LinearLayout.LayoutParams(0, dp(48), 1f));
        outer.addView(row3);
        outer.addView(spaceV(8));

        LinearLayout row4 = new LinearLayout(this);
        row4.setOrientation(LinearLayout.HORIZONTAL);
        row4.setClipChildren(false);
        row4.setClipToPadding(false);
        if (n.speakerCount > 0) {
            row4.addView(actionButton(R.drawable.ic_mic, t("Rename Speakers"), false, v -> {
                dlg.dismiss();
                showRenameSpeakersDialog(n);
            }), new LinearLayout.LayoutParams(0, dp(48), 1f));
            row4.addView(spaceH(8));
        }
        row4.addView(actionButton(R.drawable.ic_close, t("Delete"), false, v -> {
            VoiceRepository.delete(this, n.id);
            dlg.dismiss();
            rebuildUi();
        }), new LinearLayout.LayoutParams(0, dp(48), 1f));
        outer.addView(row4);

        dlg.setContentView(outer);
        styleModalWindow(dlg, 395);
        int maxH = Math.round(getResources().getDisplayMetrics().heightPixels * 0.85f);
        sv.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.min(maxH - dp(265), dp(300))));
        dlg.show();
    }

    private static String fmtMmSs(int totalSec) {
        if (totalSec < 0) totalSec = 0;
        return String.format(Locale.US, "%02d:%02d", totalSec / 60, totalSec % 60);
    }

    private void showEditNoteDialog(VoiceModels.VoiceNote n) {
        Dialog dlg = new Dialog(this);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(VoiceTheme.modalSurface(this, 24, lightTheme));
        box.setElevation(dp(18));
        box.setPadding(dp(18), dp(18), dp(18), dp(18));

        TextView ttl = new TextView(this);
        ttl.setText(t("Edit Title & Transcript"));
        ttl.setTextSize(16.5f);
        ttl.setTypeface(Typeface.DEFAULT_BOLD);
        ttl.setTextColor(VoiceTheme.textPrimary(lightTheme));
        box.addView(ttl);
        box.addView(spaceV(10));

        TextView tLbl = new TextView(this);
        tLbl.setText(t("Title"));
        tLbl.setTextSize(11f);
        tLbl.setTypeface(Typeface.DEFAULT_BOLD);
        tLbl.setTextColor(VoiceTheme.cyan(lightTheme));
        box.addView(tLbl);
        box.addView(spaceV(4));

        EditText titleEt = new EditText(this);
        titleEt.setText(n.title);
        titleEt.setSingleLine(true);
        titleEt.setBackground(VoiceTheme.modalInput(this, 12, lightTheme));
        titleEt.setPadding(dp(12), dp(8), dp(12), dp(8));
        titleEt.setTextSize(14f);
        titleEt.setTextColor(VoiceTheme.textPrimary(lightTheme));
        box.addView(titleEt);
        box.addView(spaceV(10));

        TextView bodyLbl = new TextView(this);
        bodyLbl.setText(t("FULL TRANSCRIPT"));
        bodyLbl.setTextSize(11f);
        bodyLbl.setTypeface(Typeface.DEFAULT_BOLD);
        bodyLbl.setTextColor(VoiceTheme.primary(lightTheme));
        box.addView(bodyLbl);
        box.addView(spaceV(4));

        EditText bodyEt = new EditText(this);
        bodyEt.setText(n.transcript);
        bodyEt.setGravity(Gravity.TOP | Gravity.START);
        bodyEt.setMinLines(6);
        bodyEt.setMaxLines(12);
        bodyEt.setBackground(VoiceTheme.modalInput(this, 12, lightTheme));
        bodyEt.setPadding(dp(12), dp(10), dp(12), dp(10));
        bodyEt.setTextSize(13.5f);
        bodyEt.setTextColor(VoiceTheme.textPrimary(lightTheme));
        box.addView(bodyEt, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(220)));
        box.addView(spaceV(12));

        box.addView(actionButton(R.drawable.ic_save, t("Save Changes"), true, v -> {
            VoiceModels.VoiceNote saved = MeetingAnalyzer.rebuildEditedNote(
                    n, titleEt.getText().toString(), bodyEt.getText().toString(),
                    VoicePrefs.isSummaryEnabled(this), VoicePrefs.isFilterFillersEnabled(this));
            VoiceRepository.upsert(this, saved);
            dlg.dismiss();
            rebuildUi();
            Toast.makeText(this, t("Saved!"), Toast.LENGTH_SHORT).show();
            showNoteModal(saved);
        }));
        box.addView(spaceV(8));
        box.addView(actionButton(R.drawable.ic_close, t("Cancel"), false, v -> {
            dlg.dismiss();
            showNoteModal(n);
        }));
        dlg.setContentView(box);
        styleModalWindow(dlg, 390);
        dlg.show();
    }

    private void showRenameSpeakersDialog(VoiceModels.VoiceNote n) {
        Dialog dlg = new Dialog(this);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(VoiceTheme.modalSurface(this, 24, lightTheme));
        box.setElevation(dp(18));
        box.setPadding(dp(18), dp(18), dp(18), dp(18));

        TextView ttl = new TextView(this);
        ttl.setText(t("Rename Speakers"));
        ttl.setTextSize(16.5f);
        ttl.setTypeface(Typeface.DEFAULT_BOLD);
        ttl.setTextColor(VoiceTheme.textPrimary(lightTheme));
        box.addView(ttl);
        box.addView(spaceV(10));

        int count = Math.min(6, Math.max(1, n.speakerCount));
        EditText[] inputs = new EditText[count];
        for (int i = 1; i <= count; i++) {
            EditText et = new EditText(this);
            et.setHint(tf("Speaker %d", i) + " (" + t("Custom name...") + ")");
            et.setSingleLine(true);
            et.setBackground(VoiceTheme.modalInput(this, 12, lightTheme));
            et.setPadding(dp(12), dp(8), dp(12), dp(8));
            et.setTextSize(13.5f);
            et.setTextColor(VoiceTheme.textPrimary(lightTheme));
            et.setHintTextColor(VoiceTheme.textMuted(lightTheme));
            inputs[i - 1] = et;
            box.addView(et);
            box.addView(spaceV(8));
        }

        box.addView(actionButton(R.drawable.ic_save, t("Save Names"), true, v -> {
            String updatedTxt = n.transcript;
            List<String> updatedSum = new ArrayList<>(n.summaryBullets);
            List<String> updatedAct = new ArrayList<>(n.actionItems);
            for (int i = 1; i <= count; i++) {
                String custom = inputs[i - 1].getText().toString().trim();
                if (custom.isEmpty()) continue;
                String pat = "(?:ผู้พูด|Speaker)\\s+" + i + ":";
                String rep = custom + ":";
                updatedTxt = updatedTxt.replaceAll(pat, java.util.regex.Matcher.quoteReplacement(rep));
                for (int j = 0; j < updatedSum.size(); j++) {
                    updatedSum.set(j, updatedSum.get(j).replaceAll(pat, java.util.regex.Matcher.quoteReplacement(rep)));
                }
                for (int j = 0; j < updatedAct.size(); j++) {
                    updatedAct.set(j, updatedAct.get(j).replaceAll(pat, java.util.regex.Matcher.quoteReplacement(rep)));
                }
            }
            VoiceModels.VoiceNote saved = new VoiceModels.VoiceNote(
                    n.id, n.title, n.audioPath, n.durationSec, updatedTxt, updatedSum, updatedAct,
                    n.keywords, n.speakerCount, n.createdAt);
            VoiceRepository.upsert(this, saved);
            dlg.dismiss();
            rebuildUi();
            Toast.makeText(this, t("Speakers updated!"), Toast.LENGTH_SHORT).show();
            showNoteModal(saved);
        }));
        box.addView(spaceV(8));
        box.addView(actionButton(R.drawable.ic_close, t("Cancel"), false, v -> {
            dlg.dismiss();
            showNoteModal(n);
        }));
        dlg.setContentView(box);
        styleModalWindow(dlg, 370);
        dlg.show();
    }

    private void showMenuSheet() {
        Dialog dlg = new Dialog(this);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setBackground(VoiceTheme.modalSurface(this, 24, lightTheme));
        sheet.setElevation(dp(18));
        sheet.setPadding(dp(18), dp(16), dp(18), dp(18));

        TextView title = new TextView(this);
        title.setText(t("More & Settings"));
        title.setTextSize(16.5f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(VoiceTheme.textPrimary(lightTheme));
        sheet.addView(title);
        sheet.addView(spaceV(12));

        sheet.addView(actionButton(R.drawable.ic_theme_moon,
                lightTheme ? t("Switch to Midnight Violet Studio") : t("Switch to Pearl Glass Light"), false, v -> {
                    lightTheme = !lightTheme;
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_LIGHT, lightTheme).apply();
                    dlg.dismiss();
                    rebuildUi();
                }));
        sheet.addView(spaceV(8));

        sheet.addView(actionButton(R.drawable.ic_language,
                AppLang.isThai(this) ? t("ภาษา: ไทย -> English") : t("Language: English -> ไทย"), false, v -> {
                    AppLang.toggle(this);
                    dlg.dismiss();
                    rebuildUi();
                }));
        sheet.addView(spaceV(8));

        boolean asrOk = asrEngine.isModelReady();
        boolean spkOk = asrEngine.isSpeakerModelReady();
        String modelBtnLabel = !asrOk
                ? t("Install / Refresh AI Model (162 MB)")
                : (!spkOk ? t("Upgrade Speakers (+28 MB)") : t("OpenThai2.1-ASR-Edge Ready (Offline 100%)"));
        sheet.addView(actionButton(R.drawable.ic_download, modelBtnLabel,
                !asrOk || !spkOk, v -> { dlg.dismiss(); startModelDownload(); }));
        sheet.addView(spaceV(8));

        boolean isPro = ProEntitlementManager.isPro(this);
        String price = ProEntitlementManager.getDisplayPrice(this);
        if (!isPro) {
            sheet.addView(actionButton(R.drawable.ic_play, t("Watch Ad for +2 Free Credits"), false, v -> {
                dlg.dismiss();
                if (adMobManager == null) adMobManager = new AdMobRewardedManager(this);
                adMobManager.showRewardedAd(this, () -> {
                    DailyQuotaManager.grantBonus(this, 2);
                    rebuildUi();
                    Toast.makeText(this, t("Earned +2 free credits!"), Toast.LENGTH_LONG).show();
                }, msg -> Toast.makeText(this, msg, Toast.LENGTH_SHORT).show());
            }));
            sheet.addView(spaceV(8));
        }
        sheet.addView(actionButton(R.drawable.ic_crown,
                isPro ? t("QVoice Pro Active (Unlimited)") : tf("Unlock QVoice Pro (%s Lifetime)", price),
                !isPro, v -> { dlg.dismiss(); if (!isPro) showProPaywallDialog(); }));
        sheet.addView(spaceV(8));

        sheet.addView(actionButton(R.drawable.ic_crown, t("Restore Purchase"), false, v -> {
            dlg.dismiss();
            proManager.restorePurchases();
        }));
        sheet.addView(spaceV(12));

        LinearLayout engineCard = new LinearLayout(this);
        engineCard.setOrientation(LinearLayout.VERTICAL);
        engineCard.setBackground(VoiceTheme.modalInput(this, 14, lightTheme));
        engineCard.setPadding(dp(12), dp(10), dp(12), dp(10));
        TextView eh = new TextView(this);
        eh.setText(t("AI ENGINE STATUS"));
        eh.setTextSize(12.5f);
        eh.setTypeface(Typeface.DEFAULT_BOLD);
        eh.setTextColor(VoiceTheme.textPrimary(lightTheme));
        engineCard.addView(eh);
        TextView eb = new TextView(this);
        eb.setText(t("Audio & transcripts never leave your phone. Download runs directly from iApp OpenThai HuggingFace."));
        eb.setTextSize(11.5f);
        eb.setTextColor(VoiceTheme.textMuted(lightTheme));
        engineCard.addView(eb);
        sheet.addView(engineCard);

        dlg.setContentView(sheet);
        styleModalWindow(dlg, 385);
        dlg.show();
    }

    private void showProPaywallDialog() {
        Dialog dlg = new Dialog(this);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(VoiceTheme.modalSurface(this, 24, lightTheme));
        box.setElevation(dp(18));
        box.setPadding(dp(18), dp(18), dp(18), dp(18));

        String price = ProEntitlementManager.getDisplayPrice(this);
        TextView title = new TextView(this);
        title.setText(tf("Unlock QVoice Pro (%s · One-Time)", price));
        title.setTextSize(17.5f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(VoiceTheme.textPrimary(lightTheme));
        box.addView(title);
        box.addView(spaceV(6));

        TextView sub = new TextView(this);
        sub.setText(t("Private boardroom AI on CPU — unlimited meeting transcriptions, LINE summary cards & Markdown reports with zero monthly fees."));
        sub.setTextSize(13f);
        sub.setTextColor(VoiceTheme.textMuted(lightTheme));
        box.addView(sub);
        box.addView(spaceV(12));

        String[] perks = {
                t("Unlimited offline OpenThai2.1 CPU speech-to-text"),
                t("Long-meeting pause chunking (<0.5 GB RAM)"),
                t("100% private audio — zero cloud uploads, zero subscriptions")
        };
        for (String pk : perks) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(VoiceTheme.vectorIcon(this, R.drawable.ic_check, 16, VoiceTheme.cyan(lightTheme)));
            row.addView(spaceH(8));
            TextView tv = new TextView(this);
            tv.setText(pk);
            tv.setTextSize(13f);
            tv.setTextColor(VoiceTheme.textPrimary(lightTheme));
            row.addView(tv);
            box.addView(row);
            box.addView(spaceV(6));
        }

        box.addView(spaceV(8));
        box.addView(actionButton(R.drawable.ic_play, t("Watch Ad for +2 Free Credits"), false, v -> {
            dlg.dismiss();
            if (adMobManager == null) adMobManager = new AdMobRewardedManager(this);
            adMobManager.showRewardedAd(this, () -> {
                DailyQuotaManager.grantBonus(this, 2);
                rebuildUi();
                Toast.makeText(this, t("Earned +2 free credits!"), Toast.LENGTH_LONG).show();
            }, msg -> Toast.makeText(this, msg, Toast.LENGTH_SHORT).show());
        }));
        box.addView(spaceV(8));
        box.addView(actionButton(R.drawable.ic_crown, tf("Buy Lifetime Pro (%s)", price), true, v -> {
            dlg.dismiss();
            proManager.launchPurchase();
        }));
        box.addView(spaceV(8));
        box.addView(actionButton(R.drawable.ic_close, t("Close"), false, v -> dlg.dismiss()));

        dlg.setContentView(box);
        styleModalWindow(dlg, 385);
        dlg.show();
    }

    private void showDownloadConfirmDialog(Runnable afterConfirm) {
        Dialog dlg = new Dialog(this);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(VoiceTheme.modalSurface(this, 24, lightTheme));
        box.setElevation(dp(18));
        box.setPadding(dp(18), dp(18), dp(18), dp(18));

        TextView tv = new TextView(this);
        tv.setText(t("Download required to run offline transcription (OpenThai2.1-ASR-Edge, 162 MB). Download now?"));
        tv.setTextSize(14f);
        tv.setTextColor(VoiceTheme.textPrimary(lightTheme));
        box.addView(tv);
        box.addView(spaceV(14));

        box.addView(actionButton(R.drawable.ic_download, t("Download Now"), true, v -> {
            dlg.dismiss();
            startModelDownload(afterConfirm);
        }));
        box.addView(spaceV(8));
        box.addView(actionButton(R.drawable.ic_close, t("Cancel"), false, v -> dlg.dismiss()));
        dlg.setContentView(box);
        styleModalWindow(dlg, 370);
        dlg.show();
    }

    private void startModelDownload() { startModelDownload(null); }

    private void startModelDownload(Runnable onReady) {
        if (downloading) return;
        downloading = true;
        downloadPct = 0;
        rebuildUi();
        executor.execute(() -> {
            try {
                asrEngine.downloadModels((pct, stage) -> runOnUiThread(() -> {
                    downloadPct = pct;
                    rebuildUi();
                }));
                runOnUiThread(() -> {
                    downloading = false;
                    rebuildUi();
                    Toast.makeText(this, t("AI model downloaded and ready!"), Toast.LENGTH_LONG).show();
                    if (onReady != null) onReady.run();
                });
            } catch (Throwable e) {
                runOnUiThread(() -> {
                    downloading = false;
                    rebuildUi();
                    Toast.makeText(this, tf("Download failed: %s", e.getMessage()), Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void toggleRecording() {
        if (recorder.isRecording()) {
            File wav = recorder.stop();
            RecordingKeepAliveService.stop(this);
            int dur = Math.max(1, recElapsedSec);
            recElapsedSec = 0;
            if (waveformView != null) waveformView.resetIdle();
            if (wav != null && wav.exists()) {
                if (asrEngine.isModelReady()) {
                    transcribing = true;
                    transcribeStatusText = t("Transcribing locally on CPU...");
                    rebuildUi();
                    final boolean pro = ProEntitlementManager.isPro(this);
                    liveAsrExec.execute(() -> {
                        String finalTxt;
                        synchronized (liveTranscriptBuf) {
                            finalTxt = liveTranscriptBuf.toString().trim();
                        }
                        if (!finalTxt.isEmpty()) {
                            if (!DailyQuotaManager.canTranscribe(this, pro)) {
                                runOnUiThread(() -> {
                                    transcribing = false;
                                    transcribeStatusText = "";
                                    rebuildUi();
                                    Toast.makeText(this, t("Daily free limit (5/5) reached — Unlock Pro for unlimited transcriptions"), Toast.LENGTH_LONG).show();
                                    showProPaywallDialog();
                                });
                                return;
                            }
                            VoiceModels.VoiceNote note = MeetingAnalyzer.buildNote(
                                    wav.getAbsolutePath(), dur, finalTxt,
                                    VoicePrefs.isSummaryEnabled(this),
                                    VoicePrefs.isFilterFillersEnabled(this));
                            VoiceRepository.upsert(this, note);
                            DailyQuotaManager.consumeOne(this, pro);
                            runOnUiThread(() -> {
                                transcribing = false;
                                transcribeStatusText = "";
                                rebuildUi();
                                showNoteModal(note);
                            });
                        } else {
                            runOnUiThread(() -> {
                                transcribing = false;
                                transcribeStatusText = "";
                                transcribeWavFile(wav, dur);
                            });
                        }
                    });
                } else {
                    VoiceModels.VoiceNote rawNote = MeetingAnalyzer.buildNote(wav.getAbsolutePath(), dur, "");
                    VoiceRepository.upsert(this, rawNote);
                    rebuildUi();
                    Toast.makeText(this, t("Recording saved (tap Download Model to transcribe offline)"), Toast.LENGTH_LONG).show();
                    showDownloadConfirmDialog(() -> transcribeWavFile(wav, dur));
                }
            } else {
                rebuildUi();
            }
            return;
        }

        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            if (Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{ Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS }, REQ_AUDIO_PERM);
            } else {
                requestPermissions(new String[]{ Manifest.permission.RECORD_AUDIO }, REQ_AUDIO_PERM);
            }
            return;
        }
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                && !getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("notif_asked", false)) {
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean("notif_asked", true).apply();
            requestPermissions(new String[]{ Manifest.permission.POST_NOTIFICATIONS }, REQ_AUDIO_PERM + 1);
        }
        recElapsedSec = 0;
        synchronized (liveTranscriptBuf) { liveTranscriptBuf.setLength(0); }
        final boolean sepSpeakers = VoicePrefs.isSeparateSpeakersEnabled(this);
        final SpeakerDiarizer.DiarizationSession liveSpkSession = sepSpeakers ? asrEngine.createDiarizationSession() : null;
        VoiceRecorder.SegmentListener segListener = asrEngine.isModelReady()
                ? (pcm16k, startSec) -> liveAsrExec.execute(() -> {
                    try {
                        OpenThaiAsrEngine.LiveResult res = asrEngine.transcribeLiveSegment(pcm16k, liveSpkSession, sepSpeakers);
                        if (res.text != null && !res.text.isEmpty()) {
                            String line = OpenThaiAsrEngine.formatSpeakerLine(this, startSec, res.speakerId, res.text);
                            String snapshot;
                            synchronized (liveTranscriptBuf) {
                                if (liveTranscriptBuf.length() > 0) liveTranscriptBuf.append("\n\n");
                                liveTranscriptBuf.append(line);
                                snapshot = liveTranscriptBuf.toString();
                            }
                            runOnUiThread(() -> {
                                if (liveTranscriptTv != null) {
                                    liveTranscriptTv.setText(snapshot);
                                    if (liveScroll != null) liveScroll.post(() -> liveScroll.fullScroll(View.FOCUS_DOWN));
                                }
                            });
                        }
                    } catch (Throwable t) {
                        Log.e("QVoiceAI", "live seg error", t);
                    }
                })
                : null;
        recorder.start(this, (rms, sec) -> runOnUiThread(() -> {
            recElapsedSec = sec;
            if (waveformView != null) waveformView.pushLevel(rms);
            String txt = tf("Stop %02d:%02d", sec / 60, sec % 60);
            if (fabLabelTv != null) fabLabelTv.setText(txt);
            if (heroStopLabelTv != null) heroStopLabelTv.setText(txt);
            if (heroSubTv != null) heroSubTv.setText(tf("Recording... %02d:%02d", sec / 60, sec % 60));
        }), segListener);
        RecordingKeepAliveService.start(this);
        rebuildUi();
    }

    private void pickAudioFile() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("audio/*");
        startActivityForResult(i, REQ_PICK_WAV);
    }

    @Override
    public void onRequestPermissionsResult(int rc, String[] perms, int[] res) {
        if (rc == REQ_AUDIO_PERM) {
            if (res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED) toggleRecording();
            else Toast.makeText(this, t("Microphone permission is required to record"), Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int rc, int resCode, Intent data) {
        if (resCode == RESULT_OK && rc == REQ_PICK_WAV && data != null && data.getData() != null) {
            importAndTranscribeUri(data.getData());
        }
    }

    private void importAndTranscribeUri(Uri uri) {
        preparingAudio = true;
        rebuildUi();
        executor.execute(() -> {
            try {
                long td0 = System.currentTimeMillis();
                File dir = new File(getFilesDir(), "recordings");
                if (!dir.exists()) dir.mkdirs();
                File dst = new File(dir, "imp_" + System.currentTimeMillis() + ".wav");
                AudioDecoder.decodeTo16kMonoWav(this, uri, dst);
                VoiceRecorder.WavInfo wavInfo = VoiceRecorder.inspectWav(dst);
                int realDurSec = Math.max(1, wavInfo.durationSec);
                long decodeMs = System.currentTimeMillis() - td0;
                Log.i("QVoiceBench", "DECODE_DONE durSec=" + realDurSec + " decodeMs=" + decodeMs);
                runOnUiThread(() -> {
                    preparingAudio = false;
                    if (asrEngine.isModelReady()) transcribeWavFile(dst, realDurSec);
                    else {
                        rebuildUi();
                        showDownloadConfirmDialog(() -> transcribeWavFile(dst, realDurSec));
                    }
                });
            } catch (Throwable e) {
                Log.e("QVoiceAI", "import error", e);
                runOnUiThread(() -> {
                    preparingAudio = false;
                    rebuildUi();
                    Toast.makeText(this, tf("Import failed: %s", e.getMessage()), Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void transcribeWavFile(File wav, int fallbackSec) {
        boolean pro = ProEntitlementManager.isPro(this);
        if (!DailyQuotaManager.canTranscribe(this, pro)) {
            Toast.makeText(this, t("Daily free limit (5/5) reached — Unlock Pro for unlimited transcriptions"), Toast.LENGTH_LONG).show();
            showProPaywallDialog();
            return;
        }
        transcribing = true;
        transcribeStatusText = tf("Transcribing %d%% (%d/%d)...", 0, 0, 1);
        rebuildUi();
        executor.execute(() -> {
            try {
                VoiceRecorder.WavInfo wavInfo = VoiceRecorder.inspectWav(wav);
                int sec = wavInfo.durationSec > 0 ? wavInfo.durationSec : fallbackSec;
                long t0 = System.currentTimeMillis();
                boolean sepSpeakers = VoicePrefs.isSeparateSpeakersEnabled(this);
                String text = asrEngine.transcribeWavStreaming(wav, sepSpeakers, (chunkIdx, totalChunks, pct, elapsedMs) ->
                        runOnUiThread(() -> {
                            transcribeStatusText = tf("Transcribing %d%% (%d/%d)...", pct, chunkIdx, totalChunks);
                            if (bannerStatusTv != null) bannerStatusTv.setText(transcribeStatusText);
                            if (heroSubTv != null) heroSubTv.setText(transcribeStatusText);
                        }));
                long dtMs = System.currentTimeMillis() - t0;
                Log.i("QVoiceBench", String.format(Locale.US, "ASR_DONE durSec=%d elapsedMs=%d xRT=%.2f chars=%d sample=%s",
                        sec, dtMs, (sec * 1000.0) / Math.max(1L, dtMs), text.length(),
                        text.substring(0, Math.min(120, text.length())).replace('\n', ' ')));
                VoiceModels.VoiceNote note = MeetingAnalyzer.buildNote(
                        wav.getAbsolutePath(), sec, text,
                        VoicePrefs.isSummaryEnabled(this),
                        VoicePrefs.isFilterFillersEnabled(this));
                VoiceRepository.upsert(this, note);
                DailyQuotaManager.consumeOne(this, pro);
                runOnUiThread(() -> {
                    transcribing = false;
                    transcribeStatusText = "";
                    rebuildUi();
                    showNoteModal(note);
                });
            } catch (Throwable t) {
                Log.e("QVoiceAI", "transcribe error", t);
                runOnUiThread(() -> {
                    transcribing = false;
                    transcribeStatusText = "";
                    rebuildUi();
                    Toast.makeText(this, tf("Transcription failed: %s", t.getMessage()), Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void shareMinutesPng(VoiceModels.VoiceNote n) {
        executor.execute(() -> {
            try {
                File png = VoiceCardExporter.exportMinutesPng(this, n);
                Uri u = VoiceShareProvider.getUriForFile(png);
                runOnUiThread(() -> startActivity(Intent.createChooser(
                        new Intent(Intent.ACTION_SEND).setType("image/png")
                                .putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                        t("Share Minutes (LINE)"))));
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, tf("Export failed: %s", e.getMessage()), Toast.LENGTH_LONG).show());
            }
        });
    }

    private void shareDocx(VoiceModels.VoiceNote n) {
        executor.execute(() -> {
            try {
                File docx = new File(VoiceShareProvider.getSharedDir(this),
                        "QVoice_Minutes_" + System.currentTimeMillis() + ".docx");
                VoiceDocxExporter.writeDocxToFile(docx, n, AppLang.isThai(this));
                Uri u = VoiceShareProvider.getUriForFile(docx);
                runOnUiThread(() -> startActivity(Intent.createChooser(
                        new Intent(Intent.ACTION_SEND)
                                .setType("application/vnd.openxmlformats-officedocument.wordprocessingml.document")
                                .putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                        t("Export .docx"))));
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, tf("Export failed: %s", e.getMessage()), Toast.LENGTH_LONG).show());
            }
        });
    }

    private void showTranscriptionSettingsDialog() {
        Dialog dlg = new Dialog(this);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(VoiceTheme.modalSurface(this, 24, lightTheme));
        box.setElevation(dp(18));
        box.setPadding(dp(18), dp(18), dp(18), dp(18));

        TextView ttl = new TextView(this);
        ttl.setText(t("Transcription Settings"));
        ttl.setTextSize(17f);
        ttl.setTypeface(Typeface.DEFAULT_BOLD);
        ttl.setTextColor(VoiceTheme.textPrimary(lightTheme));
        box.addView(ttl);
        box.addView(spaceV(4));

        TextView sub = new TextView(this);
        sub.setText(t("Turn off to keep every spoken word as plain text"));
        sub.setTextSize(12f);
        sub.setTextColor(VoiceTheme.textMuted(lightTheme));
        box.addView(sub);
        box.addView(spaceV(12));

        box.addView(buildSettingSwitchRow(t("Summary & Keywords"),
                VoicePrefs.isSummaryEnabled(this), v -> VoicePrefs.setSummaryEnabled(this, v)));
        box.addView(spaceV(8));
        box.addView(buildSettingSwitchRow(t("Remove Filler Words"),
                VoicePrefs.isFilterFillersEnabled(this), v -> VoicePrefs.setFilterFillersEnabled(this, v)));
        box.addView(spaceV(8));
        box.addView(buildSettingSwitchRow(t("Separate Speakers"),
                VoicePrefs.isSeparateSpeakersEnabled(this), v -> VoicePrefs.setSeparateSpeakersEnabled(this, v)));
        box.addView(spaceV(14));

        box.addView(actionButton(R.drawable.ic_check, t("Done"), true, v -> dlg.dismiss()));
        dlg.setContentView(box);
        styleModalWindow(dlg, 375);
        dlg.show();
    }

    private View buildSettingSwitchRow(String label, boolean checked, java.util.function.Consumer<Boolean> onToggle) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(VoiceTheme.modalInput(this, 14, lightTheme));
        row.setPadding(dp(14), dp(10), dp(12), dp(10));

        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(13.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(VoiceTheme.textPrimary(lightTheme));
        row.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(spaceH(8));

        Switch sw = new Switch(this);
        sw.setChecked(checked);
        sw.setOnCheckedChangeListener((btn, isChecked) -> onToggle.accept(isChecked));
        row.addView(sw);
        return row;
    }

    private void shareMarkdown(VoiceModels.VoiceNote n) {
        executor.execute(() -> {
            try {
                File md = new File(VoiceShareProvider.getSharedDir(this), "QVoice_Minutes_" + System.currentTimeMillis() + ".md");
                try (FileOutputStream fos = new FileOutputStream(md)) {
                    fos.write(MeetingAnalyzer.toMarkdown(n).getBytes(StandardCharsets.UTF_8));
                    fos.flush();
                }
                Uri u = VoiceShareProvider.getUriForFile(md);
                runOnUiThread(() -> startActivity(Intent.createChooser(
                        new Intent(Intent.ACTION_SEND).setType("text/markdown")
                                .putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                        t("Export .md"))));
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, tf("Export failed: %s", e.getMessage()), Toast.LENGTH_LONG).show());
            }
        });
    }

    private View actionButton(int iconRes, String label, boolean primary, View.OnClickListener click) {
        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.HORIZONTAL);
        b.setGravity(Gravity.CENTER);
        b.setBackground(primary ? VoiceTheme.luminousPill(this, 22) : VoiceTheme.mutedPill(this, 22, lightTheme));
        VoiceTheme.applyButtonDepth(b, primary, lightTheme);
        b.setPadding(dp(12), dp(10), dp(12), dp(10));
        b.setClickable(true);
        VoiceTheme.attachPressScale(b);
        b.addView(VoiceTheme.vectorIcon(this, iconRes, 17, primary ? Color.WHITE : VoiceTheme.textPrimary(lightTheme)));
        b.addView(spaceH(7));
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(13f);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(primary ? Color.WHITE : VoiceTheme.textPrimary(lightTheme));
        b.addView(tv);
        b.setOnClickListener(click);
        return b;
    }

    private void styleModalWindow(Dialog dlg, int maxWidthDp) {
        Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(0.76f);
            if (Build.VERSION.SDK_INT >= 31) w.setBackgroundBlurRadius(dp(22));
            int screenW = getResources().getDisplayMetrics().widthPixels;
            w.setLayout(Math.min(screenW - dp(24), dp(maxWidthDp)), ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }

    private View spaceH(int dpVal) { View v = new View(this); v.setLayoutParams(new LinearLayout.LayoutParams(dp(dpVal), 1)); return v; }
    private View spaceV(int dpVal) { View v = new View(this); v.setLayoutParams(new LinearLayout.LayoutParams(1, dp(dpVal))); return v; }
}
