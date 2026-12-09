// Клиент комнаты: WebSocket-сигналинг + WebRTC (mesh: соединение с каждым участником)
// + текстовый чат.

import { t, mountLangSwitch } from './i18n.js';

const roomId = decodeURIComponent(location.pathname.split('/').filter(Boolean).pop() || '');
// Корень приложения: страница комнаты всегда лежит по адресу <корень>/room/<id>.
// Так приложение работает и на «/», и под префиксом вроде «/chat/».
const appBase = new URL('../', location.href);
const appUrl = (path) => new URL(path, appBase);
// ?relay=1 — гнать медиа только через TURN (для проверки TURN-сервера)
const forceRelay = new URLSearchParams(location.search).get('relay') === '1';

const $ = (id) => document.getElementById(id);
const screens = { fatal: $('fatal'), lobby: $('lobby'), call: $('call') };

const state = {
  ws: null,
  selfId: null,
  name: '',
  iceServers: [],
  localStream: new MediaStream(),
  peers: new Map(),        // id -> Peer
  chatOpen: false,         // текстовый чат скрыт, открывается кнопкой 💬
  unread: 0,
  leaving: false,
  pingTimer: null,
  bypass: false,           // в комнате включён режим TURN/TLS :443
  bypassAvailable: false,  // режим настроен на сервере
};

// Ключ создателя комнаты (если её создали в этом браузере): с ним можно переключать TURN/TLS
const ownerKey = JSON.parse(localStorage.getItem('videochat.ownerKeys') || '{}')[roomId];
const relayPolicy = () => (forceRelay || state.relayOnly ? 'relay' : 'all');

// ---------- Общие утилиты UI ----------

function show(name) {
  for (const [key, el] of Object.entries(screens)) el.hidden = key !== name;
}

function fatal(title, text, { retry = false } = {}) {
  stopLocalMedia();
  closeAllPeers();
  $('fatal-title').textContent = title;
  $('fatal-text').textContent = text;
  $('fatal-retry').hidden = !retry;
  show('fatal');
}

let toastTimer;
function toast(text) {
  const el = $('toast');
  el.textContent = text;
  el.hidden = false;
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => { el.hidden = true; }, 3000);
}

function initials(name) {
  return name.split(/\s+/).filter(Boolean).slice(0, 2).map((w) => w[0].toUpperCase()).join('') || '?';
}

// Показать локальную камеру в <video>. iOS Safari не замечает дорожки, добавленные в уже
// назначенный MediaStream, и без явного play() может оставить чёрный экран, поэтому каждый
// раз даём новый MediaStream с текущими дорожками и запускаем воспроизведение.
function showLocalVideo(video, on = true) {
  video.muted = true;
  video.setAttribute('muted', '');
  video.setAttribute('playsinline', '');
  const tracks = on ? state.localStream.getVideoTracks() : [];
  video.srcObject = tracks.length ? new MediaStream(tracks) : null;
  // iOS глушит камеру при смене аудиосессии (начало звонка) и после этого не возобновляет показ сам
  for (const track of tracks) {
    if (!track.__playOnUnmute) {
      track.__playOnUnmute = true;
      track.addEventListener('unmute', () => {
        for (const v of document.querySelectorAll('#preview, #grid .tile.local video')) startPlayback(v);
      });
    }
  }
  startPlayback(video);
}

// Запустить воспроизведение. Если браузер отказал (iOS без жеста пользователя),
// пробуем снова при загрузке данных и при первом касании экрана.
const stalledVideos = new Set();
function startPlayback(video) {
  if (!video.srcObject) return;
  const attempt = () => video.play().then(() => stalledVideos.delete(video), () => stalledVideos.add(video));
  attempt();
  video.onloadedmetadata = attempt;
}
for (const type of ['touchend', 'click']) {
  document.addEventListener(type, () => {
    for (const v of [...stalledVideos]) if (v.isConnected && v.srcObject) startPlayback(v);
  }, { capture: true, passive: true });
}

// Имя постоянной комнаты вместо общих заголовков (и без перевода)
function showRoomName(name) {
  document.title = t('room.titleWithName', { name });
  for (const id of ['lobby-title', 'chat-title']) {
    $(id).removeAttribute('data-i18n');
    $(id).textContent = name;
  }
  document.querySelector('title').removeAttribute('data-i18n');
  // Название и в звонке, поверх видео сверху
  $('call-title').textContent = name;
  $('call-title').title = name;
  $('call-title').hidden = false;
}

