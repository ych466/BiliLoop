(() => {
  'use strict';

  const feed = document.getElementById('feed');
  const gate = document.getElementById('gate');
  const gateTitle = document.getElementById('gateTitle');
  const gateText = document.getElementById('gateText');
  const gateHint = document.getElementById('gateHint');
  const startBtn = document.getElementById('startBtn');
  const loading = document.getElementById('loading');
  const loadingTitle = document.getElementById('loadingTitle');
  const loadingText = document.getElementById('loadingText');
  const retryBtn = document.getElementById('retryBtn');
  const reloadBtn = document.getElementById('reloadBtn');
  const toastEl = document.getElementById('toast');
  const slideTpl = document.getElementById('slideTpl');
  const gateSettingsBtn = document.getElementById('gateSettingsBtn');
  const gateSettingsLabel = document.getElementById('gateSettingsLabel');
  const meSheet = document.getElementById('meSheet');
  const closeMe = document.getElementById('closeMe');
  const sheetTabs = Array.from(document.querySelectorAll('.sheet-tab'));
  const sheetPanels = {
    memory: document.getElementById('sheetMemory'),
    history: document.getElementById('sheetHistory'),
    settings: document.getElementById('sheetSettings'),
    account: document.getElementById('sheetAccount'),
  };
  const isNative = !!(window.BiliApp && typeof window.BiliApp.playVideo === 'function');
  if (isNative) document.documentElement.classList.add('native');
  const danmakuLayer = document.getElementById('danmakuLayer');
  const commentSheet = document.getElementById('commentSheet');
  const commentList = document.getElementById('commentList');
  const commentVideoTitle = document.getElementById('commentVideoTitle');
  const closeCommentsBtn = document.getElementById('closeComments');

  let token = '';
  try {
    const u = new URL(window.location.href);
    const qt = u.searchParams.get('token');
    if (qt) {
      token = qt;
      sessionStorage.setItem('bililoop_token', qt);
    } else {
      token = sessionStorage.getItem('bililoop_token') || '';
    }
  } catch (_) { /* ignore */ }

  let state = null;
  let started = false;
  let activeIndex = -1;
  let bootIndex = 0;
  let builtRound = -1;
  let roundNumber = 0;
  let items = [];
  let pollTimer = 0;
  let pollIntervalMs = 0;
  let loadingGraceTimer = 0;
  let loadingShownForRound = 0;
  let nextRoundWatchTimer = 0;
  let nextRoundPrefetchAsked = '';
  let pollInFlight = false;
  let generateRequestInFlight = false;
  let scrollTimer = 0;
  let suppressScrollUntil = 0;
  let feedbackChain = Promise.resolve();
  let toastTimer = 0;
  let playbackHintTimer = 0;
  let nativeIsPlaying = false;
  let userPaused = false;
  let activeProgressFill = null;
  let activeProgressSlider = null;
  let currentPositionMs = 0;
  let progressDragging = false;
  let playerDockTimer = 0;
  let gestureHideTimer = 0;
  let playerGesture = null;
  let landscapeMode = false;
  let activeVideoLandscape = false;
  let activeDurationSec = 0;
  let activeTimeLabel = null;
  let lastTimeSecond = -1;
  let watchByBvid = Object.create(null);
  let sheetOpen = false;
  let activeSheetTab = 'memory';
  let qrPollTimer = 0;
  let currentQrKey = '';
  let nativePlayingBvid = '';
  let commentsOpen = false;
  let commentFetchSeq = 0;
  let settingsBusy = false;
  let updateBusy = false;
  let updateUrl = '';
  let updateRemindersEnabled = true;
  let updateAutoChecked = false;
  let updatePromptLatest = null;
  let contextTransferBusy = false;
  let contextExportName = '';
  let contextTransferKind = '';
  let undoInFlight = false;
  let danmakuItems = [];
  let danmakuFetchSeq = 0;
  let danmakuEnabled = true;
  let danmuCurrentMs = 0;
  let danmuClockBaseMs = 0;
  let danmuClockBaseWall = 0;
  let danmuClockRunning = false;
  let danmuNextIndex = 0;
  let danmuNextLane = 0;
  let danmuNodes = [];
  const DANMAKU_MAX_NODES = 24;
  let reviewMode = false;
  let reviewHistory = [];
  let reviewRound = null;
  let reviewReturnIndex = 0;
  let reviewRestoreIndex = -1;
  let reviewOpening = false;
  let lastReviewNavAt = 0;
  let pullReview = null;
  let immersiveMode = false;
  let modeChooserShown = false;
  let modeChoiceBusy = false;
  let setupGuideOpen = false;
  let setupStep = 1;
  let setupBusy = false;
  let setupQrKey = '';
  let setupQrPollTimer = 0;

  function api(path, options = {}) {
    const headers = new Headers(options.headers || {});
    headers.set('X-BiliLoop-Token', token);
    if (options.body) headers.set('Content-Type', 'application/json');
    return fetch(path, { ...options, headers, cache: 'no-store' }).then(async (res) => {
      let data = null;
      const txt = await res.text();
      try { data = txt ? JSON.parse(txt) : null; } catch (_) { /* non-JSON error */ }
      if (!res.ok) {
        const msg = (data && data.error) ? data.error : ('请求失败（' + res.status + '）');
        const err = new Error(msg);
        err.status = res.status;
        throw err;
      }
      return data;
    });
  }

  function showToast(text) {
    toastEl.textContent = text;
    toastEl.classList.add('show');
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => toastEl.classList.remove('show'), 3200);
  }

  function recordWatched(bvid, ms) {
    if (!bvid || !isFinite(ms) || ms < 0) return;
    const rec = watchByBvid[bvid] || (watchByBvid[bvid] = { lastMs: null, watchedMs: 0 });
    if (rec.lastMs !== null) {
      const delta = ms - rec.lastMs;
      // Normal playback ticks are ~250ms. A large forward jump is a seek and
      // must NOT count as "watched" evidence.
      if (delta > 0 && delta <= 2000) rec.watchedMs = (rec.watchedMs || 0) + delta;
    }
    rec.lastMs = ms;
  }

  function watchedSecFor(item) {
    if (!isNative || !item) return null;
    const rec = watchByBvid[item.bvid];
    if (!rec) return null;
    return Math.max(0, Math.round((rec.watchedMs || 0) / 1000));
  }

  function showPlaybackHint(text) {
    const el = document.getElementById('playbackHint');
    if (!el) return;
    el.textContent = text;
    el.classList.add('show');
    clearTimeout(playbackHintTimer);
    playbackHintTimer = setTimeout(() => el.classList.remove('show'), 900);
  }

  function showPlayerDock(autoHideMs = 2800) {
    clearTimeout(playerDockTimer);
    playerDockTimer = 0;
    document.querySelectorAll('.player-dock.show').forEach((d) => d.classList.remove('show'));
    const slide = slideAt(activeIndex);
    const dock = slide && slide.querySelector('.player-dock');
    if (!dock) return;
    dock.classList.add('show');
    if (autoHideMs > 0) {
      playerDockTimer = setTimeout(() => {
        playerDockTimer = 0;
        if (nativeIsPlaying && !playerGesture) dock.classList.remove('show');
      }, autoHideMs);
    }
  }

  function hidePlayerDock() {
    clearTimeout(playerDockTimer);
    playerDockTimer = 0;
    document.querySelectorAll('.player-dock.show').forEach((d) => d.classList.remove('show'));
  }

  function showPlayerGesture(icon, label, ms = 750) {
    const slide = slideAt(activeIndex);
    const g = slide && slide.querySelector('.player-gesture');
    if (!g) return;
    const iconNode = g.querySelector('.player-gesture-icon');
    const labelNode = g.querySelector('.player-gesture-label');
    if (iconNode) iconNode.textContent = icon || '';
    if (labelNode) labelNode.textContent = label || '';
    clearTimeout(gestureHideTimer);
    gestureHideTimer = 0;
    g.classList.add('show');
    if (ms > 0) {
      gestureHideTimer = setTimeout(() => {
        g.classList.remove('show');
        gestureHideTimer = 0;
      }, ms);
    }
  }

  function hidePlayerGesture() {
    clearTimeout(gestureHideTimer);
    gestureHideTimer = 0;
    document.querySelectorAll('.player-gesture.show').forEach((g) => g.classList.remove('show'));
  }

  function showCenterGlyph(glyph) {
    document.querySelectorAll('.player-center-state.show').forEach((c) => c.classList.remove('show'));
    const slide = slideAt(activeIndex);
    const center = slide && slide.querySelector('.player-center-state');
    if (!center) return;
    center.textContent = glyph || '▶';
    center.classList.add('show');
  }

  function hideCenterGlyph() {
    document.querySelectorAll('.player-center-state.show').forEach((c) => c.classList.remove('show'));
  }

  function togglePlayback() {
    if (!isNative || !started) return;
    if (!document.documentElement.classList.contains('video-ready')) return;
    try {
      if (nativeIsPlaying) {
        userPaused = true;
        window.BiliApp.pauseVideo();
        hidePlayerGesture();
        showCenterGlyph('▶');
        showPlayerDock(0);
      } else {
        userPaused = false;
        window.BiliApp.resumeVideo();
        hideCenterGlyph();
        showPlayerGesture('▶', '继续播放', 650);
        showPlayerDock(2600);
      }
    } catch (_) {}
  }

  function clampPositionMs(ms) {
    let t = Math.max(0, Number(ms) || 0);
    if (activeDurationSec > 0) t = Math.min(t, activeDurationSec * 1000);
    return t;
  }

  function updateProgressUi(ms) {
    if (activeDurationSec <= 0) return;
    const t = clampPositionMs(ms);
    const fraction = t / (activeDurationSec * 1000);
    if (activeProgressSlider) {
      if (!progressDragging) activeProgressSlider.value = String(Math.round(fraction * 1000));
      activeProgressSlider.style.setProperty('--progress', (fraction * 100).toFixed(2) + '%');
    }
    if (activeTimeLabel) {
      const sec = Math.min(activeDurationSec, Math.floor(t / 1000));
      if (sec !== lastTimeSecond || progressDragging) {
        lastTimeSecond = sec;
        activeTimeLabel.textContent = formatClock(sec) + ' / ' + formatClock(activeDurationSec);
      }
    }
  }

  function applySeekPosition(t, holdPaused) {
    t = clampPositionMs(t);
    currentPositionMs = t;
    const item = items[activeIndex];
    if (item) {
      const rec = watchByBvid[item.bvid];
      if (rec) rec.lastMs = t; // subsequent normal ticks continue accumulating from here
    }
    clearDanmakuNodes();
    danmuCurrentMs = t;
    danmuClockBaseMs = t;
    danmuClockBaseWall = performance.now();
    danmuClockRunning = holdPaused ? false : nativeIsPlaying;
    danmuNextIndex = 0;
    while (danmuNextIndex < danmakuItems.length &&
           (Number(danmakuItems[danmuNextIndex].time) || 0) * 1000 < t - 100) danmuNextIndex++;
    try { window.BiliApp.seekTo(String(Math.round(t))); } catch (_) {}
    updateProgressUi(t);
    return t;
  }

  function seekPlayerTo(ms, holdPaused) {
    if (!isNative || activeIndex < 0 || activeDurationSec <= 0) return currentPositionMs;
    return applySeekPosition(ms, !!holdPaused);
  }

  function jumpPlayback(deltaSec) {
    if (!isNative || activeIndex < 0 || activeDurationSec <= 0) return;
    const t = seekPlayerTo(currentPositionMs + deltaSec * 1000);
    showPlayerGesture(deltaSec > 0 ? '»' : '«',
      (deltaSec > 0 ? '快进 ' : '后退 ') + Math.abs(deltaSec) + ' 秒 · ' + formatClock(Math.floor(t / 1000)), 800);
  }

  function stageSideAt(clientX, stage) {
    const rect = stage.getBoundingClientRect();
    const f = (clientX - rect.left) / Math.max(1, rect.width);
    if (f < 0.35) return -1;
    if (f > 0.65) return 1;
    return 0;
  }

  function clearGestureTimers(g) {
    if (!g) return;
    if (g.longPressTimer) { clearTimeout(g.longPressTimer); g.longPressTimer = 0; }
    if (g.rewindTimer) { clearInterval(g.rewindTimer); g.rewindTimer = 0; }
  }

  function beginPlayerGesture(e, stage, index) {
    if (!isNative || index !== activeIndex || playerGesture) return;
    if (e.target && e.target.closest && e.target.closest('.player-dock')) return;
    if (!document.documentElement.classList.contains('video-ready')) return;
    if (e.pointerType === 'mouse' && e.button !== 0) return;
    const rect = stage.getBoundingClientRect();
    if (rect.width <= 0 || rect.height <= 0) return;
    const g = {
      pointerId: e.pointerId, index, stage,
      startX: e.clientX, startY: e.clientY, startAt: performance.now(),
      side: stageSideAt(e.clientX, stage), mode: 'pending',
      longPressTimer: 0, rewindTimer: 0, scrubTargetMs: currentPositionMs,
      wasPlaying: nativeIsPlaying, speedApplied: false,
    };
    playerGesture = g;
    if (g.side !== 0) {
      g.longPressTimer = setTimeout(() => { startLongPress(g); }, 360);
    }
  }

  function startLongPress(g) {
    if (playerGesture !== g || g.mode !== 'pending') return;
    g.longPressTimer = 0;
    if (g.side === 0) return;
    g.mode = 'longpress';
    g.longPressStartAt = performance.now();
    g.longPressStartPos = currentPositionMs;
    g.wasPlaying = nativeIsPlaying;
    hidePlayerDock();
    hideCenterGlyph();
    hidePlayerGesture();
    if (g.side > 0) {
      g.speedApplied = true;
      try { window.BiliApp.setPlaybackSpeed('3'); } catch (_) {}
      if (!g.wasPlaying) { try { window.BiliApp.resumeVideo(); } catch (_) {} }
      showPlayerGesture('»', '3× 快进中', 0);
    } else {
      if (g.wasPlaying) { try { window.BiliApp.pauseVideo(); } catch (_) {} }
      g.rewindTimer = setInterval(() => {
        if (playerGesture !== g || g.mode !== 'longpress') return;
        const elapsed = performance.now() - g.longPressStartAt;
        const target = clampPositionMs(g.longPressStartPos - elapsed * 3);
        applySeekPosition(target, true);
        showPlayerGesture('«', '3× 快退中 · ' + formatClock(Math.floor(target / 1000)), 0);
      }, 140);
      showPlayerGesture('«', '3× 快退中 · ' + formatClock(Math.floor(currentPositionMs / 1000)), 0);
    }
  }

  function finishLongPress(g) {
    if (!g) return;
    clearGestureTimers(g);
    if (g.side > 0) {
      if (g.speedApplied) {
        try { window.BiliApp.setPlaybackSpeed('1'); } catch (_) {}
        g.speedApplied = false;
      }
      if (!g.wasPlaying) {
        // Long-pressing while paused previews at 3x, then returns to paused.
        try { window.BiliApp.pauseVideo(); } catch (_) {}
        showCenterGlyph('▶');
      }
      showPlayerGesture('»', '恢复 1×', 650);
    } else {
      if (g.wasPlaying) {
        try { window.BiliApp.resumeVideo(); } catch (_) {}
      } else {
        showCenterGlyph('▶');
      }
      showPlayerGesture('«', '已快退到 ' + formatClock(Math.floor(currentPositionMs / 1000)), 850);
    }
  }

  function cancelPlayerGesture() {
    const g = playerGesture;
    if (!g) return;
    clearGestureTimers(g);
    if (g.mode === 'longpress') finishLongPress(g);
    playerGesture = null;
    progressDragging = false;
    hidePlayerGesture();
  }

  function updateScrubFromPointer(g, clientX) {
    const rect = g.stage.getBoundingClientRect();
    const dx = clientX - g.startX;
    const target = clampPositionMs(g.scrubStartMs + (dx / Math.max(1, rect.width)) * activeDurationSec * 1000);
    g.scrubTargetMs = target;
    showPlayerGesture('↔', formatClock(Math.floor(target / 1000)) + ' / ' + formatClock(activeDurationSec), 0);
  }

  function onGesturePointerMove(e) {
    const g = playerGesture;
    if (!g || e.pointerId !== g.pointerId) return;
    const dx = e.clientX - g.startX, dy = e.clientY - g.startY;
    if (g.mode === 'pending') {
      if (Math.abs(dx) > 12 && Math.abs(dx) > Math.abs(dy) * 1.25) {
        if (g.longPressTimer) { clearTimeout(g.longPressTimer); g.longPressTimer = 0; }
        g.mode = 'scrub';
        g.scrubStartMs = currentPositionMs;
        g.scrubTargetMs = currentPositionMs;
        progressDragging = true;
        hidePlayerDock();
        hideCenterGlyph();
        updateScrubFromPointer(g, e.clientX);
      } else if (Math.abs(dy) > 12) {
        if (g.longPressTimer) { clearTimeout(g.longPressTimer); g.longPressTimer = 0; }
        g.mode = 'scroll';
        hidePlayerDock();
        hidePlayerGesture();
      }
    } else if (g.mode === 'scrub') {
      updateScrubFromPointer(g, e.clientX);
    }
  }

  function onGesturePointerUp(e) {
    const g = playerGesture;
    if (!g || e.pointerId !== g.pointerId) return;
    clearGestureTimers(g);
    const dx = e.clientX - g.startX, dy = e.clientY - g.startY;
    const elapsed = performance.now() - g.startAt;
    playerGesture = null;
    if (g.mode === 'longpress') {
      finishLongPress(g);
      return;
    }
    if (g.mode === 'scrub') {
      progressDragging = false;
      const t = seekPlayerTo(g.scrubTargetMs);
      showPlayerGesture('↔', '已定位到 ' + formatClock(Math.floor(t / 1000)), 750);
      showPlayerDock(nativeIsPlaying ? 2600 : 0);
      return;
    }
    if (g.mode === 'pending' && Math.abs(dx) < 12 && Math.abs(dy) < 12 && elapsed < 600) {
      if (g.side === 0) {
        togglePlayback();
      } else {
        jumpPlayback(g.side > 0 ? 10 : -10);
        showPlayerDock(nativeIsPlaying ? 2600 : 0);
      }
    }
  }

  function onGesturePointerCancel(e) {
    const g = playerGesture;
    if (!g || e.pointerId !== g.pointerId) return;
    clearGestureTimers(g);
    if (g.mode === 'longpress') {
      finishLongPress(g);
    } else if (g.mode === 'scrub') {
      progressDragging = false;
      updateProgressUi(currentPositionMs);
    }
    playerGesture = null;
    hidePlayerGesture();
  }

  function updateRotateButton() {
    const slide = slideAt(activeIndex);
    const btn = slide && slide.querySelector('.player-rotate');
    if (!btn) return;
    btn.classList.toggle('hidden', !activeVideoLandscape);
    btn.textContent = landscapeMode ? '退出横屏' : '横屏';
    btn.setAttribute('aria-label', landscapeMode ? '退出横屏全屏' : '横屏全屏');
  }

  function onNativeVideoSize(message) {
    const m = /^(\d+)x(\d+)$/.exec(String(message || '').trim());
    if (!m) return;
    const w = Number(m[1]), h = Number(m[2]);
    activeVideoLandscape = w > 0 && h > 0 && w > h;
    updateRotateButton();
  }

  function toggleLandscapeVideo() {
    if (!isNative || activeIndex < 0) return;
    if (landscapeMode) { exitLandscapeVideo(); return; }
    if (!activeVideoLandscape) { showToast('竖屏视频不支持横屏'); return; }
    landscapeMode = true;
    hidePlayerGesture();
    hideCenterGlyph();
    document.documentElement.classList.add('landscape-player');
    try {
      window.BiliApp.enterLandscape();
    } catch (_) {
      landscapeMode = false;
      document.documentElement.classList.remove('landscape-player');
      showToast('无法进入横屏');
      return;
    }
    updateRotateButton();
    setTimeout(() => {
      if (!landscapeMode) return;
      if (!nativeIsPlaying) {
        showCenterGlyph('▶');
        showPlayerDock(0);
      } else {
        showPlayerDock(2600);
      }
    }, 420);
  }

  function exitLandscapeVideo() {
    if (!landscapeMode) return;
    landscapeMode = false;
    document.documentElement.classList.remove('landscape-player');
    hidePlayerDock();
    hidePlayerGesture();
    hideCenterGlyph();
    try { window.BiliApp.exitLandscape(); } catch (_) {}
    updateRotateButton();
    setTimeout(() => {
      if (landscapeMode || !started) return;
      if (!nativeIsPlaying) {
        showCenterGlyph('▶');
        showPlayerDock(0);
      }
    }, 420);
  }

  function closeComments() {
    if (!commentsOpen) return;
    commentsOpen = false;
    commentFetchSeq++;
    commentSheet.classList.add('hidden');
    if (isNative && started && !userPaused) {
      try { window.BiliApp.resumeVideo(); } catch (_) {}
    }
  }

  function openComments(index) {
    const item = items[index];
    if (!item) return;
    commentsOpen = true;
    hidePlayerDock();
    hidePlayerGesture();
    commentVideoTitle.textContent = item.title || '评论';
    commentSheet.classList.remove('hidden');
    if (isNative) { try { window.BiliApp.pauseVideo(); } catch (_) {} }
    loadComments(item);
  }

  async function loadComments(item) {
    if (!item) return;
    const seq = ++commentFetchSeq;
    commentList.innerHTML = '';
    commentList.appendChild(el('div', 'comment-empty', '正在加载评论…'));
    try {
      const data = await api('/api/comments?bvid=' + encodeURIComponent(item.bvid) + '&limit=20');
      if (seq !== commentFetchSeq || !commentsOpen) return;
      renderComments(data || {});
    } catch (e) {
      if (seq !== commentFetchSeq || !commentsOpen) return;
      commentList.innerHTML = '';
      commentList.appendChild(el('div', 'comment-empty', '评论加载失败：' + (e.message || '请稍后重试')));
      const retry = el('button', 'comment-retry', '重试');
      retry.type = 'button';
      retry.addEventListener('click', () => loadComments(item));
      commentList.appendChild(retry);
    }
  }

  function renderComments(data) {
    const list = Array.isArray(data.comments) ? data.comments : [];
    commentList.innerHTML = '';
    if (!list.length) {
      commentList.appendChild(el('div', 'comment-empty', '暂无评论'));
      return;
    }
    commentList.appendChild(el('div', 'comment-meta', '评论 · 前 ' + list.length + ' 条'));
    list.forEach((c) => {
      const user = String((c && c.user) || '匿名').trim() || '匿名';
      const row = el('div', 'comment-item');
      row.appendChild(el('div', 'comment-avatar', user.charAt(0).toUpperCase()));
      const body = el('div', 'comment-body');
      const head = el('div', 'comment-author-row');
      head.appendChild(el('span', 'comment-author', user));
      const likes = Math.max(0, Number(c && c.likes) || 0);
      head.appendChild(el('span', 'comment-likes', '♡ ' + (likes > 999 ? (likes / 1000).toFixed(1) + 'k' : likes)));
      body.appendChild(head);
      body.appendChild(el('div', 'comment-text', (c && c.message) || ''));
      row.appendChild(body);
      commentList.appendChild(row);
    });
  }

  function updateUndoButtons(s) {
    const show = !reviewMode && !!(s && s.canUndo && s.round && !s.round.isComplete);
    document.querySelectorAll('.undo-btn').forEach((b) => b.classList.toggle('hidden', !show));
  }

  function updateReviewAffordances() {
    document.querySelectorAll('.review-back').forEach((b) => b.classList.toggle('hidden', !reviewMode));
    const canPrev = reviewMode
      ? reviewHistory.some((r) => Number(r.number) < Number(reviewRound && reviewRound.number))
      : !!(state && state.round && Number(state.round.number) > 1);
    document.querySelectorAll('.review-prev-btn').forEach((b) => b.classList.toggle('hidden', !canPrev));
  }

  function updateImmersiveControls() {
    document.documentElement.classList.toggle('immersive', immersiveMode);
    document.querySelectorAll('.immersive-exit').forEach((b) => b.classList.toggle('hidden', !immersiveMode));
  }

  function setImmersive(on) {
    immersiveMode = !!on;
    updateImmersiveControls();
    if (immersiveMode) hidePlayerDock();
    if (started && activeIndex >= 0) {
      requestAnimationFrame(() => { feed.scrollTop = activeIndex * feed.clientHeight; });
    }
  }

  async function exitImmersive() {
    if (!immersiveMode) return;
    setImmersive(false);
    showToast('已退出沉浸模式 · 可在设置里重新开启');
    try {
      const s = await api('/api/settings');
      s.immersiveMode = false;
      s.immersiveChosen = true;
      await api('/api/settings', { method: 'POST', body: JSON.stringify(s) });
      const cb = document.getElementById('setImmersive');
      if (cb) cb.checked = false;
    } catch (e) {
      showToast('已退出；设置保存失败，请稍后重试');
    }
  }

  function showModeChooser() {
    if (modeChooserShown) return;
    const chooser = document.getElementById('modeChooser');
    if (!chooser) return;
    modeChooserShown = true;
    chooser.classList.remove('hidden');
  }

  async function loadViewModeSetting() {
    try {
      const s = await api('/api/settings');
      setImmersive(s.immersiveMode === true);
      const cb = document.getElementById('setImmersive');
      if (cb) cb.checked = s.immersiveMode === true;
      if (s.immersiveChosen === false) {
        const st = await api('/api/experiment/status');
        if (st && st.agreementAccepted) showModeChooser();
        return;
      }
      await maybeShowSetupGuide(s);
    } catch (_) { /* local settings unavailable: keep standard mode */ }
  }

  async function chooseViewMode(mode) {
    if (modeChoiceBusy) return;
    modeChoiceBusy = true;
    const status = document.getElementById('modeChooserStatus');
    if (status) status.textContent = '正在保存…';
    try {
      const s = await api('/api/settings');
      s.immersiveMode = mode === 'immersive';
      s.immersiveChosen = true;
      const r = await api('/api/settings', { method: 'POST', body: JSON.stringify(s) });
      const saved = (r && r.settings) || s;
      setImmersive(saved.immersiveMode === true);
      const cb = document.getElementById('setImmersive');
      if (cb) cb.checked = saved.immersiveMode === true;
      document.getElementById('modeChooser').classList.add('hidden');
      showToast(saved.immersiveMode === true
        ? '已选择沉浸模式 · 点♥喜欢并下一条，播完没点=不喜欢'
        : '已选择标准模式 · 之后可在设置里切换');
      await maybeShowSetupGuide(saved);
    } catch (e) {
      if (status) status.textContent = '保存失败：' + (e.message || '请重试');
    } finally { modeChoiceBusy = false; }
  }

  function stopSetupQrPolling() {
    if (setupQrPollTimer) { clearInterval(setupQrPollTimer); setupQrPollTimer = 0; }
    setupQrKey = '';
  }

  function fillSetupFields(s) {
    const map = {setupBase: s.apiBaseUrl || '', setupKey: s.apiKey || '', setupModel: s.model || ''};
    Object.keys(map).forEach((id) => { const el = document.getElementById(id); if (el) el.value = map[id]; });
  }

  async function maybeShowSetupGuide(s) {
    try {
      if (!s) s = await api('/api/settings');
      if (s.immersiveChosen !== true) return;
      if (s.setupGuideDone === true) return;
      if (s.apiKey && s.apiBaseUrl && s.model) return;
      const chooser = document.getElementById('modeChooser');
      if (chooser && !chooser.classList.contains('hidden')) return;
      showSetupGuide(1, s);
    } catch (_) {}
  }

  function showSetupGuide(step, s) {
    const wizard = document.getElementById('setupWizard');
    if (!wizard) return;
    stopSetupQrPolling();
    setupGuideOpen = true;
    wizard.classList.remove('hidden');
    for (const id of ['setupApiStatus', 'setupLoginStatus']) {
      const st = document.getElementById(id); if (st) { st.textContent = ''; st.className = 'panel-status'; }
    }
    const cont = document.getElementById('setupApiContinueBtn'); if (cont) cont.classList.add('hidden');
    const lb = document.getElementById('setupLoginBox'); if (lb) lb.classList.add('hidden');
    const lqr = document.getElementById('setupLoginQr'); if (lqr) lqr.removeAttribute('src');
    const lmsg = document.getElementById('setupLoginMessage'); if (lmsg) lmsg.textContent = '用哔哩哔哩客户端扫码';
    const lbtn = document.getElementById('setupLoginBtn'); if (lbtn) { lbtn.textContent = '生成登录二维码'; lbtn.disabled = false; }
    if (s) fillSetupFields(s);
    else api('/api/settings').then(fillSetupFields).catch(() => {});
    showSetupStep(step === 2 ? 2 : 1);
  }

  function showSetupStep(step) {
    setupStep = step === 2 ? 2 : 1;
    const apiStep = document.getElementById('setupStepApi');
    const loginStep = document.getElementById('setupStepLogin');
    if (!apiStep || !loginStep) return;
    apiStep.classList.toggle('hidden', setupStep !== 1);
    loginStep.classList.toggle('hidden', setupStep !== 2);
    const label = document.getElementById('setupWizardStep'); if (label) label.textContent = setupStep + ' / 2';
    const fill = document.getElementById('setupProgressFill'); if (fill) fill.style.width = setupStep === 2 ? '100%' : '50%';
    if (setupStep === 1) stopSetupQrPolling();
    if (setupStep === 2) prepareSetupLoginStep();
  }

  async function setupApiSaveAndTest() {
    if (setupBusy) return;
    const status = document.getElementById('setupApiStatus');
    const btn = document.getElementById('setupApiSaveBtn');
    const cont = document.getElementById('setupApiContinueBtn');
    const base = (document.getElementById('setupBase').value || '').trim();
    const key = (document.getElementById('setupKey').value || '').trim();
    const model = (document.getElementById('setupModel').value || '').trim();
    if (!base || !key || !model) {
      status.textContent = '请先完整填写 Base URL、API Key 和模型名。';
      status.className = 'panel-status err';
      return;
    }
    setupBusy = true; btn.disabled = true;
    status.textContent = '正在保存 API 配置…'; status.className = 'panel-status';
    let saved = false;
    try {
      await api('/api/settings', { method: 'POST', body: JSON.stringify({ apiBaseUrl: base, apiKey: key, model }) });
      saved = true;
      status.textContent = '已保存。正在测试连接…';
      try {
        const r = await api('/api/settings/test', { method: 'POST', body: '{}' });
        status.textContent = '连接成功：' + (r.reply || '模型已响应') + '。马上进入下一步。';
        status.className = 'panel-status ok';
        setTimeout(() => { if (setupGuideOpen && setupStep === 1) showSetupStep(2); }, 650);
      } catch (e) {
        status.textContent = '已保存，但连接测试失败：' + (e.message || '请检查配置');
        status.className = 'panel-status err';
        cont.classList.remove('hidden');
      }
    } catch (e) {
      status.textContent = (saved ? '连接测试失败：' : '保存失败：') + (e.message || '请重试');
      status.className = 'panel-status err';
    } finally { setupBusy = false; btn.disabled = false; }
  }

  async function prepareSetupLoginStep() {
    const msg = document.getElementById('setupLoginMessage');
    const btn = document.getElementById('setupLoginBtn');
    const status = document.getElementById('setupLoginStatus');
    if (status) status.textContent = '';
    try {
      const a = await api('/api/bili/status');
      if (!setupGuideOpen || setupStep !== 2) return;
      if (a && a.loggedIn) {
        msg.textContent = '已登录：' + (a.uname || 'B 站用户');
        btn.textContent = '已登录 · 完成，开始使用';
      } else {
        msg.textContent = '用哔哩哔哩客户端扫码';
        btn.textContent = '生成登录二维码';
      }
    } catch (_) {}
  }

  async function startSetupLogin() {
    if (setupBusy) return;
    const btn = document.getElementById('setupLoginBtn');
    const box = document.getElementById('setupLoginBox');
    const img = document.getElementById('setupLoginQr');
    const msg = document.getElementById('setupLoginMessage');
    const status = document.getElementById('setupLoginStatus');
    if (btn.textContent.indexOf('已登录') === 0) { finishSetupGuide('login'); return; }
    setupBusy = true; btn.disabled = true; stopSetupQrPolling();
    box.classList.remove('hidden'); img.removeAttribute('src'); msg.textContent = '正在生成二维码…';
    try {
      const q = await api('/api/bili/login/start', { method: 'POST', body: '{}' });
      setupQrKey = q.qrcodeKey || '';
      img.src = q.imageDataUrl || '';
      msg.textContent = '用哔哩哔哩客户端扫码';
      btn.textContent = '刷新二维码'; btn.disabled = false;
      setupQrPollTimer = setInterval(pollSetupLogin, 2000);
      setTimeout(pollSetupLogin, 700);
    } catch (e) {
      btn.disabled = false; btn.textContent = '重新生成二维码';
      if (status) status.textContent = '二维码生成失败：' + (e.message || '请稍后重试');
    } finally { setupBusy = false; }
  }

  async function pollSetupLogin() {
    if (!setupQrKey || !setupGuideOpen || setupStep !== 2) { stopSetupQrPolling(); return; }
    try {
      const r = await api('/api/bili/login/poll?key=' + encodeURIComponent(setupQrKey));
      const msg = document.getElementById('setupLoginMessage');
      if (r.message) msg.textContent = r.message;
      if (r.status === 'confirmed') {
        stopSetupQrPolling();
        document.getElementById('setupLoginBox').classList.add('hidden');
        await finishSetupGuide('login');
      } else if (r.status === 'expired' || r.status === 'error') {
        stopSetupQrPolling();
        document.getElementById('setupLoginBtn').textContent = '重新生成二维码';
      }
    } catch (e) {
      stopSetupQrPolling();
      document.getElementById('setupLoginMessage').textContent = '状态查询失败：' + (e.message || '请重试');
    }
  }

  async function finishSetupGuide(reason) {
    stopSetupQrPolling();
    setupGuideOpen = false;
    const wizard = document.getElementById('setupWizard'); if (wizard) wizard.classList.add('hidden');
    try {
      const s = await api('/api/settings');
      s.setupGuideDone = true;
      await api('/api/settings', { method: 'POST', body: JSON.stringify(s) });
    } catch (_) {}
    if (reason === 'login') showToast('登录成功，开始使用');
    else showToast('新手引导已完成 · 可在设置里重新打开');
    refresh();
  }

  async function openPreviousRoundReview() {
    if (reviewOpening || !started || !state || !state.round) return;
    if (Date.now() - lastReviewNavAt < 500) return;
    lastReviewNavAt = Date.now();
    if (reviewMode) {
      const target = reviewHistory.find((r) => Number(r.number) < Number(reviewRound && reviewRound.number));
      if (!target) { showToast('已经是第一轮了'); return; }
      enterRoundReview(target);
      return;
    }
    reviewOpening = true;
    try {
      const h = await api('/api/history');
      const list = Array.isArray(h.rounds) ? h.rounds : [];
      const cur = Number(state.round && state.round.number);
      const target = list.find((r) => Number(r.number) < cur);
      if (!target) { showToast('还没有上一轮可回看'); return; }
      reviewHistory = list;
      reviewReturnIndex = activeIndex;
      enterRoundReview(target);
    } catch (e) {
      showToast('读取上一轮失败：' + (e.message || '请稍后重试'));
    } finally { reviewOpening = false; }
  }

  function enterRoundReview(round) {
    reviewMode = true;
    reviewRound = round;
    document.documentElement.classList.add('review-mode');
    buildRound(round);
    updateReviewAffordances();
    updateImmersiveControls();
    showToast('回看第 ' + round.number + ' 轮 · 下拉看更早，或点「回到当前」');
  }

  function exitRoundReview() {
    if (!reviewMode) return;
    reviewMode = false;
    reviewRound = null;
    reviewHistory = [];
    document.documentElement.classList.remove('review-mode');
    reviewRestoreIndex = reviewReturnIndex;
    updateReviewAffordances();
    if (state && state.round) {
      buildRound(state.round);
    } else {
      refresh();
    }
    updateImmersiveControls();
    showToast('回到当前轮');
  }

  function formatClock(sec) {
    sec = Math.max(0, Math.floor(Number(sec) || 0));
    const m = Math.floor(sec / 60);
    const ss = sec % 60;
    return m + ':' + (ss < 10 ? '0' : '') + ss;
  }

  function showFatalGate(text) {
    stopPolling();
    loading.classList.add('hidden');
    gate.classList.remove('hidden');
    gate.classList.add('gate-fatal');
    gateTitle.textContent = '连接已失效';
    gateText.textContent = text;
    gateText.classList.remove('hidden');
    gateHint.textContent = '请重新打开 BiliLoop。';
    gateHint.classList.remove('hidden');
    startBtn.classList.add('hidden');
    gateSettingsBtn.classList.add('hidden');
  }

  function showGateReady() {
    gate.classList.remove('hidden');
    gate.classList.remove('gate-fatal');
    gateTitle.textContent = '今天想看点什么？';
    gateText.textContent = '';
    gateHint.textContent = '';
    gateText.classList.add('hidden');
    gateHint.classList.add('hidden');
    startBtn.classList.remove('hidden');
    startBtn.textContent = '开始刷';
    gateSettingsBtn.classList.remove('hidden');
    gateSettingsLabel.textContent = '去设置';
  }

  function showGateMissingConfig() {
    gate.classList.remove('hidden');
    gate.classList.remove('gate-fatal');
    gateTitle.textContent = '还差一步：连接模型';
    gateText.textContent = '首次使用需要配置模型 API。点击下方大按钮，按引导完成设置。';
    gateText.classList.remove('hidden');
    gateHint.textContent = '';
    gateHint.classList.add('hidden');
    startBtn.classList.remove('hidden');
    startBtn.textContent = '开始设置模型 API';
    gateSettingsBtn.classList.remove('hidden');
    gateSettingsLabel.textContent = '打开完整设置';
  }

  function setLoading(title, text, isError = false) {
    stopNextRoundWatch();
    cancelLoadingGrace();
    if (playerGesture) cancelPlayerGesture();
    hidePlayerDock();
    hidePlayerGesture();
    hideCenterGlyph();
    if (isNative) { try { window.BiliApp.pauseVideo(); } catch (_) {} }
    if (isNative) clearDanmaku();
    loading.classList.remove('hidden');
    loading.classList.toggle('is-error', isError);
    loadingTitle.textContent = title;
    loadingText.textContent = text || '';
    retryBtn.classList.toggle('hidden', !isError);
    reloadBtn.classList.toggle('hidden', !isError);
    gate.classList.add('hidden');
  }

  function hideLoading() {
    loading.classList.add('hidden');
  }

  function ensurePolling(intervalMs = 1600) {
    if (pollTimer && pollIntervalMs === intervalMs) return;
    if (pollTimer) clearInterval(pollTimer);
    pollIntervalMs = intervalMs;
    pollTimer = setInterval(() => { refresh(); }, intervalMs);
  }

  function stopPolling() {
    if (pollTimer) {
      clearInterval(pollTimer);
      pollTimer = 0;
    }
    pollIntervalMs = 0;
  }

  function cancelLoadingGrace() {
    if (loadingGraceTimer) {
      clearTimeout(loadingGraceTimer);
      loadingGraceTimer = 0;
    }
  }

  function stopNextRoundWatch() {
    if (nextRoundWatchTimer) {
      clearInterval(nextRoundWatchTimer);
      nextRoundWatchTimer = 0;
    }
  }

  /**
   * While the last item of a round is active, the same-round preload has no
   * "next". Use state.prefetch.firstItem to warm up the first video of the
   * prefetched next round; if the prefetch is still generating, poll the local
   * state until it is ready.
   */
  function ensureNextRoundPrefetch() {
    if (reviewMode) return;
    const round = state && state.round;
    const atLast = !!(started && round && !round.isComplete && items.length > 0 &&
      activeIndex === items.length - 1);
    if (!atLast) {
      stopNextRoundWatch();
      nextRoundPrefetchAsked = '';
      return;
    }
    const pf = state.prefetch;
    if (pf && pf.status === 'ready') {
      if (pf.number === Number(round.number) + 1 && pf.firstItem && pf.firstItem.bvid) {
        stopNextRoundWatch();
        const first = pf.firstItem;
        const key = first.bvid + '|' + Number(first.cid || 0);
        if (nextRoundPrefetchAsked === key) return;
        nextRoundPrefetchAsked = key;
        if (isNative && typeof window.BiliApp.preloadVideo === 'function') {
          try {
            window.BiliApp.preloadVideo(first.bvid, String(first.cid || 0), String(first.aid || 0));
          } catch (_) { /* best-effort */ }
        }
        return;
      }
      stopNextRoundWatch();
      return;
    }
    if (pf && pf.status === 'failed') {
      stopNextRoundWatch();
      return;
    }
    // prefetch is generating, or has not been created yet -> watch for ready.
    if (isNative && !nextRoundWatchTimer) {
      nextRoundWatchTimer = setInterval(() => { refresh(); }, 1500);
      refresh(); // don't wait one interval: the prefetch may already be ready in the backend
    }
  }

  async function refresh() {
    if (!token || pollInFlight) return;
    pollInFlight = true;
    try {
      const s = await api('/api/state');
      applyState(s);
    } catch (e) {
      handleApiError(e);
    } finally {
      pollInFlight = false;
    }
  }

  function handleApiError(e) {
    if (e && e.status === 401) {
      showFatalGate(e.message || '连接已失效。');
      return;
    }
    setLoading('连接失败', (e && e.message) || '请稍后重试', true);
  }

  async function requestGenerate(force = false) {
    if (!token || generateRequestInFlight) return;
    if (!force && state && state.generating) return;
    generateRequestInFlight = true;
    try {
      const s = await api('/api/generate', { method: 'POST' });
      applyState(s);
    } catch (e) {
      if (e && e.status === 400 && state && !state.configured) {
        loading.classList.add('hidden');
        gate.classList.remove('hidden');
        showGateMissingConfig();
      } else {
        handleApiError(e);
      }
    } finally {
      generateRequestInFlight = false;
    }
  }

  function applyState(s) {
    state = s;
    if (!s) return;
    // 历史回看是只读的同一套 feed；后台 refresh 不得把当前轮塞回正在回看的 slides。
    if (reviewMode) return;
    updateUndoButtons(s);
    updateReviewAffordances();

    if (!s.configured && !s.round) {
      stopNextRoundWatch();
      stopPolling();
      loading.classList.add('hidden');
      showGateMissingConfig();
      return;
    }

    const hasRound = !!(s.round && Array.isArray(s.round.items) && s.round.items.length);
    const playable = hasRound && !s.round.isComplete;

    // `generating` may mean the *next* round is being prefetched in the
    // background. Never cover or pause a still-playable current round for it.
    if (playable) {
      cancelLoadingGrace();
      loadingShownForRound = 0;
      stopPolling();
      hideLoading();
      if (builtRound !== s.round.number) {
        buildRound(s.round);
      } else {
        syncRound(s.round);
      }
      if (!started) {
        showGateReady();
      } else {
        gate.classList.add('hidden');
      }
      ensureNextRoundPrefetch();
      return;
    }

    stopNextRoundWatch();

    if (s.error) {
      loadingShownForRound = 0;
      stopPolling();
      setLoading('生成失败', s.error, true);
      return;
    }

    if (!hasRound) {
      ensurePolling();
      setLoading('正在准备推荐…', '正在读取反馈与记忆，搜索 B 站。');
      if (!s.generating) requestGenerate();
      return;
    }

    // The current round is complete. A ready prefetched batch is normally
    // promoted synchronously by /api/feedback; this screen only appears while
    // the prefetch is still running or matters are being recovered.
    // Do not flash the full-screen spinner immediately: a prefetch that was
    // almost done will promote within a few hundred ms. Poll fast during the
    // grace window and only cover the feed if we really have to wait.
    ensurePolling(250);
    const waitingRound = Number(s.round.number);
    if (loadingShownForRound === waitingRound) {
      if (!s.generating) requestGenerate();
      return;
    }
    if (!loadingGraceTimer) {
      loadingGraceTimer = setTimeout(() => {
        loadingGraceTimer = 0;
        const cur = state;
        if (!cur || !cur.round || !cur.round.isComplete || !cur.round.number ||
            Number(cur.round.number) !== waitingRound || cur.error) return;
        loadingShownForRound = waitingRound;
        setLoading('即将进入下一轮…', '下一轮正在生成，完成后自动切换。');
        if (!cur.generating) requestGenerate();
      }, 800);
    }
    if (!s.generating) requestGenerate();
  }

  function slideIndex(node) {
    return Number(node.dataset.index);
  }

  function slideAt(index) {
    return feed.querySelector('.slide[data-index="' + index + '"]');
  }

  function setSlideRating(index, verdict) {
    const slide = slideAt(index);
    if (!slide) return;
    const rated = verdict !== null && verdict !== undefined;
    slide.classList.toggle('rated', rated);
    slide.querySelectorAll('.voteBtn').forEach((btn) => {
      btn.disabled = slide.dataset.sending === '1';
      btn.classList.toggle('active', rated && Number(btn.dataset.vote) === Number(verdict));
    });
    if (rated) {
      slide.querySelector('.hint').textContent = verdict === 1
        ? '已喜欢 · 点 ✕ 改票'
        : '已不喜欢 · 点 ♥ 改票';
    } else {
      slide.querySelector('.hint').textContent = '上滑跳过 · 记为不喜欢';
    }
  }

  function setSlideSending(slide, sending) {
    if (!slide) return;
    slide.dataset.sending = sending ? '1' : '0';
    slide.querySelectorAll('.voteBtn').forEach((btn) => {
      btn.disabled = sending;
    });
  }

  function formatPublished(epochSec) {
    const sec = Number(epochSec) || 0;
    if (!sec) return '';
    const days = Math.floor(Date.now() / 1000 - sec) / 86400;
    if (days < 1) return '今天';
    if (days < 2) return '昨天';
    if (days < 7) return Math.floor(days) + '天前';
    const d = new Date(sec * 1000);
    const now = new Date();
    return d.getFullYear() === now.getFullYear()
      ? (d.getMonth() + 1) + '/' + d.getDate()
      : d.getFullYear() + '/' + (d.getMonth() + 1) + '/' + d.getDate();
  }

  function formatByline(item) {
    return [item.creator, item.duration, formatPublished(item.pubdate), item.isHot ? '热门' : '']
      .filter(Boolean).join(' · ');
  }

  function playerUrl(item) {
    const q = new URLSearchParams({
      isOutside: 'true',
      bvid: item.bvid,
      p: '1',
      danmaku: '0',
      high_quality: '1',
      autoplay: '1',
    });
    if (item.aid) q.set('aid', String(item.aid));
    if (item.cid) q.set('cid', String(item.cid));
    return 'https://player.bilibili.com/player.html?' + q.toString();
  }

  function buildRound(round) {
    stopNextRoundWatch();
    nextRoundPrefetchAsked = '';
    if (commentsOpen) {
      commentsOpen = false;
      commentFetchSeq++;
      commentSheet.classList.add('hidden');
    }
    if (playerGesture) cancelPlayerGesture();
    hidePlayerDock();
    hidePlayerGesture();
    hideCenterGlyph();
    activeVideoLandscape = false;
    builtRound = round.number;
    roundNumber = round.number;
    items = round.items.slice();
    feed.innerHTML = '';
    activeIndex = -1;

    items.forEach((item, index) => {
      const slide = slideTpl.content.firstElementChild.cloneNode(true);
      slide.dataset.index = String(index);
      const cover = item.coverUrl || '';
      if (cover) {
        slide.querySelector('.bg').style.backgroundImage = 'url("' + cover.replace(/"/g, '%22') + '")';
        slide.querySelector('.cover').style.backgroundImage = 'url("' + cover.replace(/"/g, '%22') + '")';
      }
      slide.querySelector('.round-label').textContent = (reviewMode ? '回看 · ' : '') + '第 ' + round.number + ' 轮';
      slide.querySelector('.count-label').textContent = (index + 1) + ' / ' + items.length;
      slide.querySelector('.title').textContent = item.title || '';
      slide.querySelector('.byline').textContent = formatByline(item);
      slide.querySelector('.why').textContent = item.why ? '推荐理由：' + item.why : '';
      const whyToggle = slide.querySelector('.why-toggle');
      whyToggle.classList.toggle('hidden', !item.why);
      whyToggle.addEventListener('click', () => {
        const why = slide.querySelector('.why');
        const opening = why.classList.contains('hidden');
        why.classList.toggle('hidden', !opening);
        why.classList.toggle('open', opening);
        whyToggle.setAttribute('aria-expanded', opening ? 'true' : 'false');
        whyToggle.textContent = opening ? '收起' : '推荐理由';
      });

      const frame = slide.querySelector('.video-frame');
      frame.addEventListener('load', () => {
        if (frame.src && frame.src !== 'about:blank') {
          frame.classList.add('loaded');
          slide.querySelector('.video-shell').classList.add('has-video');
        }
      });
      const stage = slide.querySelector('.stage');
      if (stage) {
        stage.addEventListener('pointerdown', (ev) => beginPlayerGesture(ev, stage, index));
        stage.addEventListener('contextmenu', (ev) => ev.preventDefault());
      }
      const progressSlider = slide.querySelector('.video-progress-slider');
      if (progressSlider) {
        progressSlider.addEventListener('input', () => {
          if (index !== activeIndex || activeDurationSec <= 0) return;
          showPlayerDock(0);
          progressDragging = true;
          const targetMs = (Number(progressSlider.value) / 1000) * activeDurationSec * 1000;
          updateProgressUi(targetMs);
        });
        progressSlider.addEventListener('change', () => {
          if (index !== activeIndex) return;
          progressDragging = false;
          const targetMs = (Number(progressSlider.value) / 1000) * activeDurationSec * 1000;
          const t = seekPlayerTo(targetMs);
          showPlayerGesture('↔', '已定位到 ' + formatClock(Math.floor(t / 1000)), 750);
          showPlayerDock(nativeIsPlaying ? 2600 : 0);
        });
      }
      const rotateBtn = slide.querySelector('.player-rotate');
      if (rotateBtn) rotateBtn.addEventListener('click', (ev) => {
        ev.stopPropagation();
        if (index === activeIndex) toggleLandscapeVideo();
      });
      const commentsBtn = slide.querySelector('.comments-toggle');
      if (commentsBtn) commentsBtn.addEventListener('click', (ev) => {
        ev.stopPropagation();
        if (index === activeIndex) openComments(index);
      });
      slide.querySelectorAll('.voteBtn').forEach((btn) => {
        btn.addEventListener('click', () => onVote(index, Number(btn.dataset.vote)));
      });
      const danmuBtn = slide.querySelector('.danmu-toggle');
      if (danmuBtn) {
        danmuBtn.classList.toggle('active', danmakuEnabled);
        danmuBtn.setAttribute('aria-pressed', danmakuEnabled ? 'true' : 'false');
        danmuBtn.addEventListener('click', toggleDanmaku);
      }
      slide.querySelector('.undo-btn').addEventListener('click', undoLastVote);
      slide.querySelector('.me-btn').addEventListener('click', () => openSheet(activeSheetTab));
      const reviewBack = slide.querySelector('.review-back');
      if (reviewBack) reviewBack.addEventListener('click', (ev) => { ev.stopPropagation(); exitRoundReview(); });
      const reviewPrev = slide.querySelector('.review-prev-btn');
      if (reviewPrev) reviewPrev.addEventListener('click', (ev) => { ev.stopPropagation(); openPreviousRoundReview(); });
      const immersiveExit = slide.querySelector('.immersive-exit');
      if (immersiveExit) immersiveExit.addEventListener('click', (ev) => { ev.stopPropagation(); exitImmersive(); });
      feed.appendChild(slide);
      setSlideRating(index, item.verdict);
      if (reviewMode) {
        slide.querySelectorAll('.voteBtn').forEach((btn) => { btn.disabled = true; });
        slide.querySelector('.hint').textContent = item.verdict === 1 ? '历史回看 · 已喜欢' : '历史回看 · 已不喜欢';
      }
    });

    const end = document.createElement('section');
    end.dataset.index = String(items.length);
    if (reviewMode) {
      end.className = 'slide end-slide review-end-slide';
      end.innerHTML = '<div class="review-end-kicker">历史回看</div><h2>第 ' + round.number + ' 轮回看结束</h2>' +
        '<p>在每轮的第一张继续下滑，可以看更早一轮。</p>' +
        '<button class="review-end-back primaryBtn" type="button">回到当前轮</button>';
      end.querySelector('.review-end-back').addEventListener('click', exitRoundReview);
    } else {
      end.className = 'slide end-slide';
      end.innerHTML = '<div class="spinner"></div><h2>正在生成下一轮…</h2>';
    }
    feed.appendChild(end);

    let firstUnrated = items.findIndex((i) => i.verdict === null || i.verdict === undefined);
    if (firstUnrated < 0) firstUnrated = Math.max(0, items.length - 1);
    if (reviewMode) {
      bootIndex = 0;
    } else if (reviewRestoreIndex >= 0) {
      bootIndex = Math.max(0, Math.min(items.length - 1, reviewRestoreIndex));
      reviewRestoreIndex = -1;
    } else {
      bootIndex = firstUnrated;
    }

    if (started) {
      // A seamless promotion happens while the previous swipe/fling may still
      // be settling. Kill that momentum and ignore its scroll events, otherwise
      // the first slide of the new round gets auto-marked as 不喜欢.
      suppressScrollUntil = Date.now() + 800;
      clearTimeout(scrollTimer);
      scrollTimer = 0;
      const prevOverflowY = feed.style.overflowY;
      feed.style.overflowY = 'hidden';
      feed.scrollTop = bootIndex * feed.clientHeight;
      requestAnimationFrame(() => {
        feed.scrollTop = bootIndex * feed.clientHeight;
        activeIndex = bootIndex;
        activateSlide(bootIndex, true);
      });
      setTimeout(() => {
        feed.scrollTop = bootIndex * feed.clientHeight;
        feed.style.overflowY = prevOverflowY;
      }, 380);
    }
    updateUndoButtons(state);
    updateReviewAffordances();
    updateImmersiveControls();
  }

  function syncRound(round) {
    if (!round || round.number !== roundNumber) return;
    items = round.items.slice();
    items.forEach((item, index) => setSlideRating(index, item.verdict));
  }

  function startFeed() {
    if (started || !items.length) return;
    started = true;
    userPaused = false;
    gate.classList.add('hidden');
    activeIndex = bootIndex;
    requestAnimationFrame(() => {
      feed.scrollTop = bootIndex * feed.clientHeight;
      activateSlide(bootIndex, true);
    });
  }

  function activateSlide(index, force = false) {
    if (!started) return;
    if (!force && index === activeIndex) return;
    if (playerGesture) cancelPlayerGesture();
    hidePlayerDock();
    hidePlayerGesture();
    hideCenterGlyph();
    if (activeIndex >= 0 && activeIndex < items.length) {
      const prev = slideAt(activeIndex);
      if (prev) prev.classList.remove('playing');
      if (isNative) { try { window.BiliApp.pauseVideo(); } catch (_) {} }
      const oldFrame = prev && prev.querySelector('.video-frame');
      if (oldFrame) {
        oldFrame.src = 'about:blank';
        oldFrame.classList.remove('loaded');
        oldFrame.dataset.loadedFor = '';
        prev.querySelector('.video-shell').classList.remove('has-video');
      }
    }
    activeIndex = index;
    if (index < 0 || index >= items.length) {
      activeProgressFill = null;
      activeProgressSlider = null;
      activeDurationSec = 0;
      activeTimeLabel = null;
      currentPositionMs = 0;
      progressDragging = false;
      activeVideoLandscape = false;
      lastTimeSecond = -1;
      clearDanmaku();
      return;
    }
    const slide = slideAt(index);
    if (!slide) return;
    slide.classList.add('playing');
    const item = items[index];
    userPaused = false;
    activeVideoLandscape = false;
    updateRotateButton();
    activeProgressFill = slide.querySelector('.video-progress-fill');
    activeProgressSlider = slide.querySelector('.video-progress-slider');
    activeDurationSec = Math.max(0, Number(item.durationSec) || 0);
    activeTimeLabel = slide.querySelector('.video-time');
    lastTimeSecond = -1;
    currentPositionMs = 0;
    progressDragging = false;
    if (activeTimeLabel) activeTimeLabel.textContent = '0:00 / ' + formatClock(activeDurationSec);
    if (activeProgressFill) activeProgressFill.style.transform = 'scaleX(0)';
    if (activeProgressSlider) {
      activeProgressSlider.value = '0';
      activeProgressSlider.style.setProperty('--progress', '0%');
      activeProgressSlider.disabled = activeDurationSec <= 0;
    }
    if (isNative) {
      loadDanmaku(item);
      if (nativePlayingBvid !== item.bvid) {
        nativePlayingBvid = item.bvid;
        document.documentElement.classList.remove('video-ready');
      }
      try {
        window.BiliApp.playVideo(item.bvid, String(item.cid || 0), String(item.aid || 0));
      } catch (e) {
        showToast('播放器调用失败：' + e.message);
      }
      const next = items[index + 1];
      if (next && (next.verdict === null || next.verdict === undefined) &&
          typeof window.BiliApp.preloadVideo === 'function') {
        try {
          window.BiliApp.preloadVideo(next.bvid, String(next.cid || 0), String(next.aid || 0));
        } catch (_) { /* preload is best-effort; normal playback still works */ }
      }
      ensureNextRoundPrefetch();
      return;
    }
    const frame = slide.querySelector('.video-frame');
    if (frame.dataset.loadedFor !== item.bvid) {
      frame.dataset.loadedFor = item.bvid;
      frame.classList.remove('loaded');
      slide.querySelector('.video-shell').classList.remove('has-video');
      frame.src = playerUrl(item);
    }
    ensureNextRoundPrefetch();
  }

  async function onVote(index, vote, sourceOverride) {
    if (reviewMode) { showToast('历史回看只读，不能改票'); return; }
    if (!started || !items[index]) return;
    const existingVerdict = items[index].verdict;
    if (existingVerdict !== null && existingVerdict !== undefined && Number(existingVerdict) === vote) return;
    const slide = slideAt(index);
    if (!slide || slide.dataset.sending === '1') return;
    const oldRoundNumber = roundNumber;
    setSlideSending(slide, true);
    try {
      const payload = {
        bvid: items[index].bvid,
        verdict: vote,
        source: sourceOverride || (vote === 1 ? 'button_like' : 'button_dislike'),
      };
      const watchedSec = watchedSecFor(items[index]);
      if (watchedSec !== null) payload.watchedSec = watchedSec;
      const s = await api('/api/feedback', {
        method: 'POST',
        body: JSON.stringify(payload),
      });
      if (s.round && s.round.number === oldRoundNumber) syncRound(s.round);
      setSlideSending(slide, false);
      setSlideRating(index, vote);
      applyState(s);
      if (s.round && s.round.number === oldRoundNumber && !s.round.isComplete && index + 1 < s.round.items.length) {
        showToast(sourceOverride === 'immersive_timeout' ? '没点喜欢 · 记为不喜欢，下一条'
          : (vote === 1 ? '已喜欢 · 滑回上一条可改票' : '已不喜欢 · 滑回上一条可改票'));
        goToSlide(index + 1);
      }
    } catch (e) {
      setSlideSending(slide, false);
      showToast(e.message || '提交失败，请重试');
      if (e.status === 401) showFatalGate(e.message || '连接已失效。');
    }
  }

  async function undoLastVote() {
    if (reviewMode) { showToast('历史回看只读，不能撤回'); return; }
    if (undoInFlight || !state || !state.canUndo) return;
    undoInFlight = true;
    const oldRoundNumber = roundNumber;
    const target = state.undoBvid || '';
    try {
      const s = await api('/api/undo', { method: 'POST', body: '{}' });
      if (s.round && s.round.number === oldRoundNumber) syncRound(s.round);
      applyState(s);
      if (s.round && s.round.number === oldRoundNumber && target) {
        const idx = items.findIndex((it) => it.bvid === target);
        if (idx >= 0) {
          showToast('已撤回，请重新选择');
          goToSlide(idx);
        }
      }
    } catch (e) {
      showToast(e.message || '撤回失败，请重试');
    } finally {
      undoInFlight = false;
    }
  }

  function goToSlide(index) {
    const target = Math.max(0, Math.min(index, items.length));
    if (target === activeIndex) return;
    feed.scrollTo({ top: target * feed.clientHeight, behavior: 'smooth' });
  }

  function onScrollSettled() {
    if (!started || !feed.clientHeight) return;
    if (Date.now() < suppressScrollUntil) return;
    const maxIndex = items.length;
    let index = Math.round(feed.scrollTop / feed.clientHeight);
    index = Math.max(0, Math.min(maxIndex, index));
    if (index === activeIndex) return;
    feedbackChain = feedbackChain
      .then(() => advanceActive(index))
      .catch((e) => { handleApiError(e); });
  }

  async function advanceActive(newIndex) {
    if (!started) return;
    if (newIndex === activeIndex) return;
    const oldIndex = activeIndex;
    const activeRoundNumber = roundNumber;
    if (!reviewMode && newIndex > oldIndex) {
      for (let k = Math.max(0, oldIndex); k < newIndex; k++) {
        if (k >= items.length) break;
        const item = items[k];
        if (item.verdict !== null && item.verdict !== undefined) continue;
        const payload = { bvid: item.bvid, verdict: 0, source: 'swipe' };
        const watchedSec = watchedSecFor(item);
        if (watchedSec !== null) payload.watchedSec = watchedSec;
        const s = await api('/api/feedback', {
          method: 'POST',
          body: JSON.stringify(payload),
        });
        if (s.round && s.round.number === activeRoundNumber) syncRound(s.round);
        setSlideRating(k, 0);
        if (!s.round || s.round.number !== activeRoundNumber || s.round.isComplete) {
          applyState(s);
          return;
        }
      }
    }
    // 让 activateSlide 自己把 activeIndex 从旧值切到新值（它会先停掉旧视频并加载新视频）。
    activateSlide(newIndex);
  }

  startBtn.addEventListener('click', () => {
    if (!token) return;
    if (state && !state.configured) {
      showSetupGuide(1);
      return;
    }
    if (state && state.configured && state.round && !state.round.isComplete) {
      startFeed();
    } else {
      refresh();
    }
  });

  retryBtn.addEventListener('click', () => {
    if (!state || state.error) requestGenerate(true);
    else refresh();
  });

  reloadBtn.addEventListener('click', () => { refresh(); });

  feed.addEventListener('scroll', () => {
    clearTimeout(scrollTimer);
    scrollTimer = setTimeout(onScrollSettled, 130);
  }, { passive: true });

  // Pull down from the first slide to step back one completed round.
  feed.addEventListener('touchstart', (e) => {
    if (!started || reviewOpening || e.touches.length !== 1) return;
    if (activeIndex !== 0 || feed.scrollTop > 2) return;
    if (e.target && e.target.closest && e.target.closest('input,button,.player-dock')) return;
    const t = e.touches[0];
    pullReview = { id: t.identifier, x: t.clientX, y: t.clientY, lastX: t.clientX, lastY: t.clientY };
  }, { passive: true });
  feed.addEventListener('touchmove', (e) => {
    if (!pullReview || e.touches.length !== 1) return;
    const t = e.touches[0];
    if (t.identifier !== pullReview.id) return;
    pullReview.lastX = t.clientX;
    pullReview.lastY = t.clientY;
  }, { passive: true });
  feed.addEventListener('touchend', (e) => {
    if (!pullReview) return;
    const g = pullReview;
    pullReview = null;
    const t = e.changedTouches && e.changedTouches[0];
    if (!t || t.identifier !== g.id) return;
    const dy = t.clientY - g.y, dx = t.clientX - g.x;
    if (dy >= 72 && Math.abs(dx) < dy && activeIndex === 0 && feed.scrollTop <= 2) openPreviousRoundReview();
  }, { passive: true });
  feed.addEventListener('touchcancel', () => { pullReview = null; });
  feed.addEventListener('wheel', (e) => {
    if (e.deltaY < -40 && activeIndex === 0 && feed.scrollTop <= 0) {
      e.preventDefault();
      openPreviousRoundReview();
    }
  }, { passive: false });

  window.addEventListener('resize', () => {
    if (started && activeIndex >= 0) {
      requestAnimationFrame(() => { feed.scrollTop = activeIndex * feed.clientHeight; });
    }
  });

  // ------------------------------------------------------------ 我的：记忆 / 历史 / 设置 / 账号

  function el(tag, className, text) {
    const node = document.createElement(tag);
    if (className) node.className = className;
    if (text !== undefined && text !== null) node.textContent = String(text);
    return node;
  }

  function formatWhen(ms) {
    const n = Number(ms || 0);
    if (!n) return '尚未更新';
    const d = new Date(n);
    if (isNaN(d.getTime())) return '';
    return d.toLocaleString('zh-CN', { month: 'numeric', day: 'numeric', hour: '2-digit', minute: '2-digit' });
  }

  function stopQrPolling() {
    if (qrPollTimer) { clearInterval(qrPollTimer); qrPollTimer = 0; }
  }

  function closeSheet() {
    if (!sheetOpen) return;
    sheetOpen = false;
    meSheet.classList.add('hidden');
    stopQrPolling();
    if (isNative && started && !userPaused) {
      try { window.BiliApp.resumeVideo(); } catch (_) {}
    }
  }

  function selectSheetTab(tab) {
    if (!sheetPanels[tab]) tab = 'memory';
    activeSheetTab = tab;
    sheetTabs.forEach((btn) => btn.classList.toggle('active', btn.dataset.sheet === tab));
    Object.keys(sheetPanels).forEach((k) => sheetPanels[k].classList.toggle('hidden', k !== tab));
    stopQrPolling();
    if (tab === 'memory') loadMemory();
    else if (tab === 'history') loadHistory();
    else if (tab === 'settings') loadSettingsForm();
    else loadAccount(false);
  }

  function openSheet(tab) {
    if (!token) return;
    sheetOpen = true;
    meSheet.classList.remove('hidden');
    if (isNative) { try { window.BiliApp.pauseVideo(); } catch (_) {} }
    selectSheetTab(tab || 'memory');
  }

  function setPanelStatus(node, text, cls) {
    node.textContent = text || '';
    node.className = 'panel-status' + (cls ? ' ' + cls : '');
  }

  async function loadMemory() {
    const panel = sheetPanels.memory;
    panel.innerHTML = '<div class="empty-state">读取中…</div>';
    try {
      const env = await api('/api/memory');
      let st = null;
      let ex = null;
      try { st = await api('/api/state'); } catch (_) {}
      try { ex = await api('/api/experiment/status'); } catch (_) {}
      renderMemory(env.memory || {}, st, ex);
    } catch (e) {
      panel.innerHTML = '';
      panel.appendChild(el('div', 'empty-state', '读取失败：' + e.message));
    }
  }

  function agentModeName(mode) {
    return ({
      exploit: '延续', adjacent: '边界', explore: '探索', probe: '探测',
      wildcard: '惊喜', fun: '有趣',
    })[mode] || mode || '未标记';
  }

  function renderAgentTop(panel, m, st, ex) {
    const traits = Array.isArray(m.traits) ? m.traits : [];
    const hero = el('div', 'agent-hero');
    hero.appendChild(el('div', 'agent-kicker', 'AGENT · 匿名策略'));
    const strategyBlock = el('div', 'agent-strategy-block');
    strategyBlock.appendChild(el('span', 'agent-strategy-label', '当前 Agent 策略匿名 ID'));
    strategyBlock.appendChild(el('code', 'agent-strategy-id',
      (ex && ex.strategyAnonId) ? ex.strategyAnonId : '—'));
    hero.appendChild(strategyBlock);
    hero.appendChild(el('h2', '', '每轮验证一个偏好假设'));
    hero.appendChild(el('p', 'agent-hero-copy', 'TasteLedger v2 · 每轮 5 条 · 异步预取'));
    const facts = el('div', 'agent-facts');
    facts.appendChild(el('span', 'agent-fact', '信念 ' + traits.length + ' 条'));
    facts.appendChild(el('span', 'agent-fact', '未决 ' + (Array.isArray(m.openQuestions) ? m.openQuestions.length : 0) + ' 个'));
    facts.appendChild(el('span', 'agent-fact', '搜索经验 ' + (Array.isArray(m.searchTips) ? m.searchTips.length : 0) + ' 条'));
    hero.appendChild(facts);
    panel.appendChild(hero);

    const live = el('div', 'agent-live');
    const liveHead = el('div', 'agent-live-head');
    liveHead.appendChild(el('span', 'agent-live-title', '正在进行的实验'));
    const round = st && st.round ? st.round : null;
    const pref = st && st.prefetch ? st.prefetch : null;
    let status = '空闲';
    if (!st) status = '状态未知';
    else if (!st.configured) status = '未配置模型';
    else if (round && !round.isComplete) status = '第 ' + round.number + ' 轮 · 进行中';
    else if (pref && pref.status === 'generating') status = '预取第 ' + (pref.number || '下一') + ' 轮 · 进行中';
    else if (pref && pref.status === 'ready') status = '预取第 ' + (pref.number || '下一') + ' 轮 · 已就绪';
    else if (round && round.isComplete) status = '第 ' + round.number + ' 轮 · 已完成';
    liveHead.appendChild(el('span', 'agent-live-status', status));
    live.appendChild(liveHead);
    function liveLine(label, text, valueClass) {
      const line = el('div', 'agent-live-line');
      line.appendChild(el('span', 'agent-live-label', label));
      line.appendChild(el('span', valueClass || '', text));
      live.appendChild(line);
      return line;
    }
    if (round) {
      const ritems = Array.isArray(round.items) ? round.items : [];
      const rated = ritems.filter((x) => x.verdict === 0 || x.verdict === 1).length;
      const bar = el('div', 'agent-progress');
      const fill = el('i', '');
      fill.style.width = Math.round(rated / Math.max(1, ritems.length) * 100) + '%';
      bar.appendChild(fill);
      live.appendChild(bar);
      liveLine('进度', rated + ' / ' + ritems.length + ' 条');
      if (ritems.length) {
        const counts = {};
        ritems.forEach((x) => { const k = agentModeName(x.mode); counts[k] = (counts[k] || 0) + 1; });
        liveLine('模式', Object.keys(counts).map((k) => k + '×' + counts[k]).join(' · '));
      }
      if (round.goal) {
        const goalLine = liveLine('本轮假设', round.goal, 'agent-goal');
        goalLine.classList.add('agent-goal-line');
        goalLine.addEventListener('click', () => goalLine.classList.toggle('open'));
      }
    }
    if (pref && pref.status === 'generating') liveLine('后台', '预取第 ' + (pref.number || '下一') + ' 轮 · 进行中');
    else if (pref && pref.status === 'failed') liveLine('后台', '预取 · 失败');
    if (ex) {
      let expText = '未加入 Agent 改进计划';
      if (ex.optIn) expText = ex.enrolled
        ? '已加入 · ID ' + String(ex.userId || '').slice(-6)
        : '已同意 · 未连接';
      if (ex.optIn && ex.enrolled) {
        const anon = ex.strategyAnonId || ex.pendingStrategyAnonId || '';
        if (anon) expText += ' · ' + anon + (ex.assignmentPending && !ex.strategyAnonId ? '（下轮生效）' : '');
      }
      liveLine('实验参与', expText);
    }
    panel.appendChild(live);

    const flowTitle = el('div', 'agent-section-title', 'Agent 框架');
    flowTitle.appendChild(el('span', 'agent-section-sub', '每轮 5 条'));
    panel.appendChild(flowTitle);
    const steps = [
      ['读信念账本', '获取偏好假设、正反证据与不确定度。'],
      ['确定假设', '确定验证假设与模式配额。'],
      ['搜索核验', '调用 B 站搜索、详情、字幕、评论等工具。'],
      ['提交候选', '提交 5 条；标注模式、topic、理由与假设。'],
      ['更新证据', '按反馈、观看比例与完成度更新证据。'],
      ['反思预取', '更新记忆并预取下一轮。'],
    ];
    const flow = el('div', 'agent-flow');
    steps.forEach((s, i) => {
      const node = el('div', 'agent-node');
      node.appendChild(el('span', 'agent-num', String(i + 1).padStart(2, '0')));
      const body = el('div', 'agent-node-body');
      body.appendChild(el('div', 'agent-node-title', s[0]));
      body.appendChild(el('div', 'agent-node-text', s[1]));
      node.appendChild(body);
      flow.appendChild(node);
      if (i < steps.length - 1) flow.appendChild(el('div', 'agent-arrow', '↓'));
    });
    panel.appendChild(flow);
  }

  function renderMemory(m, st, ex) {
    const panel = sheetPanels.memory;
    panel.innerHTML = '';
    renderAgentTop(panel, m, st, ex);

    const summary = el('div', 'memory-summary');
    summary.appendChild(el('div', 'agent-recap-kicker', '上轮总结'));
    summary.appendChild(el('div', 'learned', m.lastLearned || '暂无复盘。完成一轮后显示。'));
    if (m.lastUncertain) summary.appendChild(el('div', 'uncertain', '未决：' + m.lastUncertain));
    const traitCount = Array.isArray(m.traits) ? m.traits.length : 0;
    summary.appendChild(el('div', 'memory-meta', '更新：' + formatWhen(m.updatedAt) + ' · 信念 ' + traitCount + ' 条'));
    panel.appendChild(summary);

    const head = el('div', 'panel-actions');
    const refresh = el('button', 'pill small', '刷新');
    refresh.type = 'button'; refresh.addEventListener('click', loadMemory);
    const clear = el('button', 'pill small danger', '清空记忆');
    clear.type = 'button';
    clear.addEventListener('click', async () => {
      if (!window.confirm('清空全部记忆？历史评价不受影响。')) return;
      try {
        await api('/api/memory/clear', { method: 'POST', body: '{}' });
        await loadMemory();
        showToast('记忆已清空');
      } catch (e) { showToast('清空失败：' + e.message); }
    });
    head.appendChild(refresh); head.appendChild(clear);
    panel.appendChild(head);

    appendTraits(panel, Array.isArray(m.traits) ? m.traits : []);
    appendStringList(panel, '未决问题', Array.isArray(m.openQuestions) ? m.openQuestions : [], 'openQuestions');
    appendStringList(panel, '搜索经验', Array.isArray(m.searchTips) ? m.searchTips : [], 'searchTips');

    if (m.recentContext) {
      const rc = el('div', 'recent-context');
      rc.appendChild(el('strong', '', '近期情境'));
      rc.appendChild(el('div', '', m.recentContext));
      panel.appendChild(rc);
    }
    panel.appendChild(el('p', 'panel-note', '仅保存在本机。删除后不再用于后续反思。'));
  }

  function appendTraits(panel, traits) {
    const title = el('div', 'section-title');
    title.appendChild(el('span', '', '信念账本'));
    title.appendChild(el('span', 'count', traits.length ? traits.length + ' 条' : ''));
    panel.appendChild(title);
    if (!traits.length) {
      panel.appendChild(el('div', 'empty-state', '暂无偏好假设。'));
      return;
    }
    traits.forEach((t, i) => {
      if (!t) return;
      const row = el('div', 'mem-item');
      const content = el('div', 'mem-content');
      content.appendChild(el('div', 'mem-text', t.statement || ''));
      const meta = el('div', 'mem-meta');
      if (t.scope) meta.appendChild(el('span', 'chip', t.scope));
      if (t.strength) meta.appendChild(el('span', 'chip', '强度：' + t.strength));
      if (t.status) meta.appendChild(el('span', 'chip', '状态：' + ({
        candidate: '待验证', watch: '观察中', trusted: '已验证', parked: '暂停',
      }[t.status] || t.status)));
      if (typeof t.posteriorLike === 'number') meta.appendChild(el('span', 'chip', '喜欢率 ' + Math.round(t.posteriorLike * 100) + '%'));
      if (typeof t.trials === 'number') meta.appendChild(el('span', 'chip', '尝试 ' + t.trials + ' 次'));
      if (Array.isArray(t.evidenceRounds) && t.evidenceRounds.length) meta.appendChild(el('span', 'chip', '轮次 ' + t.evidenceRounds.join('、')));
      if (meta.children.length) content.appendChild(meta);
      if (t.nextTest) content.appendChild(el('div', 'agent-next-test', '下轮验证：' + t.nextTest));
      const del = el('button', 'mem-del', '×');
      del.type = 'button'; del.title = '删除记忆';
      del.addEventListener('click', () => deleteMemory('traits', i));
      row.appendChild(content); row.appendChild(del);
      panel.appendChild(row);
    });
  }

  function appendStringList(panel, heading, list, kind) {
    const title = el('div', 'section-title');
    title.appendChild(el('span', '', heading));
    title.appendChild(el('span', 'count', list.length ? list.length + ' 条' : ''));
    panel.appendChild(title);
    if (!list.length) {
      panel.appendChild(el('div', 'empty-state', kind === 'openQuestions' ? '暂无未决问题。' : '暂无搜索经验。'));
      return;
    }
    list.forEach((text, i) => {
      const row = el('div', 'mem-item');
      const content = el('div', 'mem-content');
      content.appendChild(el('div', 'mem-text', text));
      const del = el('button', 'mem-del', '×');
      del.type = 'button'; del.title = '删除记忆';
      del.addEventListener('click', () => deleteMemory(kind, i));
      row.appendChild(content); row.appendChild(del);
      panel.appendChild(row);
    });
  }

  async function deleteMemory(kind, index) {
    try {
      await api('/api/memory/delete', { method: 'POST', body: JSON.stringify({ kind, index }) });
      await loadMemory();
      showToast('已删除记忆');
    } catch (e) { showToast('删除失败：' + e.message); }
  }

  async function loadHistory() {
    const panel = sheetPanels.history;
    panel.innerHTML = '<div class="empty-state">读取中…</div>';
    try {
      const h = await api('/api/history');
      renderHistory(Array.isArray(h.rounds) ? h.rounds : []);
    } catch (e) {
      panel.innerHTML = '';
      panel.appendChild(el('div', 'empty-state', '读取失败：' + e.message));
    }
  }

  function renderHistory(rounds) {
    const panel = sheetPanels.history;
    panel.innerHTML = '';
    if (!rounds.length) {
      panel.appendChild(el('div', 'empty-state', '暂无历史。完成一轮后显示。'));
      return;
    }
    rounds.forEach((r) => {
      const card = el('div', 'history-card');
      const head = el('div', 'history-head');
      head.appendChild(el('div', 'history-round', '第 ' + r.number + ' 轮'));
      head.appendChild(el('div', 'history-date', formatWhen(r.submittedAt)));
      card.appendChild(head);
      if (r.goal) card.appendChild(el('div', 'history-goal', r.goal));
      const items = Array.isArray(r.items) ? r.items : [];
      const knownPred = items.filter((it) => typeof it.predictedLike === 'number' && (it.verdict === 0 || it.verdict === 1));
      const predictedHit = knownPred.filter((it) => (it.predictedLike >= 0.5) === (it.verdict === 1)).length;
      const explored = items.filter((it) => it.mode && it.mode !== 'exploit');
      const exploreHit = explored.filter((it) => it.verdict === 1).length;
      if (knownPred.length || explored.length) {
        const exp = el('details', 'history-experiment');
        const summary = el('summary', 'history-experiment-summary');
        summary.appendChild(el('span', 'experiment-label', '本轮实验'));
        if (knownPred.length) summary.appendChild(el('span', 'experiment-stat', '预测命中 ' + predictedHit + '/' + knownPred.length));
        if (explored.length) summary.appendChild(el('span', 'experiment-stat', '探索命中 ' + exploreHit + '/' + explored.length));
        exp.appendChild(summary);
        if (knownPred.length || items.some((it) => it.probe)) {
          const report = el('div', 'experiment-body');
          items.forEach((it) => {
            const hasGuess = typeof it.predictedLike === 'number';
            const hasVote = it.verdict === 0 || it.verdict === 1;
            const hit = hasGuess && hasVote ? (it.predictedLike >= 0.5) === (it.verdict === 1) : null;
            const line = el('div', 'experiment-row');
            const top = el('div', 'experiment-row-top');
const modeNames = { exploit: '延续', adjacent: '边界', explore: '探索', wildcard: '惊喜', fun: '有趣', probe: '探测' };
            top.appendChild(el('span', 'experiment-mode ' + (it.mode || ''), modeNames[it.mode] || it.mode || '未标记'));
            if (it.topic) top.appendChild(el('span', 'experiment-topic', it.topic));
            if (hasGuess) top.appendChild(el('span', 'experiment-guess', '预测 ' + Math.round(it.predictedLike * 100) + '%'));
            if (hit !== null) top.appendChild(el('span', 'experiment-hit ' + (hit ? 'hit' : 'miss'), hit ? '猜中' : '未中'));
            if (typeof it.watchRatio === 'number') top.appendChild(el('span', 'experiment-watch', '观看 ' + Math.round(it.watchRatio * 100) + '%'));
            line.appendChild(top);
            line.appendChild(el('div', 'experiment-title', it.title || ''));
            if (it.probe) line.appendChild(el('div', 'experiment-probe', '验证：' + it.probe));
            report.appendChild(line);
          });
          if (r.critic && !r.critic.error) {
            const note = el('div', 'experiment-critic');
            if (r.critic.weakestBvid) {
              const weak = items.find((it) => it.bvid === r.critic.weakestBvid);
              note.textContent = '质检 · 最弱：' + (weak ? '《' + weak.title + '》 ' : '') +
                (r.critic.category ? '[' + r.critic.category + '] ' : '') + (r.critic.reason || '');
            } else {
              note.textContent = '质检：无明显弱项';
            }
            report.appendChild(note);
          }
          exp.appendChild(report);
        }
        card.appendChild(exp);
      }
      const list = el('div', 'history-items');
      items.forEach((it) => {
        const row = el('div', 'history-item');
        const like = it.verdict === 1;
        row.appendChild(el('span', 'history-vote ' + (like ? 'like' : 'dislike'), like ? '♥' : '✕'));
        row.appendChild(el('span', '', it.title || ''));
        list.appendChild(row);
      });
      card.appendChild(list);
      if (r.learned) card.appendChild(el('div', 'history-learned', '本轮总结：' + r.learned));
      panel.appendChild(card);
    });
  }

  function settingsStatus(text, cls) {
    setPanelStatus(document.getElementById('settingsStatus'), text, cls);
  }

  function setSettingsBusy(busy) {
    settingsBusy = busy;
    const a = document.getElementById('saveSettingsBtn');
    const b = document.getElementById('testSettingsBtn');
    if (a) a.disabled = busy;
    if (b) b.disabled = busy;
  }

  function setContextStatus(text, cls) {
    const node = document.getElementById('contextTransferStatus');
    if (!node) return;
    node.className = 'panel-status' + (cls ? ' ' + cls : '');
    node.textContent = text || '';
  }

  function setContextBusy(busy) {
    contextTransferBusy = !!busy;
    for (const id of ['exportContextBtn', 'importContextBtn']) {
      const b = document.getElementById(id);
      if (b) b.disabled = !!busy;
    }
  }

  function contextFileStamp() {
    const d = new Date();
    const p = (n) => String(n).padStart(2, '0');
    return d.getFullYear() + p(d.getMonth() + 1) + p(d.getDate()) + '-' + p(d.getHours()) + p(d.getMinutes());
  }

  async function exportPreferenceContext() {
    if (contextTransferBusy) return;
    setContextBusy(true);
    setContextStatus('正在整理偏好上下文…', '');
    try {
      const bundle = await api('/api/context/export');
      if (!bundle || bundle.format !== 'bililoop.context') throw new Error('导出内容格式不正确');
      const filename = 'BiliLoop-context-' + contextFileStamp() + '.json';
      contextExportName = filename;
      const text = JSON.stringify(bundle, null, 2);
      if (isNative && typeof window.BiliApp.exportContextFile === 'function') {
        contextTransferKind = 'export';
        window.BiliApp.exportContextFile(filename, text);
        return;
      }
      const blob = new Blob([text], { type: 'application/json' });
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url; a.download = filename;
      document.body.appendChild(a); a.click(); a.remove();
      setTimeout(() => URL.revokeObjectURL(url), 1000);
      setContextBusy(false);
      const sm = bundle.summary || {};
      setContextStatus('已生成 ' + filename + '：' + (sm.rounds || 0) + ' 轮历史 · ' + (sm.beliefs || 0) + ' 条信念。', 'ok');
      showToast('偏好上下文已导出');
    } catch (e) {
      setContextBusy(false);
      setContextStatus('导出失败：' + (e.message || e), 'err');
    }
  }

  async function receiveContextText(text) {
    setContextBusy(true);
    try {
      if (!text || !text.trim()) throw new Error('文件是空的。');
      let bundle;
      try {
        bundle = JSON.parse(text.replace(/^\uFEFF/, ''));
      } catch (_) {
        throw new Error('文件不是有效的 JSON。');
      }
      if (!bundle || bundle.format !== 'bililoop.context') throw new Error('这不是 BiliLoop 的偏好上下文文件。');
      setContextStatus('正在校验上下文…', '');
      const preview = await api('/api/context/preview', { method: 'POST', body: JSON.stringify(bundle) });
      const sm = preview.summary || {};
      const message = '将用这份上下文替换本机的偏好、证据账本和已完成的历史。\n\n' +
        '将导入：' + (sm.rounds || 0) + ' 轮历史 · ' + (sm.ratings || 0) + ' 条评价 · ' +
        (sm.beliefs || 0) + ' 条信念 · ' + (sm.openQuestions || 0) + ' 个待解问题\n\n' +
        '本机当前轮、待看队列和撤销记录会清除；模型 API、B 站登录、其他设置和实验身份不变。\n\n继续导入吗？';
      if (!window.confirm(message)) {
        setContextBusy(false);
        setContextStatus('已取消导入。', '');
        return;
      }
      setContextStatus('正在导入上下文…', '');
      const result = await api('/api/context/import', { method: 'POST', body: JSON.stringify(bundle) });
      const rs = result.summary || {};
      setContextBusy(false);
      setContextStatus('已导入 ' + (rs.rounds || 0) + ' 轮历史 · ' + (rs.beliefs || 0) + ' 条信念，正在回到开始页。', 'ok');
      showToast('偏好上下文已导入');
      try { sessionStorage.setItem('bliContextFlash', '已导入 ' + (rs.rounds || 0) + ' 轮历史，按你的偏好继续刷。'); } catch (_) {}
      if (isNative) { try { window.BiliApp.stopVideo(); } catch (_) {} }
      setTimeout(() => { window.location.reload(); }, 500);
    } catch (e) {
      setContextBusy(false);
      setContextStatus('导入失败：' + (e.message || e), 'err');
    }
  }

  async function importPreferenceContext() {
    if (contextTransferBusy) return;
    setContextBusy(true);
    setContextStatus('请选择 BiliLoop 上下文 JSON 文件…', '');
    contextTransferKind = 'import';
    if (isNative && typeof window.BiliApp.importContextFile === 'function') {
      window.BiliApp.importContextFile();
      return;
    }
    const input = document.getElementById('contextImportFile');
    if (input) { input.value = ''; input.click(); }
  }

  window.onContextTransferResult = function (ok, message) {
    setContextBusy(false);
    const cancelled = String(message || '').indexOf('取消') >= 0;
    if (ok && contextTransferKind === 'export') {
      setContextStatus('已导出：' + contextExportName + '。只在本机保存，请自行妥善保管。', 'ok');
      showToast('偏好上下文已导出');
    } else {
      setContextStatus(message || (ok ? '完成。' : '操作失败。'), ok ? 'ok' : (cancelled ? '' : 'err'));
      if (ok) showToast(message || '偏好上下文已导出');
    }
    contextTransferKind = '';
  };
  window.onContextImportText = function (text) {
    receiveContextText(text);
  };

  function collectSettings() {
    return {
      apiBaseUrl: document.getElementById('setBase').value.trim(),
      apiKey: document.getElementById('setKey').value.trim(),
      model: document.getElementById('setModel').value.trim(),
      maxDurationMinutes: Number(document.getElementById('setDuration').value || 20),
      explorationMode: document.getElementById('setMode').value,
      enableWebSearch: document.getElementById('setWeb').checked,
      immersiveMode: document.getElementById('setImmersive').checked,
      immersiveChosen: true,
      extraPreferenceNote: document.getElementById('setExtra').value.trim(),
      avoidTopics: document.getElementById('setAvoid').value.trim(),
    };
  }

  async function loadSettingsForm() {
    settingsStatus('读取中…', '');
    try {
      const s = await api('/api/settings');
      document.getElementById('setBase').value = s.apiBaseUrl || '';
      document.getElementById('setKey').value = s.apiKey || '';
      document.getElementById('setModel').value = s.model || '';
      document.getElementById('setDuration').value = (s.maxDurationMinutes === undefined || s.maxDurationMinutes === null) ? 20 : s.maxDurationMinutes;
      document.getElementById('setMode').value = s.explorationMode || 'balanced';
      document.getElementById('setWeb').checked = s.enableWebSearch !== false;
      document.getElementById('setImmersive').checked = s.immersiveMode === true;
      setImmersive(s.immersiveMode === true);
      document.getElementById('setExtra').value = s.extraPreferenceNote || '';
      document.getElementById('setAvoid').value = s.avoidTopics || '';
      settingsStatus((s.apiKey && s.apiBaseUrl && s.model) ? '当前模型：' + s.model : '未配置 API', '');
      refreshExperimentSettingUI();
      loadAppVersion({silent: true});
    } catch (e) {
      settingsStatus('读取失败：' + e.message, 'err');
    }
  }

  function formatAppVersion(versionName, versionCode) {
    const name = versionName ? 'v' + versionName : '未知版本';
    return (versionCode === undefined || versionCode === null) ? name : name + ' (' + versionCode + ')';
  }

  async function loadAppVersion(opts) {
    const el = document.getElementById('updateCurrentVersion');
    try {
      const info = await api('/api/app/info');
      if (el) el.textContent = formatAppVersion(info.versionName, info.versionCode);
      if (info.remindersEnabled !== undefined) {
        updateRemindersEnabled = info.remindersEnabled !== false;
        const remind = document.getElementById('setUpdateRemind');
        if (remind) remind.checked = updateRemindersEnabled;
      }
      return info;
    } catch (e) {
      if (el) el.textContent = '读取失败';
      if (!opts || !opts.silent) throw e;
    }
  }

  function setUpdateStatus(text, cls) {
    const node = document.getElementById('updateStatus');
    if (!node) return;
    node.textContent = text || '';
    node.className = 'panel-status' + (cls ? ' ' + cls : '');
  }

  async function checkAppUpdate() {
    if (updateBusy) return;
    const btn = document.getElementById('checkUpdateBtn');
    const dl = document.getElementById('downloadUpdateBtn');
    if (!btn || !dl) return;
    updateBusy = true; btn.disabled = true;
    updateUrl = '';
    dl.classList.add('hidden');
    setUpdateStatus('正在检查更新…', '');
    try {
      const r = await api('/api/update/check');
      const cur = r.current || {};
      const curName = cur.versionName || r.installedVersionName || '';
      const curCode = (cur.versionCode !== undefined) ? cur.versionCode : r.installedVersionCode;
      const curEl = document.getElementById('updateCurrentVersion');
      if (curEl) curEl.textContent = formatAppVersion(curName, curCode);
      if (r.updateAvailable && r.latest) {
        const latest = r.latest;
        let msg = '发现新版本 ' + formatAppVersion(latest.versionName, latest.versionCode);
        if (latest.releaseNotes) msg += '\n' + latest.releaseNotes;
        setUpdateStatus(msg, 'ok');
        if (latest.apkUrl) {
          updateUrl = latest.apkUrl;
          dl.classList.remove('hidden');
        }
      } else if (r.latest) {
        setUpdateStatus('已是最新版本。', 'ok');
      } else {
        setUpdateStatus('已是最新版本（服务端尚未登记发布版本）。', 'ok');
      }
    } catch (e) {
      setUpdateStatus(e.message || '检查更新失败，请稍后重试', 'err');
    } finally {
      updateBusy = false; btn.disabled = false;
    }
  }

  function openUpdateDownload() {
    if (!updateUrl) return;
    if (openDownloadUrl(updateUrl)) {
      setUpdateStatus('已打开下载链接，请在浏览器中下载 APK 后安装。', 'ok');
    } else {
      setUpdateStatus('无法打开下载链接：' + updateUrl, 'err');
    }
  }

  function openDownloadUrl(url) {
    if (!url) return false;
    try {
      if (isNative && window.BiliApp && typeof window.BiliApp.openExternalUrl === 'function') {
        window.BiliApp.openExternalUrl(url);
      } else {
        window.open(url, '_blank');
      }
      return true;
    } catch (_) {
      return false;
    }
  }

  async function saveUpdateReminders(enabled) {
    try {
      const r = await api('/api/update/prefs', { method: 'POST', body: JSON.stringify({ remindersEnabled: !!enabled }) });
      updateRemindersEnabled = r.remindersEnabled !== false;
      const cb = document.getElementById('setUpdateRemind');
      if (cb) cb.checked = updateRemindersEnabled;
      return true;
    } catch (e) {
      setUpdateStatus('保存提醒设置失败：' + (e.message || '请重试'), 'err');
      return false;
    }
  }

  function showUpdatePrompt(r) {
    if (!r || !r.latest || !r.updateAvailable) return;
    const latest = r.latest;
    updatePromptLatest = latest;
    const cur = r.current || {};
    document.getElementById('updatePromptTitle').textContent = 'v' + (latest.versionName || '') + ' 已发布';
    document.getElementById('updatePromptMeta').textContent =
      '当前 ' + formatAppVersion(cur.versionName || r.installedVersionName, cur.versionCode !== undefined ? cur.versionCode : r.installedVersionCode) +
      '  →  最新 ' + formatAppVersion(latest.versionName, latest.versionCode);
    document.getElementById('updatePromptNotes').textContent = latest.releaseNotes || '发现新版本，建议更新后继续使用。';
    document.getElementById('updateNoRemind').checked = false;
    document.getElementById('updatePromptNowBtn').disabled = !latest.apkUrl;
    document.getElementById('updatePrompt').classList.remove('hidden');
  }

  function hideUpdatePrompt() {
    document.getElementById('updatePrompt').classList.add('hidden');
    updatePromptLatest = null;
  }

  async function dismissUpdatePrompt(withDownload) {
    const noRemind = document.getElementById('updateNoRemind').checked;
    let saved = true;
    if (noRemind) saved = await saveUpdateReminders(false);
    const url = updatePromptLatest && updatePromptLatest.apkUrl ? updatePromptLatest.apkUrl : '';
    hideUpdatePrompt();
    if (!saved) return;
    if (withDownload) {
      if (!openDownloadUrl(url)) {
        showToast('没有可用的下载链接');
      } else {
        showToast(noRemind ? '已关闭启动更新提醒，正在打开下载…' : '已打开下载链接');
      }
    } else if (noRemind) {
      showToast('已关闭启动更新提醒，可在 设置 → 检查更新 里重新开启');
    }
  }

  function bootOverlayVisible() {
    return ['consentOverlay', 'modeChooser', 'setupWizard'].some((id) => {
      const el = document.getElementById(id);
      return !!(el && !el.classList.contains('hidden'));
    });
  }

  async function autoCheckUpdateOnLaunch() {
    if (updateAutoChecked) return;
    if (bootOverlayVisible()) {
      setTimeout(autoCheckUpdateOnLaunch, 1500);
      return;
    }
    updateAutoChecked = true;
    try {
      const info = await api('/api/app/info');
      updateRemindersEnabled = info.remindersEnabled !== false;
      const cb = document.getElementById('setUpdateRemind');
      if (cb) cb.checked = updateRemindersEnabled;
      if (!updateRemindersEnabled) return;
      if (info.autoCheckAllowed === false) return;
      const r = await api('/api/update/check');
      if (r.updateAvailable && r.latest) showUpdatePrompt(r);
    } catch (_) {
      // Startup check is best-effort: never block or nag on a network error.
    }
  }

  async function saveSettingsForm(announce) {
    if (settingsBusy) return false;
    setSettingsBusy(true);
    settingsStatus('保存中…', '');
    try {
      const r = await api('/api/settings', { method: 'POST', body: JSON.stringify(collectSettings()) });
      if (r && r.settings) {
        const on = r.settings.immersiveMode === true;
        setImmersive(on);
        document.getElementById('setImmersive').checked = on;
      }
      if (announce !== false) settingsStatus('已保存', 'ok');
      return true;
    } catch (e) {
      settingsStatus('保存失败：' + e.message, 'err');
      return false;
    } finally {
      setSettingsBusy(false);
    }
  }

  async function renderAccount(a) {
    const box = document.getElementById('accountStatus');
    const loginBox = document.getElementById('loginBox');
    const start = document.getElementById('startLoginBtn');
    const logout = document.getElementById('logoutBtn');
    box.innerHTML = '';
    if (a && a.loggedIn) {
      box.classList.add('logged');
      box.appendChild(el('strong', '', '已登录 · ' + (a.uname || 'B 站用户')));
      const uid = el('div', 'account-uid', 'UID ' + (a.mid || '') + ' · 收藏夹用于冷启动');
      box.appendChild(uid);
      start.classList.add('hidden'); logout.classList.remove('hidden');
      loginBox.classList.add('hidden'); stopQrPolling();
    } else {
      box.classList.remove('logged');
      box.appendChild(el('strong', '', '未登录'));
      const uid = el('div', 'account-uid', '不登录也可正常使用。');
      box.appendChild(uid);
      start.classList.remove('hidden'); logout.classList.add('hidden');
    }
  }

  async function loadAccount(refreshFlag) {
    try {
      const a = await api('/api/bili/status' + (refreshFlag ? '?refresh=1' : ''));
      await renderAccount(a);
      if (refreshFlag) showToast(a.loggedIn ? '登录有效' : '未登录');
    } catch (e) {
      const box = document.getElementById('accountStatus');
      box.classList.remove('logged');
      box.textContent = '读取失败：' + e.message;
    }
  }

  async function startLogin() {
    stopQrPolling();
    const loginBox = document.getElementById('loginBox');
    const img = document.getElementById('loginQr');
    const msg = document.getElementById('loginMessage');
    const start = document.getElementById('startLoginBtn');
    start.disabled = true;
    loginBox.classList.remove('hidden');
    img.removeAttribute('src');
    msg.textContent = '正在生成二维码…';
    try {
      const q = await api('/api/bili/login/start', { method: 'POST', body: '{}' });
      currentQrKey = q.qrcodeKey || '';
      img.src = q.imageDataUrl || '';
      msg.textContent = '用哔哩哔哩客户端扫码';
      start.disabled = false;
      start.textContent = '刷新二维码';
      qrPollTimer = setInterval(pollLogin, 2000);
      setTimeout(pollLogin, 700);
    } catch (e) {
      start.disabled = false;
      msg.textContent = '生成失败：' + e.message;
      showToast('生成失败：' + e.message);
    }
  }

  async function pollLogin() {
    if (!currentQrKey || activeSheetTab !== 'account' || !sheetOpen) { stopQrPolling(); return; }
    try {
      const r = await api('/api/bili/login/poll?key=' + encodeURIComponent(currentQrKey));
      const msg = document.getElementById('loginMessage');
      if (r.message) msg.textContent = r.message;
      if (r.status === 'confirmed') {
        stopQrPolling();
        document.getElementById('loginBox').classList.add('hidden');
        await renderAccount(r.account || { loggedIn: true, uname: '', mid: 0 });
        showToast('登录成功');
        refresh();
      } else if (r.status === 'expired' || r.status === 'error') {
        stopQrPolling();
        document.getElementById('startLoginBtn').textContent = '重新生成二维码';
      }
    } catch (e) {
      stopQrPolling();
      document.getElementById('loginMessage').textContent = '状态查询失败：' + e.message;
    }
  }

  async function logoutBili() {
    if (!window.confirm('退出 B 站账号？将失去收藏夹冷启动与高清晰度。')) return;
    try {
      const a = await api('/api/bili/logout', { method: 'POST', body: '{}' });
      await renderAccount(a);
      document.getElementById('loginBox').classList.add('hidden');
      showToast('已退出 B 站账号');
    } catch (e) { showToast('退出失败：' + e.message); }
  }

  sheetTabs.forEach((btn) => btn.addEventListener('click', () => selectSheetTab(btn.dataset.sheet)));
  closeMe.addEventListener('click', closeSheet);
  closeCommentsBtn.addEventListener('click', closeComments);
  commentSheet.addEventListener('click', (ev) => {
    if (ev.target === commentSheet) closeComments();
  });
  gateSettingsBtn.addEventListener('click', () => openSheet('settings'));
  document.getElementById('checkUpdateBtn').addEventListener('click', checkAppUpdate);
  document.getElementById('downloadUpdateBtn').addEventListener('click', openUpdateDownload);
  document.getElementById('setUpdateRemind').addEventListener('change', async (ev) => {
    const box = ev.target;
    const desired = !!box.checked;
    box.disabled = true;
    const ok = await saveUpdateReminders(desired);
    if (!ok) box.checked = !desired;
    else setUpdateStatus(desired
      ? '已开启启动时自动检查和更新提示。'
      : '已关闭启动更新提醒；仍可随时手动检查更新。', 'ok');
    box.disabled = false;
  });
  document.getElementById('updatePromptNowBtn').addEventListener('click', () => dismissUpdatePrompt(true));
  document.getElementById('updatePromptLaterBtn').addEventListener('click', () => dismissUpdatePrompt(false));
  document.getElementById('updatePromptCloseBtn').addEventListener('click', () => dismissUpdatePrompt(false));
  document.getElementById('saveSettingsBtn').addEventListener('click', async () => {
    if (await saveSettingsForm(true)) { refresh(); }
  });
  document.getElementById('savePrefsBtn').addEventListener('click', async () => {
    if (await saveSettingsForm(true)) {
      showToast('偏好与浏览模式已保存');
      refresh();
    }
  });
  document.getElementById('reopenSetupBtn').addEventListener('click', () => {
    closeSheet();
    showSetupGuide(1);
  });
  document.getElementById('setupApiSaveBtn').addEventListener('click', setupApiSaveAndTest);
  document.getElementById('setupApiContinueBtn').addEventListener('click', () => showSetupStep(2));
  document.getElementById('setupApiSkipBtn').addEventListener('click', () => showSetupStep(2));
  document.getElementById('setupLoginBtn').addEventListener('click', startSetupLogin);
  document.getElementById('setupLoginSkipBtn').addEventListener('click', () => finishSetupGuide('skip'));
  document.getElementById('testSettingsBtn').addEventListener('click', async () => {
    if (!(await saveSettingsForm(false))) return;
    setSettingsBusy(true);
    settingsStatus('测试中…', '');
    try {
      const r = await api('/api/settings/test', { method: 'POST', body: '{}' });
      settingsStatus('连接成功：' + (r.reply || '模型响应正常'), 'ok');
    } catch (e) {
      settingsStatus('连接失败：' + e.message, 'err');
    } finally { setSettingsBusy(false); }
  });
  document.getElementById('startLoginBtn').addEventListener('click', startLogin);
  document.getElementById('logoutBtn').addEventListener('click', logoutBili);
  document.getElementById('refreshAccountBtn').addEventListener('click', () => loadAccount(true));
  document.getElementById('resetExperimentBtn').addEventListener('click', async () => {
    if (!window.confirm('清空轮次、历史和记忆？设置与 B 站登录保留。')) return;
    try {
      await api('/api/reset', { method: 'POST', body: '{}' });
      settingsStatus('已重置，正在重新冷启动…', 'ok');
      closeSheet();
      refresh();
    } catch (e) { settingsStatus('重置失败：' + e.message, 'err'); }
  });
  document.getElementById('exportContextBtn').addEventListener('click', exportPreferenceContext);
  document.getElementById('importContextBtn').addEventListener('click', importPreferenceContext);
  document.getElementById('contextImportFile').addEventListener('change', async (ev) => {
    const input = ev.target;
    const file = input.files && input.files[0];
    if (!file) { setContextBusy(false); return; }
    try {
      const text = await new Promise((resolve, reject) => {
        const r = new FileReader();
        r.onload = () => resolve(String(r.result || ''));
        r.onerror = () => reject(new Error('读取文件失败'));
        r.readAsText(file);
      });
      await receiveContextText(text);
    } catch (e) {
      setContextBusy(false);
      setContextStatus('读取失败：' + (e.message || e), 'err');
    } finally {
      input.value = '';
    }
  });

  function clearDanmakuNodes() {
    danmuNodes.forEach((n) => { try { n.el.remove(); } catch (_) {} });
    danmuNodes = [];
  }

  function clearDanmaku() {
    danmakuFetchSeq++;
    danmakuItems = [];
    danmuCurrentMs = 0;
    danmuClockBaseMs = 0;
    danmuClockBaseWall = 0;
    danmuClockRunning = false;
    danmuNextIndex = 0;
    clearDanmakuNodes();
  }

  function loadDanmaku(item) {
    clearDanmaku();
    const seq = danmakuFetchSeq;
    if (!isNative) return;
    const cid = Number(item && item.cid);
    if (!cid) return;
    api('/api/danmaku?cid=' + encodeURIComponent(String(cid)))
      .then((list) => {
        if (seq !== danmakuFetchSeq) return;
        danmakuItems = Array.isArray(list) ? list : [];
        danmuNextIndex = 0;
      })
      .catch(() => { if (seq === danmakuFetchSeq) danmakuItems = []; });
  }

  function spawnDanmaku(d) {
    if (!d || !d.text) return;
    const el = document.createElement('div');
    el.className = 'danmaku-item';
    el.textContent = String(d.text);
    const color = Number(d.color) || 0xffffff;
    el.style.color = '#' + color.toString(16).padStart(6, '0');
    if (Number(d.mode) === 5) el.style.fontWeight = '800';
    el.style.transform = 'translate3d(' + danmakuLayer.clientWidth + 'px,0,0)';
    danmakuLayer.appendChild(el);
    const width = el.offsetWidth || 80;
    const lanes = Math.max(4, Math.floor(danmakuLayer.clientHeight / 24));
    const lane = danmuNextLane % lanes;
    danmuNextLane++;
    danmuNodes.push({ el, time: Number(d.time) || 0, width, lane });
  }

  function danmakuTimeNow() {
    if (!danmuClockRunning) return danmuCurrentMs;
    return danmuClockBaseMs + Math.max(0, performance.now() - danmuClockBaseWall);
  }

  function onNativePlaying(playing) {
    if (playing) {
      if (!danmuClockRunning) {
        danmuClockBaseMs = danmuCurrentMs;
        danmuClockBaseWall = performance.now();
        danmuClockRunning = true;
      }
    } else if (danmuClockRunning) {
      danmuCurrentMs = danmakuTimeNow();
      danmuClockRunning = false;
    }
  }

  function stepDanmakuSpawns(nowMs) {
    if (!danmakuEnabled) return;
    let budget = 2;
    while (danmuNextIndex < danmakuItems.length) {
      const item = danmakuItems[danmuNextIndex];
      const when = (Number(item.time) || 0) * 1000;
      if (when > nowMs + 120) break;
      danmuNextIndex++;
      if (when < nowMs - 1500) continue;
      if (danmuNodes.length >= DANMAKU_MAX_NODES) continue;
      if (budget <= 0) continue;
      spawnDanmaku(item);
      budget--;
    }
  }

  function onNativeProgress(ms) {
    if (!isFinite(ms)) return;
    // The rewind gesture deliberately controls the position while the player is
    // paused; ignore trailing native progress events from before pause.
    if (playerGesture && playerGesture.mode === 'longpress' && playerGesture.side < 0) return;
    currentPositionMs = Math.max(0, ms);
    const watchedBvid = nativePlayingBvid || (activeIndex >= 0 && items[activeIndex] ? items[activeIndex].bvid : '');
    if (watchedBvid) recordWatched(watchedBvid, ms);
    const shown = danmakuTimeNow();
    if (ms + 1500 < shown) {
      clearDanmakuNodes();
      danmuNextIndex = 0;
      while (danmuNextIndex < danmakuItems.length &&
             (Number(danmakuItems[danmuNextIndex].time) || 0) * 1000 < ms - 100) danmuNextIndex++;
    }
    danmuCurrentMs = ms;
    danmuClockBaseMs = ms;
    danmuClockBaseWall = performance.now();
    danmuClockRunning = true;
    if (immersiveMode && !reviewMode && activeDurationSec > 0 &&
        ms >= activeDurationSec * 1000 - 50) {
      onNativeVideoEnded(nativePlayingBvid);
    }
  }

  function onNativeVideoEnded(bvid) {
    if (!immersiveMode || reviewMode || !started) return;
    if (bvid && nativePlayingBvid && String(bvid) !== nativePlayingBvid) return;
    if (activeIndex < 0 || activeIndex >= items.length) return;
    const item = items[activeIndex];
    const slide = slideAt(activeIndex);
    if (!item || !slide) return;
    if (item.verdict === 0 || item.verdict === 1) return;
    if (slide.dataset.sending === '1') return;
    onVote(activeIndex, 0, 'immersive_timeout');
  }

  function danmakuFrame() {
    const nowMs = danmakuTimeNow();
    const t = nowMs / 1000;
    if (!progressDragging) updateProgressUi(nowMs);
    for (let i = danmuNodes.length - 1; i >= 0; i--) {
      const n = danmuNodes[i];
      const progress = (t - n.time) / 8.5;
      if (progress >= 1) { n.el.remove(); danmuNodes.splice(i, 1); continue; }
      if (progress < 0) continue;
      const x = danmakuLayer.clientWidth - progress * (danmakuLayer.clientWidth + n.width);
      n.el.style.transform = 'translate3d(' + Math.round(x) + 'px,' + (n.lane * 24) + 'px,0)';
    }
    if (danmuClockRunning) stepDanmakuSpawns(nowMs);
    if (isNative) requestAnimationFrame(danmakuFrame);
  }

  function toggleDanmaku() {
    danmakuEnabled = !danmakuEnabled;
    danmakuLayer.classList.toggle('off', !danmakuEnabled);
    document.querySelectorAll('.danmu-toggle').forEach((b) => {
      b.classList.toggle('active', danmakuEnabled);
      b.setAttribute('aria-pressed', danmakuEnabled ? 'true' : 'false');
    });
    clearDanmakuNodes();
    if (danmakuEnabled) {
      danmuNextIndex = 0;
      const nowMs = danmakuTimeNow();
      while (danmuNextIndex < danmakuItems.length &&
             (Number(danmakuItems[danmuNextIndex].time) || 0) * 1000 < nowMs - 100) danmuNextIndex++;
    }
  }

  if (isNative) requestAnimationFrame(danmakuFrame);
  window.addEventListener('pointermove', onGesturePointerMove, { passive: true });
  window.addEventListener('pointerup', onGesturePointerUp);
  window.addEventListener('pointercancel', onGesturePointerCancel);

  window.onAndroidBack = function () {
    const modeChooser = document.getElementById('modeChooser');
    if (modeChooser && !modeChooser.classList.contains('hidden')) return true;
    const setupWizard = document.getElementById('setupWizard');
    if (setupWizard && !setupWizard.classList.contains('hidden')) { finishSetupGuide('skip'); return true; }
    if (commentsOpen) { closeComments(); return true; }
    if (sheetOpen) { closeSheet(); return true; }
    if (landscapeMode) { exitLandscapeVideo(); return true; }
    if (reviewMode) { exitRoundReview(); return true; }
    if (immersiveMode) { exitImmersive(); return true; }
    return false;
  };
  window.__onNativeVideoEvent = function (event, message) {
    if (event === 'ready') {
      document.documentElement.classList.add('video-ready');
    } else if (event === 'loading') {
      document.documentElement.classList.remove('video-ready');
    } else if (event === 'progress') {
      onNativeProgress(Number(message));
    } else if (event === 'playing') {
      nativeIsPlaying = message === '1';
      onNativePlaying(message === '1');
    } else if (event === 'videoSize') {
      onNativeVideoSize(message);
    } else if (event === 'ended') {
      onNativeVideoEnded(message);
    } else if (event === 'fallback') {
      document.documentElement.classList.remove('video-ready');
      showToast(message || '已切换到兼容画质');
    } else if (event === 'error') {
      document.documentElement.classList.remove('video-ready');
      showToast(message || '视频加载失败，上滑跳过');
    }
  };

  // ---- optional agent improvement plan: first-run consent + revoke ----
  function showConsentOverlay() {
    const overlay = document.getElementById('consentOverlay');
    if (overlay) overlay.classList.remove('hidden');
  }
  function hideConsentOverlay() {
    const overlay = document.getElementById('consentOverlay');
    if (overlay) overlay.classList.add('hidden');
  }
  function closeConsentPlan(accepted) {
    const modal = document.getElementById('consentPlanModal');
    const opt = document.getElementById('consentOptIn');
    planAccepted = !!accepted;
    if (opt) opt.checked = !!accepted;
    if (modal) modal.classList.add('hidden');
  }
  let planAccepted = false;
  let rejoinPending = false;
  function initModeChooserUI() {
    document.querySelectorAll('#modeChooser .mode-choice').forEach((b) => {
      b.addEventListener('click', () => chooseViewMode(b.dataset.mode || 'standard'));
    });
  }
  function initExperimentConsentUI() {
    const agree = document.getElementById('consentAgree');
    const optIn = document.getElementById('consentOptIn');
    const proceed = document.getElementById('consentContinue');
    const err = document.getElementById('consentError');
    const modal = document.getElementById('consentPlanModal');
    if (!agree || !optIn || !proceed) return;
    agree.addEventListener('change', () => { proceed.disabled = !agree.checked; });
    optIn.addEventListener('change', () => {
      if (optIn.checked) modal.classList.remove('hidden');
      else planAccepted = false;
    });
    document.getElementById('consentPlanCancel').addEventListener('click', () => {
      rejoinPending = false;
      closeConsentPlan(false);
    });
    document.getElementById('consentPlanAccept').addEventListener('click', async () => {
      closeConsentPlan(true);
      if (!rejoinPending) return;
      rejoinPending = false;
      try {
        const st = await api('/api/experiment/consent', {
          method: 'POST', body: JSON.stringify({ agreementAccepted: true, optIn: true }),
        });
        showToast(st.enrolled ? '已重新加入 Agent 改进计划' : '已重新加入，连接失败');
        refreshExperimentSettingUI();
      } catch (e) { showToast('重新加入失败：' + e.message); }
    });
    proceed.addEventListener('click', async () => {
      if (!agree.checked) return;
      const wants = !!planAccepted && optIn.checked;
      proceed.disabled = true;
      err.textContent = '正在保存并连接…';
      try {
        const st = await api('/api/experiment/consent', {
          method: 'POST', body: JSON.stringify({ agreementAccepted: true, optIn: wants }),
        });
        err.textContent = '';
        hideConsentOverlay();
        if (wants && !st.enrolled) showToast('已加入，连接失败，将自动重试');
        else if (wants) showToast('已加入 Agent 改进计划');
        refresh();
        refreshExperimentSettingUI();
        loadViewModeSetting();
      } catch (e) {
        err.textContent = (e && e.message) ? e.message : '保存失败，请重试';
        proceed.disabled = false;
      }
    });
    document.getElementById('experimentRetryBtn').addEventListener('click', async () => {
      try {
        await api('/api/experiment/retry', { method: 'POST', body: '{}' });
        showToast('已请求重试');
        setTimeout(refreshExperimentSettingUI, 1200);
      } catch (e) { showToast('重试失败：' + e.message); }
    });
    document.getElementById('experimentLeaveBtn').addEventListener('click', async () => {
      if (!window.confirm('退出 Agent 改进计划？将停止上报并清空待发送数据，实验策略下轮恢复。')) return;
      try {
        await api('/api/experiment/optout', { method: 'POST', body: '{}' });
        planAccepted = false;
        rejoinPending = false;
        if (optIn) optIn.checked = false;
        showToast('已退出 Agent 改进计划');
        refreshExperimentSettingUI();
      } catch (e) { showToast('退出失败：' + e.message); }
    });
    document.getElementById('experimentRollbackBtn').addEventListener('click', async () => {
      if (!window.confirm('回滚到 base 方法？将停止参与实验，恢复实验前的记忆快照与设置，并回到 base 策略。B站登录与模型 API Key 不会受影响。')) return;
      try {
        const r = await api('/api/experiment/rollback', { method: 'POST', body: JSON.stringify({ reason: 'manual' }) });
        showToast(r && r.contextRestored ? '已回滚到 base 方法（已恢复实验前快照）' : '已回滚到 base 方法');
        refreshExperimentSettingUI();
        refresh();
      } catch (e) { showToast('回滚失败：' + e.message); }
    });
    document.getElementById('experimentJoinBtn').addEventListener('click', () => {
      rejoinPending = true;
      planAccepted = false;
      if (optIn) optIn.checked = false;
      modal.classList.remove('hidden');
    });
    refreshConsentStatus();
  }
  async function refreshConsentStatus() {
    try {
      const st = await api('/api/experiment/status');
      if (!st.agreementAccepted) {
        // First run (or a new consent text): optional plan is deliberately off.
        const agree = document.getElementById('consentAgree');
        const opt = document.getElementById('consentOptIn');
        const proceed = document.getElementById('consentContinue');
        if (agree) agree.checked = false;
        if (opt) opt.checked = false;
        if (proceed) proceed.disabled = true;
        planAccepted = false;
        showConsentOverlay();
      }
      refreshExperimentSettingUI();
    } catch (_) {
      // Local endpoint failure must never block the rest of the app.
    }
  }
  async function refreshExperimentSettingUI() {
    const line = document.getElementById('experimentSettingStatus');
    if (!line) return;
    try {
      const st = await api('/api/experiment/status');
      if (!st.agreementAccepted) line.textContent = '尚未同意许可';
      else if (!st.optIn) line.textContent = '未加入';
      else if (!st.enrolled) line.textContent = '已同意，未连接' + (st.lastError ? '：' + st.lastError : '。');
      else line.textContent = '已加入 · ID ' + String(st.userId || '').slice(-8) + ' · 待上报 ' + (st.queuedEvents || 0) +
          (st.lastError ? ' · 错误：' + st.lastError : '');
      const anonEl = document.getElementById('currentStrategyAnonId');
      if (anonEl) anonEl.textContent = st.strategyAnonId ||
        ((st.optIn && st.enrolled) ? '同步中…' : '—');
      const retry = document.getElementById('experimentRetryBtn');
      const leave = document.getElementById('experimentLeaveBtn');
      const join = document.getElementById('experimentJoinBtn');
      if (retry) retry.classList.toggle('hidden', !st.optIn);
      if (leave) leave.classList.toggle('hidden', !st.optIn);
      if (join) join.classList.toggle('hidden', !st.agreementAccepted || !!st.optIn);
      const rollback = document.getElementById('experimentRollbackBtn');
      if (rollback) rollback.classList.toggle('hidden', !st.optIn);
    } catch (e) {
      line.textContent = '读取状态失败：' + e.message;
    }
  }

  try {
    const flash = sessionStorage.getItem('bliContextFlash');
    if (flash) {
      sessionStorage.removeItem('bliContextFlash');
      setTimeout(() => showToast(flash), 500);
    }
  } catch (_) {}
  if (!token) {
    showFatalGate('页面加载失败，请重启应用。');
  } else {
    updateImmersiveControls();
    refresh();
    initExperimentConsentUI();
    initModeChooserUI();
    loadViewModeSetting();
    setTimeout(autoCheckUpdateOnLaunch, 1000);
  }
})();
