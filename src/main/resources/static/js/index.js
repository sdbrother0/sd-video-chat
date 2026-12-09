import { t, mountLangSwitch } from './i18n.js';

const $ = (id) => document.getElementById(id);
const roomUrl = (id) => `room/${encodeURIComponent(id)}`;

// Ключи владельца постоянных комнат, созданных в этом браузере: ими комнату можно удалить.
const KEYS = 'videochat.ownerKeys';
const ownerKeys = () => JSON.parse(localStorage.getItem(KEYS) || '{}');
function setOwnerKey(id, key) {
  const keys = ownerKeys();
  if (key) keys[id] = key; else delete keys[id];
  localStorage.setItem(KEYS, JSON.stringify(keys));
}

function showError(el, text) {
  el.textContent = text;
  el.hidden = !text;
}

// Ошибки API приходят с кодом, текст берём из переводов
async function errorMessage(res, fallbackKey) {
  try {
    const { code } = await res.json();
    if (code) return t(`api.${code}`);
  } catch {
    // тело не JSON
  }
  return t(fallbackKey);
}

// ---------- Временный чат ----------

// Режим TURN/TLS показываем, только если он настроен на сервере
let bypassAvailable = false;
const bypass = (id) => bypassAvailable && $(id).checked;
fetch('api/config').then((r) => r.json()).then((config) => {
  bypassAvailable = !!config.bypassAvailable;
  for (const el of document.querySelectorAll('.turns-toggle, #turns-hint')) el.hidden = !bypassAvailable;
  loadRooms();
}).catch(() => {});

const createBtn = $('create');
createBtn.addEventListener('click', async () => {
  createBtn.disabled = true;
  showError($('error'), '');
  try {
    const res = await fetch('api/rooms', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ bypass: bypass('bypass') }),
    });
    if (!res.ok) throw new Error(`HTTP ${res.status}`);
    const room = await res.json();
    // С ключом создателя режим TURN/TLS можно переключать уже в звонке
    setOwnerKey(room.id, room.ownerKey);
    location.href = roomUrl(room.id);
  } catch (e) {
    showError($('error'), t('index.errCreateChat'));
    createBtn.disabled = false;
  }
});

// ---------- Постоянные комнаты ----------

function renderRooms(rooms) {
  const list = $('rooms');
  const keys = ownerKeys();
  list.replaceChildren(...rooms.map((room) => {
    const li = document.createElement('li');
    const link = document.createElement('a');
    link.href = roomUrl(room.id);
    link.className = 'room-link';
    const name = document.createElement('span');
    name.className = 'room-name';
    name.textContent = room.name;
    if (room.bypass) {
      const badge = document.createElement('span');
      badge.className = 'turns-badge';
      badge.textContent = '🛡️';
      badge.title = t('turns.badge');
      name.prepend(badge);
    }
    const people = document.createElement('span');
    people.className = 'muted small';
    people.textContent = room.participants > 0 ? t('index.peopleNow', { n: room.participants }) : '';
    link.append(name, people);
    li.append(link);

    if (keys[room.id] && (bypassAvailable || room.bypass)) {
      const shield = document.createElement('button');
      shield.className = `btn btn-small${room.bypass ? ' on' : ''}`;
      shield.title = t(room.bypass ? 'index.turnsOff' : 'index.turnsOn');
      shield.textContent = '🛡️';
      shield.addEventListener('click', () => toggleBypass(room));
      li.append(shield);
    }
    if (keys[room.id]) {
      const del = document.createElement('button');
      del.className = 'btn btn-small';
      del.title = t('index.deleteRoom');
      del.textContent = '✕';
      del.addEventListener('click', () => deleteRoom(room));
      li.append(del);
    }
    return li;
  }));
  $('rooms-empty').hidden = rooms.length > 0;
}

async function loadRooms() {
  try {
    const res = await fetch('api/rooms');
    if (!res.ok) throw new Error(`HTTP ${res.status}`);
    renderRooms(await res.json());
  } catch (e) {
    showError($('rooms-error'), t('index.errLoadRooms'));
  }
}

async function toggleBypass(room) {
  showError($('rooms-error'), '');
  const res = await fetch(`api/rooms/${encodeURIComponent(room.id)}`, {
    method: 'PATCH',
    headers: { 'Content-Type': 'application/json', 'X-Owner-Key': ownerKeys()[room.id] },
    body: JSON.stringify({ bypass: !room.bypass }),
  });
  if (!res.ok) showError($('rooms-error'), await errorMessage(res, 'index.errUpdateRoom'));
  loadRooms();
}

async function deleteRoom(room) {
  if (!confirm(t('index.confirmDelete', { name: room.name }))) return;
  showError($('rooms-error'), '');
  const res = await fetch(`api/rooms/${encodeURIComponent(room.id)}`, {
    method: 'DELETE',
    headers: { 'X-Owner-Key': ownerKeys()[room.id] },
  });
  if (res.ok || res.status === 404) {
    setOwnerKey(room.id, null);
  } else {
    showError($('rooms-error'), await errorMessage(res, 'index.errDeleteRoom'));
  }
  loadRooms();
}

$('permanent-form').addEventListener('submit', async (e) => {
  e.preventDefault();
  const name = $('room-name').value.trim();
  if (!name) return;
  const button = e.submitter;
  button.disabled = true;
  showError($('rooms-error'), '');
  try {
    const res = await fetch('api/rooms', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ name, permanent: true, bypass: bypass('bypass-permanent') }),
    });
    if (!res.ok) {
      showError($('rooms-error'), await errorMessage(res, 'index.errCreateRoom'));
      return;
    }
    const room = await res.json();
    setOwnerKey(room.id, room.ownerKey);
    location.href = roomUrl(room.id);
  } catch (e) {
    showError($('rooms-error'), t('index.errCreateRoom'));
  } finally {
    button.disabled = false;
  }
});

// ---------- Вход по ссылке ----------

$('join-form').addEventListener('submit', (e) => {
  e.preventDefault();
  const value = $('join-link').value.trim();
  if (!value) return;
  const match = value.match(/\/room\/([^/?#]+)/);
  location.href = roomUrl(match ? decodeURIComponent(match[1]) : value);
});

mountLangSwitch();
// Список комнат содержит переводимые подписи — перерисовываем при смене языка
document.addEventListener('langchange', () => {
  for (const id of ['error', 'rooms-error']) showError($(id), '');
  loadRooms();
});
loadRooms();