function createTile(name, { local = false } = {}) {
  // importNode, а не cloneNode: элемент из <template> принадлежит «неживому» документу, и iOS Safari
  // показывает такое <video> чёрным (политики inline/autoplay берутся из документа при создании)
  const tile = document.importNode($('tile-template').content, true).firstElementChild;
  const original = tile.querySelector('video');
  const fresh = document.createElement('video');
  for (const attr of ['autoplay', 'playsinline']) fresh.setAttribute(attr, '');
  original.replaceWith(fresh);
  tile.querySelector('.name').textContent = local ? t('room.youSuffix', { name }) : name;
  tile.querySelector('.avatar').textContent = initials(name);
  const video = tile.querySelector('video');
  if (local) {
    tile.classList.add('local');
    video.muted = true;
  }
  $('grid').append(tile);
  updateGridLayout();
  return tile;
}

function setTileMedia(tile, { audio, video }) {
  tile.classList.toggle('no-video', !video);
  tile.querySelector('.mic-off').hidden = !!audio;
}

function updateGridLayout() {
  const grid = $('grid');
  const n = grid.children.length;
  const cols = n <= 1 ? 1 : n <= 4 ? 2 : 3;
  grid.style.setProperty('--cols', cols);
  // На телефоне своё видео — миниатюра в углу, а сетка только из собеседников
  const remote = grid.querySelectorAll('.tile:not(.local)').length;
  grid.classList.toggle('pip', remote > 0 && !!grid.querySelector('.tile.local'));
  grid.classList.toggle('solo', remote === 1);
  grid.style.setProperty('--remote-cols', remote <= 1 ? 1 : 2);
  $('people-count').textContent = `· ${t('room.participants', { n })}`;
}


// ---------- Локальные камера и микрофон ----------

const hasAudio = () => state.localStream.getAudioTracks().some((t) => t.enabled && t.readyState === 'live');
const hasVideo = () => state.localStream.getVideoTracks().some((t) => t.readyState === 'live');

async function acquire(kind) {
  if (!navigator.mediaDevices?.getUserMedia) {
    throw new Error('Браузер не даёт доступ к камере: откройте страницу по https:// или через localhost.');
  }
  const constraints = kind === 'video'
    ? { video: { width: { ideal: 1280 }, height: { ideal: 720 } } }
    : { audio: { echoCancellation: true, noiseSuppression: true } };
  const stream = await navigator.mediaDevices.getUserMedia(constraints);
  return kind === 'video' ? stream.getVideoTracks()[0] : stream.getAudioTracks()[0];
}

function mediaErrorText(e) {
  if (['NotAllowedError', 'NotFoundError', 'NotReadableError'].includes(e?.name)) return t(`room.media.${e.name}`);
  return e?.message || t('room.media.other');
}

// Добавить трек во все соединения (переиспользуя пустой sender того же типа, если есть).
function publishTrack(track) {
  for (const peer of state.peers.values()) {
    const transceiver = peer.pc.getTransceivers().find(
      (t) => t.sender.track === null && t.receiver.track?.kind === track.kind && !t.stopped
        && (t.direction === 'sendrecv' || t.direction === 'sendonly'),
    );
    if (transceiver) transceiver.sender.replaceTrack(track);
    else peer.pc.addTrack(track, state.localStream);
  }
}

function unpublishTrack(track) {
  for (const peer of state.peers.values()) {
    for (const sender of peer.pc.getSenders()) {
      if (sender.track === track) sender.replaceTrack(null);
    }
  }
}

async function setVideo(on) {
  const current = state.localStream.getVideoTracks()[0];
  if (on && !current) {
    const track = await acquire('video');
    state.localStream.addTrack(track);
    publishTrack(track);
  } else if (!on && current) {
    // Останавливаем трек полностью, чтобы погас индикатор камеры.
    unpublishTrack(current);
    current.stop();
    state.localStream.removeTrack(current);
  }
}

async function setAudio(on) {
  let track = state.localStream.getAudioTracks()[0];
  if (on && !track) {
    track = await acquire('audio');
    state.localStream.addTrack(track);
    publishTrack(track);
  } else if (track) {
    track.enabled = on;
  }
}

function stopLocalMedia() {
  for (const t of state.localStream.getTracks()) {
    t.stop();
    state.localStream.removeTrack(t);
  }
}

// ---------- Лобби ----------

