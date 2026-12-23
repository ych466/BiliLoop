package com.bililoop.app;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.pm.ApplicationInfo;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.webkit.JavascriptInterface;
import android.webkit.JsResult;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import androidx.annotation.OptIn;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.datasource.cache.CacheDataSource;
import androidx.media3.datasource.cache.CacheWriter;
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor;
import androidx.media3.datasource.cache.SimpleCache;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.source.MergingMediaSource;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;
import androidx.media3.extractor.DefaultExtractorsFactory;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.ui.PlayerView;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final String TAG = "BiliLoop";
    private static final String UA = "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36";

    private LoopEngine engine;
    private LocalHttpServer server;
    private ExperimentManager experiment;
    private WebView webView;
    private ExoPlayer player;
    private PlayerView playerView;
    private final ExecutorService playbackNetwork = Executors.newSingleThreadExecutor();
    private final ExecutorService preloadNetwork = Executors.newSingleThreadExecutor();
    private SimpleCache mediaCache;
    private final ConcurrentHashMap<String, JSONObject> prefetchedUrls = new ConcurrentHashMap<>();
    private volatile long preloadGeneration = 0;
    private volatile CacheWriter preloadVideoWriter = null;
    private volatile CacheWriter preloadAudioWriter = null;
    private String preloadKey = "";
    private static final int REQUEST_CONTEXT_EXPORT = 7301;
    private static final int REQUEST_CONTEXT_IMPORT = 7302;
    private static final int MAX_CONTEXT_BYTES = 16 * 1024 * 1024;
    private String pendingContextExport = null;
    private static final long PRELOAD_VIDEO_BYTES = 2_500_000L;
    private static final long PRELOAD_AUDIO_BYTES = 600_000L;
    private long playSeq = 0;
    private String currentBvid = "";
    private long currentCid = 0;
    private String currentSource = "";
    private boolean fallbackTried = false;
    private boolean pausedByOverlay = false;
    private boolean pausedByLifecycle = false;
    private boolean firstReadyNotified = false;
    private boolean landscapeFullscreen = false;
    private int savedSystemUiVisibility = 0;
    private final Handler progressHandler = new Handler(Looper.getMainLooper());
    private final Runnable progressTicker = new Runnable() {
        @Override public void run() {
            try {
                if (player != null && player.isPlaying()) {
                    notifyJs("progress", String.valueOf(player.getCurrentPosition()));
                }
            } catch (Exception ignored) {}
            progressHandler.postDelayed(this, 250);
        }
    };

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Window window = getWindow();
        window.setStatusBarColor(Color.parseColor("#09090D"));
        window.setNavigationBarColor(Color.parseColor("#09090D"));
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        try {
            mediaCache = new SimpleCache(new File(getCacheDir(), "media-cache"),
                    new LeastRecentlyUsedCacheEvictor(256L * 1024 * 1024));
        } catch (Exception e) {
            Log.w(TAG, "media cache unavailable: " + e.getMessage());
            mediaCache = null;
        }

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        playerView = new PlayerView(this);
        playerView.setUseController(false);
        playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT);
        playerView.setShutterBackgroundColor(Color.BLACK);
        playerView.setKeepContentOnPlayerReset(true);
        playerView.setBackgroundColor(Color.BLACK);
        root.addView(playerView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        player = new ExoPlayer.Builder(this).build();
        playerView.setPlayer(player);
        player.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true);
        player.addListener(new Player.Listener() {
            @Override public void onPlaybackStateChanged(int state) {
                if (state == Player.STATE_READY && !firstReadyNotified) {
                    firstReadyNotified = true;
                    Log.i(TAG, "videoReady bvid=" + currentBvid);
                    notifyJs("ready", currentBvid);
                }
                if (state == Player.STATE_ENDED) {
                    notifyJs("ended", currentBvid == null ? "" : currentBvid);
                }
            }
            @Override public void onIsPlayingChanged(boolean isPlaying) {
                notifyJs("playing", isPlaying ? "1" : "0");
            }
            @Override public void onVideoSizeChanged(VideoSize videoSize) {
                int w = videoSize.width, h = videoSize.height;
                if (videoSize.unappliedRotationDegrees == 90 || videoSize.unappliedRotationDegrees == 270) {
                    int tmp = w; w = h; h = tmp;
                }
                if (w > 0 && h > 0) {
                    Log.i(TAG, "videoSize " + w + "x" + h + " bvid=" + currentBvid);
                    notifyJs("videoSize", w + "x" + h);
                }
            }
            @Override public void onPlayerError(PlaybackException error) {
                Log.w(TAG, "player error: " + error.getErrorCodeName() + " " + error.getMessage());
                final long seq = playSeq;
                if ("dash".equals(currentSource) && !fallbackTried) {
                    retryWithProgressive(seq);
                } else {
                    notifyJs("error", "视频加载失败：" + (error.getMessage() == null ? error.getErrorCodeName() : error.getMessage()));
                }
            }
        });
        progressHandler.postDelayed(progressTicker, 300);

        webView = new WebView(this);
        webView.setBackgroundColor(Color.TRANSPARENT);
        webView.setVerticalScrollBarEnabled(false);
        webView.setHorizontalScrollBarEnabled(false);
        webView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setMediaPlaybackRequiresUserGesture(false);
        ws.setAllowFileAccess(false);
        ws.setAllowContentAccess(false);
        ws.setSupportMultipleWindows(false);
        ws.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        ws.setUserAgentString(UA);
        webView.addJavascriptInterface(new PlayerBridge(), "BiliApp");
        // Without a WebChromeClient, window.confirm() in the bundled UI is
        // silently treated as cancelled on some Android WebView versions.
        webView.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onJsAlert(WebView view, String url, String message, JsResult result) {
                new AlertDialog.Builder(MainActivity.this)
                        .setMessage(message)
                        .setPositiveButton(android.R.string.ok, (d, w) -> result.confirm())
                        .setOnCancelListener(d -> result.cancel())
                        .show();
                return true;
            }
            @Override public boolean onJsConfirm(WebView view, String url, String message, JsResult result) {
                new AlertDialog.Builder(MainActivity.this)
                        .setMessage(message)
                        .setPositiveButton(android.R.string.ok, (d, w) -> result.confirm())
                        .setNegativeButton(android.R.string.cancel, (d, w) -> result.cancel())
                        .setOnCancelListener(d -> result.cancel())
                        .show();
                return true;
            }
        });
        if ((getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0)
            WebView.setWebContentsDebuggingEnabled(true);
        webView.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri u = request.getUrl();
                return !(u != null && "127.0.0.1".equals(u.getHost()));
            }
        });
        root.addView(webView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(root);

        try {
            engine = new LoopEngine(new java.io.File(getFilesDir(), "BiliLoop"));
            experiment = new ExperimentManager(this, engine);
            server = new LocalHttpServer(getAssets(), engine, experiment, new UpdateChecker(this));
            server.start();
            Log.i(TAG, "LOCAL_URL=" + server.accessUrl());
            webView.loadUrl(server.accessUrl());
            experiment.onAppStart();
        } catch (Exception e) {
            Log.e(TAG, "startup failed", e);
            String html = "<html><body style='background:#09090d;color:#fff;font-family:sans-serif;padding:36px'>" +
                    "<h2>BiliLoop 启动失败</h2><p>" + escapeHtml(e.getMessage()) + "</p></body></html>";
            webView.loadData(html, "text/html; charset=utf-8", "utf-8");
        }
    }

    @Override
    public void onBackPressed() {
        if (webView == null) { super.onBackPressed(); return; }
        // evaluateJavascript JSON-encodes the return value; a JS string 'true'
        // comes back as "\"true\"". Return a boolean and accept both forms.
        webView.evaluateJavascript("!!(window.onAndroidBack && window.onAndroidBack())", value -> {
            if (value == null || !value.contains("true")) finish();
        });
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (landscapeFullscreen) applyImmersive(true);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && landscapeFullscreen) applyImmersive(true);
    }

    private void applyImmersive(boolean on) {
        View decor = getWindow().getDecorView();
        if (on) {
            decor.setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        } else {
            decor.setSystemUiVisibility(savedSystemUiVisibility);
        }
    }

    private void enterLandscapeFullscreen() {
        runOnUiThread(() -> {
            if (landscapeFullscreen || isFinishing() || isDestroyed()) return;
            savedSystemUiVisibility = getWindow().getDecorView().getSystemUiVisibility();
            landscapeFullscreen = true;
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
            applyImmersive(true);
            Log.i(TAG, "landscapeFullscreen on");
        });
    }

    private void exitLandscapeFullscreen() {
        runOnUiThread(() -> {
            if (!landscapeFullscreen || isFinishing() || isDestroyed()) return;
            landscapeFullscreen = false;
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
            applyImmersive(false);
            Log.i(TAG, "landscapeFullscreen off");
        });
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (player != null && player.getPlayWhenReady()) {
            pausedByLifecycle = true;
            player.setPlayWhenReady(false);
        }
        if (webView != null) webView.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (webView != null) webView.onResume();
        if (experiment != null) experiment.onAppForeground();
        if (pausedByLifecycle && player != null) {
            pausedByLifecycle = false;
            if (player.getPlaybackState() != Player.STATE_IDLE && player.getPlaybackState() != Player.STATE_ENDED)
                player.setPlayWhenReady(true);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_CONTEXT_EXPORT) {
            String content = pendingContextExport;
            pendingContextExport = null;
            if (resultCode != RESULT_OK || data == null || data.getData() == null) {
                notifyContextResult(false, "已取消导出。");
                return;
            }
            try (OutputStream out = getContentResolver().openOutputStream(data.getData(), "wt")) {
                if (out == null) throw new java.io.IOException("无法打开导出文件");
                out.write((content == null ? "" : content).getBytes(StandardCharsets.UTF_8));
                out.flush();
                notifyContextResult(true, "上下文已导出到所选文件。");
            } catch (Exception e) {
                Log.w(TAG, "context export failed", e);
                notifyContextResult(false, "导出失败：" + (e.getMessage() == null ? e.toString() : e.getMessage()));
            }
            return;
        }
        if (requestCode == REQUEST_CONTEXT_IMPORT) {
            if (resultCode != RESULT_OK || data == null || data.getData() == null) {
                notifyContextResult(false, "已取消导入。");
                return;
            }
            try (InputStream in = getContentResolver().openInputStream(data.getData())) {
                if (in == null) throw new java.io.IOException("无法打开所选文件");
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n, total = 0;
                while ((n = in.read(buf)) > 0) {
                    total += n;
                    if (total > MAX_CONTEXT_BYTES) throw new java.io.IOException("上下文文件过大（上限 16MB）");
                    bytes.write(buf, 0, n);
                }
                String text = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
                if (webView == null) return;
                webView.evaluateJavascript("window.onContextImportText && window.onContextImportText(" +
                        JSONObject.quote(text) + ")", null);
            } catch (Exception e) {
                Log.w(TAG, "context import read failed", e);
                notifyContextResult(false, "读取失败：" + (e.getMessage() == null ? e.toString() : e.getMessage()));
            }
        }
    }

    private void notifyContextResult(boolean ok, String message) {
        if (webView == null) return;
        try {
            webView.evaluateJavascript("window.onContextTransferResult && window.onContextTransferResult(" +
                    (ok ? "true" : "false") + "," + JSONObject.quote(message == null ? "" : message) + ")", null);
        } catch (Exception ignored) {}
    }

    @Override
    protected void onDestroy() {
        try { progressHandler.removeCallbacks(progressTicker); } catch (Exception ignored) {}
        try { preloadGeneration++; } catch (Exception ignored) {}
        try { if (preloadVideoWriter != null) preloadVideoWriter.cancel(); } catch (Exception ignored) {}
        try { if (preloadAudioWriter != null) preloadAudioWriter.cancel(); } catch (Exception ignored) {}
        try { if (player != null) player.release(); } catch (Exception ignored) {}
        try { if (webView != null) { webView.removeJavascriptInterface("BiliApp"); webView.destroy(); } } catch (Exception ignored) {}
        try { playbackNetwork.shutdownNow(); } catch (Exception ignored) {}
        try { preloadNetwork.shutdownNow(); } catch (Exception ignored) {}
        try { if (mediaCache != null) mediaCache.release(); } catch (Exception ignored) {}
        try { if (server != null) server.stop(); } catch (Exception ignored) {}
        super.onDestroy();
    }

    private void notifyJs(String event, String message) {
        if (webView == null) return;
        runOnUiThread(() -> {
            try {
                String js = "window.__onNativeVideoEvent && window.__onNativeVideoEvent(" +
                        JSONObject.quote(event) + "," + JSONObject.quote(message == null ? "" : message) + ")";
                webView.evaluateJavascript(js, null);
            } catch (Exception ignored) {}
        });
    }

    private static String escapeHtml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private DefaultHttpDataSource.Factory newHttpFactory() {
        String cookie = engine.bili().cookieHeader();
        Map<String, String> headers = new HashMap<>();
        headers.put("Referer", "https://www.bilibili.com/");
        headers.put("Origin", "https://www.bilibili.com");
        if (!cookie.isEmpty()) headers.put("Cookie", cookie);
        return new DefaultHttpDataSource.Factory()
                .setUserAgent(UA)
                .setConnectTimeoutMs(15000)
                .setReadTimeoutMs(30000)
                .setAllowCrossProtocolRedirects(true)
                .setDefaultRequestProperties(headers);
    }

    private CacheDataSource.Factory newCacheFactory() {
        return new CacheDataSource.Factory()
                .setCache(mediaCache)
                .setUpstreamDataSourceFactory(newHttpFactory())
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR);
    }

    /** Called by JS for the next slide while the current one is playing. */
    private void requestPreload(String bvid, long cid) {
        if (bvid == null || cid <= 0) return;
        bvid = bvid.trim();
        if (bvid.isEmpty() || bvid.equals(currentBvid)) return;
        final String key = bvid + "|" + cid;
        if (key.equals(preloadKey)) return;
        preloadKey = key;
        final long token = ++preloadGeneration;
        CacheWriter vw = preloadVideoWriter;
        if (vw != null) try { vw.cancel(); } catch (Exception ignored) {}
        CacheWriter aw = preloadAudioWriter;
        if (aw != null) try { aw.cancel(); } catch (Exception ignored) {}
        final String preloadBvid = bvid;
        final long preloadCid = cid;
        preloadNetwork.execute(() -> preloadNext(token, key, preloadBvid, preloadCid));
    }

    /**
     * Resolve the next video's streams immediately (including the CDN mirror
     * probe), then fill the first ~2.5 MB of video and 600 KB of audio into
     * Media3's cache. The next playNative() reuses the exact signed URLs and
     * CacheDataSource reads the buffered opening straight from disk.
     */
    private void preloadNext(long token, String key, String bvid, long cid) {
        try {
            JSONObject urls = engine.bili().playUrls(bvid, cid);
            if (token != preloadGeneration) return;
            prefetchedUrls.put(key, urls);
            // Do NOT clear the whole map when a newer preload starts: playNative
            // reads the entry on a background thread, and the next-slide preload
            // can start on the UI thread before that read. Keep a small bounded
            // set instead (only when it grows past a handful).
            if (prefetchedUrls.size() > 12) {
                for (String oldKey : prefetchedUrls.keySet()) {
                    if (!key.equals(oldKey)) prefetchedUrls.remove(oldKey);
                }
            }
            Log.i(TAG, "preload urls ready bvid=" + bvid + " source=" + urls.optString("source", ""));
            if (mediaCache == null) return;
            String videoUrl = urls.optString("videoUrl", "");
            String audioUrl = urls.optString("audioUrl", "");
            CacheDataSource.Factory cf = newCacheFactory();
            if (!videoUrl.isEmpty()) {
                CacheDataSource ds = cf.createDataSourceForDownloading();
                CacheWriter writer = null;
                try {
                    writer = new CacheWriter(ds, new DataSpec.Builder().setUri(videoUrl)
                            .setLength(PRELOAD_VIDEO_BYTES).build(), null, null);
                    preloadVideoWriter = writer;
                    writer.cache();
                    Log.i(TAG, "preload video buffered bvid=" + bvid);
                } catch (Exception e) {
                    Log.w(TAG, "preload video cache: " + e.getMessage());
                } finally {
                    if (preloadVideoWriter == writer) preloadVideoWriter = null;
                    try { ds.close(); } catch (Exception ignored) {}
                }
            }
            if (token != preloadGeneration) return;
            if (!audioUrl.isEmpty()) {
                CacheDataSource ds = cf.createDataSourceForDownloading();
                CacheWriter writer = null;
                try {
                    writer = new CacheWriter(ds, new DataSpec.Builder().setUri(audioUrl)
                            .setLength(PRELOAD_AUDIO_BYTES).build(), null, null);
                    preloadAudioWriter = writer;
                    writer.cache();
                    Log.i(TAG, "preload audio buffered bvid=" + bvid);
                } catch (Exception e) {
                    Log.w(TAG, "preload audio cache: " + e.getMessage());
                } finally {
                    if (preloadAudioWriter == writer) preloadAudioWriter = null;
                    try { ds.close(); } catch (Exception ignored) {}
                }
            }
            if (token == preloadGeneration) Log.i(TAG, "preload buffers done bvid=" + bvid);
        } catch (Exception e) {
            if (token == preloadGeneration) Log.w(TAG, "preload failed bvid=" + bvid + " " + e.getMessage());
        }
    }

    private void playNative(String bvid, long cid, long aid) {
        if (bvid == null || bvid.trim().isEmpty()) return;
        bvid = bvid.trim();
        if (bvid.equals(currentBvid) && player != null &&
                player.getPlaybackState() != Player.STATE_IDLE &&
                player.getPlaybackState() != Player.STATE_ENDED) {
            pausedByOverlay = false;
            player.setPlayWhenReady(true);
            return;
        }
        currentBvid = bvid;
        currentCid = cid;
        currentSource = "";
        fallbackTried = false;
        firstReadyNotified = false;
        pausedByOverlay = false;
        final long seq = ++playSeq;
        final String requestBvid = bvid;
        final long requestCid = cid;
        final String prefetchKey = bvid + "|" + cid;
        if (player != null) { player.stop(); player.clearMediaItems(); }
        notifyJs("loading", bvid);
        playbackNetwork.execute(() -> {
            try {
                JSONObject urls = prefetchedUrls.remove(prefetchKey);
                if (urls != null) {
                    Log.i(TAG, "playurl preload hit bvid=" + requestBvid);
                } else {
                    urls = engine.bili().playUrls(requestBvid, requestCid);
                }
                final JSONObject resolvedUrls = urls;
                runOnUiThread(() -> {
                    if (seq != playSeq || isFinishing() || isDestroyed()) return;
                    try { startNativePlayback(resolvedUrls); }
                    catch (Exception e) {
                        Log.w(TAG, "startNativePlayback: " + e);
                        notifyJs("error", "播放器启动失败：" + e.getMessage());
                    }
                });
            } catch (Exception e) {
                Log.w(TAG, "playUrls: " + e.getMessage());
                runOnUiThread(() -> { if (seq == playSeq) notifyJs("error", e.getMessage() == null ? "视频地址解析失败" : e.getMessage()); });
            }
        });
    }

    @OptIn(markerClass = UnstableApi.class)
    private void startNativePlayback(JSONObject urls) {
        String videoUrl = urls.optString("videoUrl", "");
        String audioUrl = urls.optString("audioUrl", "");
        currentSource = urls.optString("source", "progressive");
        if (videoUrl == null || videoUrl.isEmpty()) throw new IllegalArgumentException("无可用视频地址");
        DataSource.Factory http = mediaCache == null ? newHttpFactory() : newCacheFactory();
        DefaultExtractorsFactory extractors = new DefaultExtractorsFactory().setConstantBitrateSeekingEnabled(true);
        ProgressiveMediaSource.Factory sourceFactory = new ProgressiveMediaSource.Factory(http, extractors);
        MediaSource videoSource = sourceFactory.createMediaSource(MediaItem.fromUri(Uri.parse(videoUrl)));
        MediaSource source = videoSource;
        if (audioUrl != null && !audioUrl.isEmpty()) {
            MediaSource audioSource = sourceFactory.createMediaSource(MediaItem.fromUri(Uri.parse(audioUrl)));
            source = new MergingMediaSource(videoSource, audioSource);
        }
        firstReadyNotified = false;
        player.stop();
        player.clearMediaItems();
        player.setPlaybackSpeed(1f);
        player.setMediaSource(source);
        player.prepare();
        player.setPlayWhenReady(true);
    }

    private void retryWithProgressive(long seq) {
        if (fallbackTried) return;
        fallbackTried = true;
        notifyJs("loading", currentBvid);
        final String bvid = currentBvid;
        final long cid = currentCid;
        playbackNetwork.execute(() -> {
            try {
                JSONObject urls = engine.bili().progressivePlayUrl(bvid, cid);
                runOnUiThread(() -> {
                    if (seq != playSeq || isFinishing() || isDestroyed()) return;
                    try {
                        startNativePlayback(urls);
                        notifyJs("fallback", "已切换至兼容画质");
                    } catch (Exception e) {
                        notifyJs("error", "兼容播放失败：" + e.getMessage());
                    }
                });
            } catch (Exception e) {
                Log.w(TAG, "fallback progressive: " + e.getMessage());
                notifyJs("error", "高清与兼容播放均失败：" + (e.getMessage() == null ? "未知错误" : e.getMessage()));
            }
        });
    }

    private void pauseNative() {
        if (player == null) return;
        runOnUiThread(() -> {
            if (player.getPlayWhenReady()) {
                pausedByOverlay = true;
                player.setPlayWhenReady(false);
                Log.i(TAG, "paused bvid=" + currentBvid);
            }
        });
    }

    private void resumeNative() {
        if (player == null) return;
        runOnUiThread(() -> {
            if (pausedByOverlay) {
                pausedByOverlay = false;
                player.setPlayWhenReady(true);
                Log.i(TAG, "resumed bvid=" + currentBvid);
            }
        });
    }

    private void stopNative() {
        if (player == null) return;
        runOnUiThread(() -> {
            try { player.stop(); player.clearMediaItems(); } catch (Exception ignored) {}
            currentBvid = "";
            pausedByOverlay = false;
            firstReadyNotified = false;
            playSeq++;
        });
    }

    public class PlayerBridge {
        @JavascriptInterface
        public void playVideo(String bvid, String cidText, String aidText) {
            long cid = parseLong(cidText);
            long aid = parseLong(aidText);
            runOnUiThread(() -> playNative(bvid, cid, aid));
        }

        @JavascriptInterface
        public void preloadVideo(String bvid, String cidText, String aidText) {
            long cid = parseLong(cidText);
            runOnUiThread(() -> requestPreload(bvid, cid));
        }

        @JavascriptInterface
        public void pauseVideo() { pauseNative(); }

        @JavascriptInterface
        public void resumeVideo() { resumeNative(); }

        @JavascriptInterface
        public void seekTo(String msText) {
            final long requested = parseLong(msText);
            runOnUiThread(() -> {
                if (player == null) return;
                try {
                    long pos = Math.max(0, requested);
                    long dur = player.getDuration();
                    if (dur > 0) pos = Math.min(dur, pos);
                    player.seekTo(pos);
                    Log.i(TAG, "seekTo bvid=" + currentBvid + " pos=" + pos + " dur=" + dur);
                } catch (Exception ignored) {}
            });
        }

        @JavascriptInterface
        public void setPlaybackSpeed(String rateText) {
            float rate = 1f;
            try { rate = Float.parseFloat(rateText == null ? "1" : rateText.trim()); } catch (Exception ignored) {}
            final float r = Math.max(0.25f, Math.min(4f, rate));
            runOnUiThread(() -> {
                if (player == null) return;
                try {
                    player.setPlaybackSpeed(r);
                    Log.i(TAG, "playbackSpeed rate=" + r);
                } catch (Exception ignored) {}
            });
        }

        @JavascriptInterface
        public void enterLandscape() { enterLandscapeFullscreen(); }

        @JavascriptInterface
        public void exitLandscape() { exitLandscapeFullscreen(); }

        @JavascriptInterface
        public void stopVideo() { stopNative(); }

        @JavascriptInterface
        public void exportContextFile(String filename, String content) {
            runOnUiThread(() -> {
                if (content == null || content.isEmpty()) {
                    notifyContextResult(false, "没有可导出的上下文。");
                    return;
                }
                if (content.getBytes(StandardCharsets.UTF_8).length > MAX_CONTEXT_BYTES) {
                    notifyContextResult(false, "上下文过大（上限 16MB）。");
                    return;
                }
                String safe = filename == null ? "" : filename.trim().replaceAll("[^A-Za-z0-9._-]", "_");
                if (safe.isEmpty()) safe = "BiliLoop-context.json";
                if (!safe.toLowerCase(java.util.Locale.ROOT).endsWith(".json")) safe += ".json";
                pendingContextExport = content;
                Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("application/json");
                intent.putExtra(Intent.EXTRA_TITLE, safe);
                try {
                    startActivityForResult(intent, REQUEST_CONTEXT_EXPORT);
                } catch (Exception e) {
                    pendingContextExport = null;
                    notifyContextResult(false, "无法打开保存界面：" + e.getMessage());
                }
            });
        }

        @JavascriptInterface
        public void importContextFile() {
            runOnUiThread(() -> {
                Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("*/*");
                intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                        "application/json", "text/plain", "application/octet-stream"
                });
                try {
                    startActivityForResult(intent, REQUEST_CONTEXT_IMPORT);
                } catch (Exception e) {
                    notifyContextResult(false, "无法打开文件选择器：" + e.getMessage());
                }
            });
        }

        /** Open the official update download link in the system browser. */
        @JavascriptInterface
        public void openExternalUrl(String url) {
            final String target = url == null ? "" : url.trim();
            if (!(target.startsWith("https://") || target.startsWith("http://"))) return;
            runOnUiThread(() -> {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(target)));
                } catch (Exception e) {
                    Log.w(TAG, "openExternalUrl failed", e);
                    android.widget.Toast.makeText(MainActivity.this,
                            "没有可打开下载链接的应用", android.widget.Toast.LENGTH_SHORT).show();
                }
            });
        }
    }

    private static long parseLong(String s) {
        try { return Long.parseLong(s == null ? "0" : s.trim()); }
        catch (Exception e) { return 0; }
    }
}
