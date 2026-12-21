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
  let activeDurationSec = 0;
  let activeTimeLabel = null;
  let lastTimeSecond = -1;
  let watchByBvid = Object.create(null);
  let sheetOpen = false;
  let activeSheetTab = 'memory';
  let qrPollTimer = 0;
  let currentQrKey = '';
  let nativePlayingBvid = '';
  let settingsBusy = false;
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

  function api(path, options = {}) {
    const headers = new Headers(options.headers || {});
    headers.set('X-BiliLoop-Token', token);
    if (options.body) headers.set('Content-Type', 'application/json');
    return fetch(path, { ...options, headers, cache: 'no-store' }).then(async (res) => {
      let data = null;
      const txt = await res.text();
      try { data = txt ? JSON.parse(txt) : null; } catch (_) { /* non-JSON error */ }
      if (!res.ok) {
        const msg = (data && data.error) ? data.error : ('网络请求失败（' + res.status + '）');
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
    const rec = watchByBvid[bvid] || (watchByBvid[bvid] = { maxMs: 0 });
    if (ms > rec.maxMs) rec.maxMs = ms;
  }

  function watchedSecFor(item) {
    if (!isNative || !item) return null;
    const rec = watchByBvid[item.bvid];
    if (!rec) return null;
    return Math.max(0, Math.round(rec.maxMs / 1000));
  }

  function showPlaybackHint(text) {
    const el = document.getElementById('playbackHint');
    if (!el) return;
    el.textContent = text;
    el.classList.add('show');
    clearTimeout(playbackHintTimer);
    playbackHintTimer = setTimeout(() => el.classList.remove('show'), 900);
  }

  function togglePlayback() {
    if (!isNative || !started) return;
    if (!document.documentElement.classList.contains('video-ready')) return;
    try {
      if (nativeIsPlaying) {
        userPaused = true;
        window.BiliApp.pauseVideo();
        showPlaybackHint('已暂停 · 点画面继续');
      } else {
        userPaused = false;
        window.BiliApp.resumeVideo();
        showPlaybackHint('继续播放');
      }
    } catch (_) {}
  }

  function updateUndoButtons(s) {
    const show = !!(s && s.canUndo && s.round && !s.round.isComplete);
    document.querySelectorAll('.undo-btn').forEach((b) => b.classList.toggle('hidden', !show));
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
    gateTitle.textContent = '需要配对';
    gateText.textContent = text;
    gateHint.textContent = '手机和电脑要在同一 Wi-Fi。';
    startBtn.classList.add('hidden');
    gateSettingsBtn.classList.add('hidden');
  }

  function showGateReady() {
    gate.classList.remove('hidden');
    gateTitle.textContent = '一条一条刷。';
    gateText.innerHTML = '自动播放。只选喜欢 / 不喜欢。<br>不用点开视频，也不用写理由。';
    gateHint.textContent = '点击开始后自动播放，可随时暂停或跳过。';
    startBtn.classList.remove('hidden');
    startBtn.textContent = '开始刷';
    gateSettingsBtn.classList.remove('hidden');
    gateSettingsBtn.textContent = '设置 API / 账号';
  }

  function showGateMissingConfig() {
    gate.classList.remove('hidden');
    gateTitle.textContent = '还差一步：接入模型';
    gateText.textContent = '请在“设置”里填好第三方 OpenAI 兼容 API（Base URL、API Key、模型），保存后会自动开始找片。';
    gateHint.textContent = 'B 站浏览无需登录；登录后可只读收藏夹并提升清晰度。';
    startBtn.classList.remove('hidden');
    startBtn.textContent = '重新检查';
    gateSettingsBtn.classList.remove('hidden');
    gateSettingsBtn.textContent = '去设置 API';
  }

  function setLoading(title, text, isError = false) {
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

  function ensurePolling() {
    if (!pollTimer) pollTimer = setInterval(() => { refresh(); }, 1600);
  }

  function stopPolling() {
    if (pollTimer) {
      clearInterval(pollTimer);
      pollTimer = 0;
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
      showFatalGate(e.message || '配对码不正确。');
      return;
    }
    setLoading('连接出了问题', (e && e.message) || '请稍后重试。', true);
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
    updateUndoButtons(s);

    if (!s.configured && !s.round) {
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
      return;
    }

    if (s.error) {
      stopPolling();
      setLoading('生成失败', s.error, true);
      return;
    }

    if (!hasRound) {
      ensurePolling();
      setLoading('正在准备这一波…', 'Agent 正在读取你的反馈与长期记忆，然后搜索 B 站。');
      if (!s.generating) requestGenerate();
      return;
    }

    // The current round is complete. A ready prefetched batch is normally
    // promoted synchronously by /api/feedback; this screen only appears while
    // the prefetch is still running or matters are being recovered.
    ensurePolling();
    setLoading('马上换下一波…', '下一波正在后台生成；准备好后自动接上，不会重播这一轮。');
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
        ? '已记录：喜欢 · 点 ✕ 可改成不喜欢'
        : '已记录：不喜欢 · 点 ♥ 可改成喜欢';
    } else {
      slide.querySelector('.hint').textContent = '上滑 = 不喜欢，直接下一条';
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
      slide.querySelector('.round-label').textContent = '第 ' + round.number + ' 轮';
      slide.querySelector('.count-label').textContent = (index + 1) + ' / ' + items.length;
      slide.querySelector('.title').textContent = item.title || '';
      slide.querySelector('.byline').textContent = formatByline(item);
      slide.querySelector('.why').textContent = item.why ? '为什么推：' + item.why : '';
      const whyToggle = slide.querySelector('.why-toggle');
      whyToggle.classList.toggle('hidden', !item.why);
      whyToggle.addEventListener('click', () => {
        const why = slide.querySelector('.why');
        const opening = why.classList.contains('hidden');
        why.classList.toggle('hidden', !opening);
        whyToggle.setAttribute('aria-expanded', opening ? 'true' : 'false');
        whyToggle.textContent = opening ? '收起理由' : '推荐理由';
      });

      const frame = slide.querySelector('.video-frame');
      frame.addEventListener('load', () => {
        if (frame.src && frame.src !== 'about:blank') {
          frame.classList.add('loaded');
          slide.querySelector('.video-shell').classList.add('has-video');
        }
      });
      slide.querySelector('.stage').addEventListener('click', togglePlayback);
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
      feed.appendChild(slide);
      setSlideRating(index, item.verdict);
    });

    const end = document.createElement('section');
    end.className = 'slide end-slide';
    end.dataset.index = String(items.length);
    end.innerHTML = '<div class="spinner"></div><h2>正在换下一波…</h2><p>你刚刚划走的也会算作不喜欢。<br>下一波 5 条马上来。</p>';
    feed.appendChild(end);

    let firstUnrated = items.findIndex((i) => i.verdict === null || i.verdict === undefined);
    if (firstUnrated < 0) firstUnrated = Math.max(0, items.length - 1);
    bootIndex = firstUnrated;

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
      activeDurationSec = 0;
      activeTimeLabel = null;
      lastTimeSecond = -1;
      clearDanmaku();
      return;
    }
    const slide = slideAt(index);
    if (!slide) return;
    slide.classList.add('playing');
    const item = items[index];
    userPaused = false;
    activeProgressFill = slide.querySelector('.video-progress-fill');
    activeDurationSec = Math.max(0, Number(item.durationSec) || 0);
    activeTimeLabel = slide.querySelector('.video-time');
    lastTimeSecond = -1;
    if (activeTimeLabel) activeTimeLabel.textContent = '0:00 / ' + formatClock(activeDurationSec);
    if (activeProgressFill) activeProgressFill.style.transform = 'scaleX(0)';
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
      return;
    }
    const frame = slide.querySelector('.video-frame');
    if (frame.dataset.loadedFor !== item.bvid) {
      frame.dataset.loadedFor = item.bvid;
      frame.classList.remove('loaded');
      slide.querySelector('.video-shell').classList.remove('has-video');
      frame.src = playerUrl(item);
    }
  }

  async function onVote(index, vote) {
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
        source: vote === 1 ? 'button_like' : 'button_dislike',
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
        showToast(vote === 1 ? '已记录：喜欢 · 滑回上一条可改票' : '已记录：不喜欢 · 滑回上一条可改成喜欢');
        goToSlide(index + 1);
      }
    } catch (e) {
      setSlideSending(slide, false);
      showToast(e.message || '提交失败，请再试一次');
      if (e.status === 401) showFatalGate(e.message || '配对码不正确。');
    }
  }

  async function undoLastVote() {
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
          showToast('已撤回上一票，请重新选择');
          goToSlide(idx);
        }
      }
    } catch (e) {
      showToast(e.message || '撤回失败，请再试一次');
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
    if (newIndex > oldIndex) {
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
    panel.innerHTML = '<div class="empty-state">正在读取本机记忆…</div>';
    try {
      const env = await api('/api/memory');
      renderMemory(env.memory || {});
    } catch (e) {
      panel.innerHTML = '';
      panel.appendChild(el('div', 'empty-state', '读取记忆失败：' + e.message));
    }
  }

  function renderMemory(m) {
    const panel = sheetPanels.memory;
    panel.innerHTML = '';

    const summary = el('div', 'memory-summary');
    summary.appendChild(el('div', 'learned', m.lastLearned || '还没有学到东西——刷几轮、点喜欢/不喜欢后，这里会长出你的画像。'));
    if (m.lastUncertain) summary.appendChild(el('div', 'uncertain', '还不确定：' + m.lastUncertain));
    const traitCount = Array.isArray(m.traits) ? m.traits.length : 0;
    summary.appendChild(el('div', 'memory-meta', '上次更新：' + formatWhen(m.updatedAt) + ' · 偏好 ' + traitCount + ' 条'));
    panel.appendChild(summary);

    const head = el('div', 'panel-actions');
    const refresh = el('button', 'pill small', '刷新记忆');
    refresh.type = 'button'; refresh.addEventListener('click', loadMemory);
    const clear = el('button', 'pill small danger', '清空全部记忆');
    clear.type = 'button';
    clear.addEventListener('click', async () => {
      if (!window.confirm('确定清空全部记忆吗？这会删除所有学到的偏好、未决问题和搜索经验，历史评价不受影响。')) return;
      try {
        const r = await api('/api/memory/clear', { method: 'POST', body: '{}' });
        renderMemory(r.memory || {});
        showToast('记忆已清空');
      } catch (e) { showToast('清空失败：' + e.message); }
    });
    head.appendChild(refresh); head.appendChild(clear);
    panel.appendChild(head);

    appendTraits(panel, Array.isArray(m.traits) ? m.traits : []);
    appendStringList(panel, '还在验证的问题', Array.isArray(m.openQuestions) ? m.openQuestions : [], 'openQuestions');
    appendStringList(panel, '搜索经验', Array.isArray(m.searchTips) ? m.searchTips : [], 'searchTips');

    if (m.recentContext) {
      const rc = el('div', 'recent-context');
      rc.appendChild(el('strong', '', '近期情境'));
      rc.appendChild(el('div', '', m.recentContext));
      panel.appendChild(rc);
    }
    panel.appendChild(el('p', 'panel-note', '记忆来自你的喜欢/不喜欢反馈，只保存在这台手机。你删除的条目不会被下一次反思恢复使用。'));
  }

  function appendTraits(panel, traits) {
    const title = el('div', 'section-title');
    title.appendChild(el('span', '', '我记住的偏好'));
    title.appendChild(el('span', 'count', traits.length ? traits.length + ' 条' : ''));
    panel.appendChild(title);
    if (!traits.length) {
      panel.appendChild(el('div', 'empty-state', '还没有稳定的偏好。像刷抖音一样点喜欢/不喜欢，Agent 会慢慢认识你。'));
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
      if (Array.isArray(t.evidenceRounds) && t.evidenceRounds.length) meta.appendChild(el('span', 'chip', '来自第 ' + t.evidenceRounds.join('、') + ' 轮'));
      if (meta.children.length) content.appendChild(meta);
      const del = el('button', 'mem-del', '×');
      del.type = 'button'; del.title = '删除这条记忆';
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
      panel.appendChild(el('div', 'empty-state', kind === 'openQuestions' ? '暂时没有待验证的问题。' : '暂时没有搜索经验。'));
      return;
    }
    list.forEach((text, i) => {
      const row = el('div', 'mem-item');
      const content = el('div', 'mem-content');
      content.appendChild(el('div', 'mem-text', text));
      const del = el('button', 'mem-del', '×');
      del.type = 'button'; del.title = '删除这条记忆';
      del.addEventListener('click', () => deleteMemory(kind, i));
      row.appendChild(content); row.appendChild(del);
      panel.appendChild(row);
    });
  }

  async function deleteMemory(kind, index) {
    try {
      const r = await api('/api/memory/delete', { method: 'POST', body: JSON.stringify({ kind, index }) });
      renderMemory(r.memory || {});
      showToast('已删除这条记忆');
    } catch (e) { showToast('删除失败：' + e.message); }
  }

  async function loadHistory() {
    const panel = sheetPanels.history;
    panel.innerHTML = '<div class="empty-state">正在读取历史…</div>';
    try {
      const h = await api('/api/history');
      renderHistory(Array.isArray(h.rounds) ? h.rounds : []);
    } catch (e) {
      panel.innerHTML = '';
      panel.appendChild(el('div', 'empty-state', '读取历史失败：' + e.message));
    }
  }

  function renderHistory(rounds) {
    const panel = sheetPanels.history;
    panel.innerHTML = '';
    if (!rounds.length) {
      panel.appendChild(el('div', 'empty-state', '还没有完成过一轮。刷完 5 条并作出判断后，这里会留下你的历史。'));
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
        if (knownPred.length) summary.appendChild(el('span', 'experiment-stat', '方向猜对 ' + predictedHit + '/' + knownPred.length));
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
            if (hasGuess) top.appendChild(el('span', 'experiment-guess', '猜 ' + Math.round(it.predictedLike * 100) + '%'));
            if (hit !== null) top.appendChild(el('span', 'experiment-hit ' + (hit ? 'hit' : 'miss'), hit ? '猜中' : '看走眼'));
            if (typeof it.watchRatio === 'number') top.appendChild(el('span', 'experiment-watch', '看 ' + Math.round(it.watchRatio * 100) + '%'));
            line.appendChild(top);
            line.appendChild(el('div', 'experiment-title', it.title || ''));
            if (it.probe) line.appendChild(el('div', 'experiment-probe', '想验证：' + it.probe));
            report.appendChild(line);
          });
          if (r.critic && !r.critic.error) {
            const note = el('div', 'experiment-critic');
            if (r.critic.weakestBvid) {
              const weak = items.find((it) => it.bvid === r.critic.weakestBvid);
              note.textContent = '影子评审 · 最弱：' + (weak ? '《' + weak.title + '》 ' : '') +
                (r.critic.category ? '[' + r.critic.category + '] ' : '') + (r.critic.reason || '');
            } else {
              note.textContent = '影子评审：这轮没有明显凑数项';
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
      if (r.learned) card.appendChild(el('div', 'history-learned', '这轮学到的：' + r.learned));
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

  function collectSettings() {
    return {
      apiBaseUrl: document.getElementById('setBase').value.trim(),
      apiKey: document.getElementById('setKey').value.trim(),
      model: document.getElementById('setModel').value.trim(),
      maxDurationMinutes: Number(document.getElementById('setDuration').value || 20),
      explorationMode: document.getElementById('setMode').value,
      enableWebSearch: document.getElementById('setWeb').checked,
      extraPreferenceNote: document.getElementById('setExtra').value.trim(),
      avoidTopics: document.getElementById('setAvoid').value.trim(),
    };
  }

  async function loadSettingsForm() {
    settingsStatus('读取设置…', '');
    try {
      const s = await api('/api/settings');
      document.getElementById('setBase').value = s.apiBaseUrl || '';
      document.getElementById('setKey').value = s.apiKey || '';
      document.getElementById('setModel').value = s.model || '';
      document.getElementById('setDuration').value = (s.maxDurationMinutes === undefined || s.maxDurationMinutes === null) ? 20 : s.maxDurationMinutes;
      document.getElementById('setMode').value = s.explorationMode || 'balanced';
      document.getElementById('setWeb').checked = s.enableWebSearch !== false;
      document.getElementById('setExtra').value = s.extraPreferenceNote || '';
      document.getElementById('setAvoid').value = s.avoidTopics || '';
      settingsStatus((s.apiKey && s.apiBaseUrl && s.model) ? '当前模型：' + s.model : '还未配置云端 API', '');
    } catch (e) {
      settingsStatus('读取设置失败：' + e.message, 'err');
    }
  }

  async function saveSettingsForm(announce) {
    if (settingsBusy) return false;
    setSettingsBusy(true);
    settingsStatus('正在保存…', '');
    try {
      await api('/api/settings', { method: 'POST', body: JSON.stringify(collectSettings()) });
      if (announce !== false) settingsStatus('已保存。点“开始刷”或关闭本页继续。', 'ok');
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
      box.appendChild(el('strong', '', '已登录：' + (a.uname || 'B站用户')));
      const uid = el('div', 'account-uid', 'UID ' + (a.mid || '') + ' · 收藏夹仅用于冷启动');
      box.appendChild(uid);
      start.classList.add('hidden'); logout.classList.remove('hidden');
      loginBox.classList.add('hidden'); stopQrPolling();
    } else {
      box.classList.remove('logged');
      box.appendChild(el('strong', '', '未登录 B 站账号'));
      const uid = el('div', 'account-uid', '不登录也可以正常刷、喜欢/不喜欢和生成下一波。');
      box.appendChild(uid);
      start.classList.remove('hidden'); logout.classList.add('hidden');
    }
  }

  async function loadAccount(refreshFlag) {
    try {
      const a = await api('/api/bili/status' + (refreshFlag ? '?refresh=1' : ''));
      await renderAccount(a);
      if (refreshFlag) showToast(a.loggedIn ? '登录状态有效' : '当前未登录 B 站');
    } catch (e) {
      const box = document.getElementById('accountStatus');
      box.classList.remove('logged');
      box.textContent = '读取账号状态失败：' + e.message;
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
    msg.textContent = '正在生成登录二维码…';
    try {
      const q = await api('/api/bili/login/start', { method: 'POST', body: '{}' });
      currentQrKey = q.qrcodeKey || '';
      img.src = q.imageDataUrl || '';
      msg.textContent = '打开哔哩哔哩手机客户端 → 扫一扫';
      start.disabled = false;
      start.textContent = '刷新登录二维码';
      qrPollTimer = setInterval(pollLogin, 2000);
      setTimeout(pollLogin, 700);
    } catch (e) {
      start.disabled = false;
      msg.textContent = '生成二维码失败：' + e.message;
      showToast('生成登录二维码失败：' + e.message);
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
        showToast('B 站登录成功');
        refresh();
      } else if (r.status === 'expired' || r.status === 'error') {
        stopQrPolling();
        document.getElementById('startLoginBtn').textContent = '重新生成登录二维码';
      }
    } catch (e) {
      stopQrPolling();
      document.getElementById('loginMessage').textContent = '查询登录状态失败：' + e.message;
    }
  }

  async function logoutBili() {
    if (!window.confirm('退出 B 站账号？退出后收藏夹冷启动和更高清晰度将不可用，已经生成的推荐不受影响。')) return;
    try {
      const a = await api('/api/bili/logout', { method: 'POST', body: '{}' });
      await renderAccount(a);
      document.getElementById('loginBox').classList.add('hidden');
      showToast('已退出 B 站账号');
    } catch (e) { showToast('退出失败：' + e.message); }
  }

  sheetTabs.forEach((btn) => btn.addEventListener('click', () => selectSheetTab(btn.dataset.sheet)));
  closeMe.addEventListener('click', closeSheet);
  gateSettingsBtn.addEventListener('click', () => openSheet('settings'));
  document.getElementById('saveSettingsBtn').addEventListener('click', async () => {
    if (await saveSettingsForm(true)) { refresh(); }
  });
  document.getElementById('testSettingsBtn').addEventListener('click', async () => {
    if (!(await saveSettingsForm(false))) return;
    setSettingsBusy(true);
    settingsStatus('正在测试模型连接…', '');
    try {
      const r = await api('/api/settings/test', { method: 'POST', body: '{}' });
      settingsStatus('连接成功：' + (r.reply || '模型已响应'), 'ok');
    } catch (e) {
      settingsStatus('连接失败：' + e.message, 'err');
    } finally { setSettingsBusy(false); }
  });
  document.getElementById('startLoginBtn').addEventListener('click', startLogin);
  document.getElementById('logoutBtn').addEventListener('click', logoutBili);
  document.getElementById('refreshAccountBtn').addEventListener('click', () => loadAccount(true));
  document.getElementById('resetExperimentBtn').addEventListener('click', async () => {
    if (!window.confirm('清空所有轮次、历史和长期记忆吗？API 设置、额外约束和 B 站登录会保留。重置后会重新从收藏夹冷启动。')) return;
    try {
      await api('/api/reset', { method: 'POST', body: '{}' });
      settingsStatus('实验已重置。正在重新冷启动…', 'ok');
      closeSheet();
      refresh();
    } catch (e) { settingsStatus('重置失败：' + e.message, 'err'); }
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
  }

  function danmakuFrame() {
    const nowMs = danmakuTimeNow();
    const t = nowMs / 1000;
    if (activeProgressFill && activeDurationSec > 0) {
      const fraction = Math.max(0, Math.min(1, t / activeDurationSec));
      activeProgressFill.style.transform = 'scaleX(' + fraction.toFixed(4) + ')';
    }
    if (activeTimeLabel && activeDurationSec > 0) {
      const sec = Math.min(activeDurationSec, Math.floor(t));
      if (sec !== lastTimeSecond) {
        lastTimeSecond = sec;
        activeTimeLabel.textContent = formatClock(sec) + ' / ' + formatClock(activeDurationSec);
      }
    }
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

  window.onAndroidBack = function () {
    if (sheetOpen) { closeSheet(); return true; }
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
    } else if (event === 'fallback') {
      document.documentElement.classList.remove('video-ready');
      showToast(message || '已切换到兼容画质');
    } else if (event === 'error') {
      document.documentElement.classList.remove('video-ready');
      showToast(message || '视频加载失败，上滑换下一条');
    }
  };

  if (!token) {
    showFatalGate('内部页面加载失败，请重启 BiliLoop。');
  } else {
    refresh();
  }
})();