async function initLobby(room) {
  if (room.name) {
    showRoomName(room.name);
  }
  const lobbyInfo = () => {
    $('lobby-info').textContent = (room.participants === 0
      ? t('room.emptyLobby')
      : t('room.lobbyCount', { n: room.participants, max: room.maxParticipants }))
      + (room.bypass ? ` ${t('room.turnsMode')}` : '');
  };
  lobbyInfo();
  document.addEventListener('langchange', lobbyInfo);

  // Создатель комнаты может переключить режим TURN/TLS ещё до входа
  state.bypass = !!room.bypass;
  const lobbyTurns = $('lobby-turns-input');
  $('lobby-turns').hidden = !(ownerKey && state.bypassAvailable);
  lobbyTurns.checked = state.bypass;
  lobbyTurns.addEventListener('change', async () => {
    if (await setRoomBypass(lobbyTurns.checked)) {
      state.bypass = room.bypass = lobbyTurns.checked;
      warn('');
    } else {
      warn(t('room.errTurns'));
    }
    lobbyTurns.checked = state.bypass;
    lobbyInfo();
  });
  $('name').value = localStorage.getItem('videochat.name') || '';
  show('lobby');
  $('name').focus();

  const preview = $('preview');
  const refreshPreview = () => {
    showLocalVideo(preview, hasVideo());
    $('preview-placeholder').hidden = hasVideo();
  };
  const warn = (text) => {
    $('lobby-warning').textContent = text;
    $('lobby-warning').hidden = !text;
  };
  const apply = async (kind, checkbox) => {
    try {
      warn('');
      await (kind === 'video' ? setVideo(checkbox.checked) : setAudio(checkbox.checked));
    } catch (e) {
      checkbox.checked = false;
      warn(`${mediaErrorText(e)} ${t('room.media.canEnterWithout')}`);
    }
    refreshPreview();
  };

  $('lobby-cam').addEventListener('change', (e) => apply('video', e.target));
  $('lobby-mic').addEventListener('change', (e) => apply('audio', e.target));

  // Пока не получили камеру, кнопка входа неактивна: обработчик формы назначается ниже.
  const submit = $('lobby-form').querySelector('button[type=submit]');
  submit.disabled = true;

  // Сначала просим камеру и микрофон одним запросом (один диалог разрешений),
  // при неудаче — по отдельности, чтобы понять, что именно недоступно.
  try {
    if (!navigator.mediaDevices?.getUserMedia) throw new Error('no getUserMedia');
    const stream = await navigator.mediaDevices.getUserMedia({
      video: { width: { ideal: 1280 }, height: { ideal: 720 } },
      audio: { echoCancellation: true, noiseSuppression: true },
    });
    for (const track of stream.getTracks()) state.localStream.addTrack(track);
    refreshPreview();
  } catch {
    await apply('video', $('lobby-cam'));
    await apply('audio', $('lobby-mic'));
  }

  submit.disabled = false;
  $('lobby-form').addEventListener('submit', (e) => {
    e.preventDefault();
    state.name = $('name').value.trim() || t('room.guest');
    localStorage.setItem('videochat.name', state.name);
    preview.srcObject = null;
    connect();
  }, { once: true });
}

// ---------- WebSocket ----------

function send(message) {
  if (state.ws?.readyState === WebSocket.OPEN) state.ws.send(JSON.stringify(message));
}

function connect() {
  const proto = location.protocol === 'https:' ? 'wss' : 'ws';
  const ws = new WebSocket(`${proto}://${location.host}${appUrl(`ws/rooms/${encodeURIComponent(roomId)}`).pathname}`);
  state.ws = ws;

  ws.addEventListener('open', () => {
    send({ type: 'join', name: state.name, audio: hasAudio(), video: hasVideo() });
    state.pingTimer = setInterval(() => send({ type: 'ping' }), 25000);
  });

  ws.addEventListener('message', (event) => {
    let msg;
    try { msg = JSON.parse(event.data); } catch { return; }
    handlers[msg.type]?.(msg);
  });

  ws.addEventListener('close', (event) => {
    clearInterval(state.pingTimer);
    if (state.leaving || !screens.fatal.hidden) return;
    if ([4404, 4409, 4410].includes(event.code)) return; // уже показали ошибку
    fatal(t('room.err.connectionLost'), t('room.err.connectionLostText'), { retry: true });
  });
}

const handlers = {
  welcome(msg) {
    state.selfId = msg.selfId;
    state.iceServers = msg.iceServers || [];
    state.relayOnly = !!msg.relayOnly;
    if (msg.relayOnly) state.bypass = true;
    enterCall();
    for (const m of msg.history) addChatMessage(m, { silent: true });
    if (msg.peers.length === 0) addSystemMessage(t('room.aloneInChat'));
    for (const info of msg.peers) createPeer(info);
  },
  'peer-joined'(msg) {
    createPeer(msg.peer);
    addSystemMessage(t('room.joined', { name: msg.peer.name }));
  },
  'peer-left'(msg) {
    const peer = state.peers.get(msg.id);
    if (!peer) return;
    addSystemMessage(t('room.left', { name: peer.name }));
    closePeer(peer);
  },
  'peer-state'(msg) {
    const peer = state.peers.get(msg.id);
    if (!peer) return;
    peer.media = { audio: msg.audio, video: msg.video };
    setTileMedia(peer.tile, peer.media);
  },
  signal(msg) {
    const peer = state.peers.get(msg.from);
    if (!peer) return;
    // Обрабатываем сигналы каждого собеседника строго по очереди.
    peer.queue = peer.queue.then(() => handleSignal(peer, msg.data)).catch((e) => console.error('signal', e));
  },
  chat(msg) {
    addChatMessage(msg.message);
  },
  // Создатель переключил режим TURN/TLS: применяем к текущим соединениям без переподключения
  room(msg) {
    const changed = state.bypass !== !!msg.bypass;
    state.bypass = !!msg.bypass;
    state.relayOnly = !!msg.relayOnly;
    state.iceServers = msg.iceServers || [];
    for (const peer of state.peers.values()) {
      try {
        peer.pc.setConfiguration({ ...peer.pc.getConfiguration(), iceServers: state.iceServers, iceTransportPolicy: relayPolicy() });
        peer.pc.restartIce();
      } catch (e) {
        console.warn('setConfiguration', e);
      }
    }
    renderTurnsButton();
    if (changed) addSystemMessage(t(state.bypass ? 'room.turnsEnabled' : 'room.turnsDisabled'));
  },
  error(msg) {
    if (['ROOM_NOT_FOUND', 'ROOM_FULL', 'ROOM_DELETED'].includes(msg.code)) {
      fatal(t(`room.err.${msg.code}`), t(`room.err.${msg.code}.text`, { max: state.maxParticipants }));
    } else {
      console.warn('server error', msg);
    }
  },
};

// ---------- WebRTC ----------
// Используется паттерн «perfect negotiation»: обе стороны могут инициировать
// согласование (например, при включении камеры), а коллизии офферов разрешаются
// тем, что одна сторона «вежливая» и уступает.

function createPeer(info) {
  if (state.peers.has(info.id)) return state.peers.get(info.id);

  const pc = new RTCPeerConnection({
    iceServers: state.iceServers,
    // Режим TURN/TLS: всё через TURN поверх TLS на 443, без прямых UDP-соединений
    iceTransportPolicy: relayPolicy(),
  });
  const peer = {
    id: info.id,
    name: info.name,
    media: { audio: info.audio, video: info.video },
    pc,
    polite: state.selfId < info.id,
    makingOffer: false,
    ignoreOffer: false,
    queue: Promise.resolve(),
    tile: createTile(info.name),
    stream: new MediaStream(),
  };
  state.peers.set(info.id, peer);
  setTileMedia(peer.tile, peer.media);

  for (const track of state.localStream.getTracks()) pc.addTrack(track, state.localStream);

  pc.addEventListener('negotiationneeded', async () => {
    try {
      peer.makingOffer = true;
      await pc.setLocalDescription();
      send({ type: 'signal', to: peer.id, data: { description: pc.localDescription } });
    } catch (e) {
      console.error('negotiation', e);
    } finally {
      peer.makingOffer = false;
    }
  });

  pc.addEventListener('icecandidate', ({ candidate }) => {
    if (candidate) send({ type: 'signal', to: peer.id, data: { candidate } });
  });

  // Как и с локальной камерой: iOS Safari нужен новый MediaStream при каждом изменении дорожек.
  const refreshRemoteVideo = () => {
    const video = peer.tile.querySelector('video');
    video.setAttribute('playsinline', '');
    video.srcObject = new MediaStream(peer.stream.getTracks());
    startPlayback(video);
  };
  pc.addEventListener('track', ({ track }) => {
    peer.stream.addTrack(track);
    track.addEventListener('ended', () => {
      peer.stream.removeTrack(track);
      refreshRemoteVideo();
    });
    refreshRemoteVideo();
  });

  pc.addEventListener('connectionstatechange', () => {
    peer.tile.dataset.connection = pc.connectionState;
    if (pc.connectionState === 'failed') pc.restartIce();
  });

  return peer;
}

async function handleSignal(peer, { description, candidate }) {
  const { pc } = peer;
  if (description) {
    const offerCollision = description.type === 'offer'
      && (peer.makingOffer || pc.signalingState !== 'stable');
    peer.ignoreOffer = !peer.polite && offerCollision;
    if (peer.ignoreOffer) return;

    await pc.setRemoteDescription(description);
    if (description.type === 'offer') {
      await pc.setLocalDescription();
      send({ type: 'signal', to: peer.id, data: { description: pc.localDescription } });
    }
  } else if (candidate) {
    try {
      await pc.addIceCandidate(candidate);
    } catch (e) {
      if (!peer.ignoreOffer) throw e;
    }
  }
}

function closePeer(peer) {
  peer.pc.close();
  peer.tile.remove();
  state.peers.delete(peer.id);
  updateGridLayout();
}

function closeAllPeers() {
  for (const peer of [...state.peers.values()]) closePeer(peer);
}

// ---------- Экран звонка ----------

let localTile;

function enterCall() {
  show('call');
  document.body.classList.add('in-call');
  localTile = createTile(state.name, { local: true });
  refreshLocalMedia();
  renderTurnsButton();
  setChatOpen(state.chatOpen);
}

function refreshLocalMedia() {
  const media = { audio: hasAudio(), video: hasVideo() };
  setTileMedia(localTile, media);
  showLocalVideo(localTile.querySelector('video'));
  $('btn-mic').classList.toggle('off', !media.audio);
  $('btn-cam').classList.toggle('off', !media.video);
  $('btn-mic').title = t(media.audio ? 'room.micOff' : 'room.micOn');
  $('btn-cam').title = t(media.video ? 'room.camOff' : 'room.camOn');
  send({ type: 'state', ...media });
}

async function toggle(kind) {
  const button = kind === 'video' ? $('btn-cam') : $('btn-mic');
  button.disabled = true;
  try {
    if (kind === 'video') await setVideo(!hasVideo());
    else await setAudio(!hasAudio());
  } catch (e) {
    toast(mediaErrorText(e));
  } finally {
    button.disabled = false;
    refreshLocalMedia();
  }
}

async function copyInvite() {
  const link = appUrl(`room/${encodeURIComponent(roomId)}`).href;
  try {
    await navigator.clipboard.writeText(link);
    toast(t('room.linkCopied'));
  } catch {
    window.prompt(t('room.copyPrompt'), link);
  }
}

function leave() {
  state.leaving = true;
  state.ws?.close(1000);
  closeAllPeers();
  stopLocalMedia();
  location.href = appBase.href;
}

// ---------- Текстовый чат ----------

function formatTime(ts) {
  return new Date(ts).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });
}

function appendMessageElement(li) {
  const list = $('messages');
  const atBottom = list.scrollHeight - list.scrollTop - list.clientHeight < 40;
  list.append(li);
  if (atBottom) list.scrollTop = list.scrollHeight;
}

function addChatMessage(m, { silent = false } = {}) {
  const li = document.createElement('li');
  li.className = 'message' + (m.from === state.selfId ? ' own' : '');
  const meta = document.createElement('div');
  meta.className = 'meta';
  meta.textContent = `${m.from === state.selfId ? t('room.you') : m.name} · ${formatTime(m.ts)}`;
  const text = document.createElement('div');
  text.className = 'text';
  text.textContent = m.text;
  li.append(meta, text);
  appendMessageElement(li);
  if (!silent && !state.chatOpen && m.from !== state.selfId) {
    state.unread += 1;
    $('unread').textContent = state.unread;
    $('unread').hidden = false;
  }
}

function addSystemMessage(text) {
  const li = document.createElement('li');
  li.className = 'message system';
  li.textContent = text;
  appendMessageElement(li);
}

function setChatOpen(open) {
  state.chatOpen = open;
  $('call').classList.toggle('chat-open', open);
  $('btn-chat').classList.toggle('active', open);
  if (open) {
    state.unread = 0;
    $('unread').hidden = true;
    $('messages').scrollTop = $('messages').scrollHeight;
  }
}

function sendChat() {
  const input = $('chat-input');
  const text = input.value.trim();
  if (!text) return;
  send({ type: 'chat', text });
  input.value = '';
  input.style.height = '';
}

// ---------- Привязка событий и старт ----------

$('btn-mic').addEventListener('click', () => toggle('audio'));
$('btn-cam').addEventListener('click', () => toggle('video'));
$('btn-link').addEventListener('click', copyInvite);
$('btn-invite').addEventListener('click', copyInvite);
$('btn-chat').addEventListener('click', () => setChatOpen(!state.chatOpen));
$('btn-leave').addEventListener('click', leave);
$('fatal-retry').addEventListener('click', () => location.reload());

$('chat-form').addEventListener('submit', (e) => {
  e.preventDefault();
  sendChat();
});
$('chat-input').addEventListener('keydown', (e) => {
  if (e.key === 'Enter' && !e.shiftKey && !e.isComposing) {
    e.preventDefault();
    sendChat();
  }
});
$('chat-input').addEventListener('input', (e) => {
  e.target.style.height = '';
  e.target.style.height = `${Math.min(e.target.scrollHeight, 120)}px`;
});

window.addEventListener('pagehide', () => {
  state.leaving = true;
  state.ws?.close(1000);
});

// ---------- Режим TURN/TLS :443 ----------

async function setRoomBypass(on) {
  try {
    const res = await fetch(appUrl(`api/rooms/${encodeURIComponent(roomId)}`), {
      method: 'PATCH',
      headers: { 'Content-Type': 'application/json', 'X-Owner-Key': ownerKey },
      body: JSON.stringify({ bypass: on }),
    });
    return res.ok;
  } catch {
    return false;
  }
}

// Метка 🛡️ в звонке: только показывает, что режим включён (переключают в лобби и в списке комнат)
function renderTurnsButton() {
  $('turns-indicator').hidden = !state.bypass;
}

async function start() {
  if (!roomId) {
    location.href = appBase.href;
    return;
  }
  try {
    const res = await fetch(appUrl(`api/rooms/${encodeURIComponent(roomId)}`));
    if (res.status === 404) {
      fatal(t('room.err.ROOM_NOT_FOUND'), t('room.err.ROOM_NOT_FOUND.text'));
      return;
    }
    if (!res.ok) throw new Error(`HTTP ${res.status}`);
    const room = await res.json();
    state.maxParticipants = room.maxParticipants;
    state.bypassAvailable = await fetch(appUrl('api/config'))
      .then((r) => r.json()).then((c) => !!c.bypassAvailable).catch(() => false);
    if (room.participants >= room.maxParticipants) {
      fatal(t('room.err.ROOM_FULL'), t('room.err.ROOM_FULL.text', { max: room.maxParticipants }));
      return;
    }
    await initLobby(room);
  } catch (e) {
    fatal(t('room.err.serverDown'), t('room.err.serverDownText'), { retry: true });
  }
}

mountLangSwitch();
// Подписи, которые выставляются из кода, обновляем при смене языка
document.addEventListener('langchange', () => {
  if (!localTile) return;
  refreshLocalMedia();
  renderTurnsButton();
  updateGridLayout();
  localTile.querySelector('.name').textContent = t('room.youSuffix', { name: state.name });
});
start();

// ---------- Диагностика: адрес комнаты с ?debug показывает состояние каждого <video> ----------

if (new URLSearchParams(location.search).has('debug')) {
  const box = document.createElement('pre');
  box.style.cssText = 'position:fixed;left:4px;right:4px;top:40px;z-index:50;margin:0;padding:6px;'
    + 'background:rgba(0,0,0,.75);color:#0f0;font:11px/1.3 monospace;white-space:pre-wrap;pointer-events:none';
  document.body.append(box);
  setInterval(() => {
    box.textContent = [...document.querySelectorAll('video')].map((v) => {
      const tracks = v.srcObject?.getTracks().map((t) => `${t.kind}:${t.readyState}${t.muted ? ':muted' : ''}`) ?? [];
      const where = v.id || v.closest('.tile')?.querySelector('.name')?.textContent || '?';
      return `${where}: paused=${v.paused} rs=${v.readyState} ${v.videoWidth}x${v.videoHeight} `
        + `doc=${v.ownerDocument === document} [${tracks.join(' ')}]`;
    }).join('\n') + `\nlocal: ${state.localStream.getTracks().map((t) => `${t.kind}:${t.readyState}${t.muted ? ':muted' : ''}`).join(' ')}`;
  }, 1000);
}
