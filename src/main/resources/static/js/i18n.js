// Переводы интерфейса и выбор языка.
//
// В HTML: data-i18n="key" (текст), data-i18n-placeholder="key", data-i18n-title="key".
// В JS: t('key', { n: 3, name: 'Аня' }). Плюралы — объект { one, few, many, other }, выбирается по n.
// Язык: сохранённый выбор, иначе язык браузера (русский для ru/uk/be, иначе английский).

const STORAGE_KEY = 'videochat.lang';
export const LANGS = ['ru', 'en'];

const dict = {
  ru: {
    'app.title': 'Видеочат',
    'index.lead': 'Видеозвонки и текстовый чат прямо в браузере. Создайте чат и отправьте ссылку тем, с кем хотите поговорить: можно звать сразу нескольких человек.',
    'index.turnsHint': '🛡️ TURN/TLS :443 — медиа только через relay-сервер поверх TLS на порту 443 (iceTransportPolicy=relay). Задержка чуть больше. Режим можно включить при создании и переключать потом.',
    'turns.badge': 'Режим TURN/TLS :443 включён',
    'index.create': 'Начать новый чат',
    'index.tempHint': 'Временный чат удаляется, когда в нём сутки никого нет.',
    'index.permanentTitle': 'Постоянные комнаты',
    'index.permanentHint': 'Не удаляются сами, переписка сохраняется. Адрес комнаты не меняется, его удобно сохранить в закладки.',
    'index.noRooms': 'Пока нет ни одной постоянной комнаты.',
    'index.roomNamePlaceholder': 'Название, например «Семья»',
    'index.createRoom': 'Создать',
    'index.haveLink': 'Есть ссылка или код чата?',
    'index.linkPlaceholder': 'https://…/room/abc123 или abc123',
    'index.join': 'Войти',
    'index.peopleNow': 'сейчас {n}',
    'index.turnsOn': 'Включить TURN/TLS :443',
    'index.turnsOff': 'Выключить TURN/TLS :443',
    'index.deleteRoom': 'Удалить комнату',
    'index.confirmDelete': 'Удалить комнату «{name}» вместе с перепиской?',
    'index.errCreateChat': 'Не удалось создать чат. Попробуйте ещё раз.',
    'index.errLoadRooms': 'Не удалось загрузить список комнат.',
    'index.errUpdateRoom': 'Не удалось изменить комнату.',
    'index.errDeleteRoom': 'Не удалось удалить комнату.',
    'index.errCreateRoom': 'Не удалось создать комнату.',
    'api.NAME_REQUIRED': 'Укажите название комнаты.',
    'api.NAME_TAKEN': 'Комната с таким названием уже есть.',
    'api.LIMIT': 'Постоянных комнат уже максимум. Удалите ненужные.',
    'api.FORBIDDEN': 'Это может сделать только тот, кто создал комнату.',

    'room.pageTitle': 'Видеочат — комната',
    'room.titleWithName': '{name} — Видеочат',
    'room.somethingWrong': 'Что-то пошло не так',
    'room.newChat': 'Создать новый чат',
    'room.reconnect': 'Переподключиться',
    'room.cameraOff': 'Камера выключена',
    'room.lobbyTitle': 'Вход в чат',
    'room.yourName': 'Ваше имя',
    'room.namePlaceholder': 'Как вас представить?',
    'room.camera': 'Камера',
    'room.mic': 'Микрофон',
    'room.enter': 'Войти',
    'room.textOnlyHint': 'Можно выключить камеру и микрофон и пользоваться только текстовым чатом.',
    'room.copyLink': 'Скопировать ссылку-приглашение',
    'room.chat': 'Чат',
    'room.leave': 'Выйти',
    'room.invite': 'Пригласить',
    'room.messagePlaceholder': 'Сообщение…',
    'room.send': 'Отправить',
    'room.closeChat': 'Закрыть чат',
    'room.you': 'Вы',
    'room.youSuffix': '{name} (вы)',
    'room.guest': 'Гость',
    'room.participants': { one: '{n} участник', few: '{n} участника', many: '{n} участников', other: '{n} участника' },
    'room.emptyLobby': 'В чате пока никого нет. Войдите и отправьте ссылку собеседникам.',
    'room.lobbyCount': 'Сейчас в чате: {n} из {max}.',
    'room.turnsMode': '🛡️ Режим TURN/TLS :443.',
    'room.turnsToggle': '🛡️ TURN/TLS :443',
    'room.turnsOnInfo': 'Режим TURN/TLS :443 включён: медиа идёт через relay-сервер',
    'room.turnsEnabled': 'Включён режим TURN/TLS :443: медиа идёт через relay-сервер.',
    'room.turnsDisabled': 'Режим TURN/TLS :443 выключен.',
    'room.errTurns': 'Не удалось переключить режим TURN/TLS.',
    'room.aloneInChat': 'Вы в чате одни. Отправьте ссылку-приглашение собеседникам.',
    'room.joined': '{name} присоединяется к чату',
    'room.left': '{name} выходит из чата',
    'room.micOn': 'Включить микрофон',
    'room.micOff': 'Выключить микрофон',
    'room.camOn': 'Включить камеру',
    'room.camOff': 'Выключить камеру',
    'room.linkCopied': 'Ссылка скопирована — отправьте её собеседникам',
    'room.copyPrompt': 'Скопируйте ссылку и отправьте собеседникам:',
    'room.connecting': 'Подключение…',
    'room.media.NotAllowedError': 'Доступ к камере/микрофону запрещён в настройках браузера.',
    'room.media.NotFoundError': 'Устройство не найдено.',
    'room.media.NotReadableError': 'Устройство занято другим приложением.',
    'room.media.other': 'Не удалось получить доступ к устройству.',
    'room.media.canEnterWithout': 'Можно войти без него.',
    'room.err.connectionLost': 'Соединение потеряно',
    'room.err.connectionLostText': 'Связь с сервером прервалась.',
    'room.err.ROOM_NOT_FOUND': 'Чат не найден',
    'room.err.ROOM_NOT_FOUND.text': 'Возможно, ссылка неверная или чат уже удалён. Создайте новый.',
    'room.err.ROOM_FULL': 'Чат заполнен',
    'room.err.ROOM_FULL.text': 'В чате уже максимум участников ({max}).',
    'room.err.ROOM_DELETED': 'Комната удалена',
    'room.err.ROOM_DELETED.text': 'Комнату удалил её создатель.',
    'room.err.serverDown': 'Сервер недоступен',
    'room.err.serverDownText': 'Не удалось связаться с сервером.',
  },
  en: {
    'app.title': 'Video chat',
    'index.lead': 'Video calls and text chat right in your browser. Start a chat and send the link to the people you want to talk to — you can invite several at once.',
    'index.turnsHint': '🛡️ TURN/TLS :443 — media only via the relay server over TLS on port 443 (iceTransportPolicy=relay). Slightly higher latency. Enable it when creating a room and switch it later.',
    'turns.badge': 'TURN/TLS :443 mode is on',
    'index.create': 'Start a new chat',
    'index.tempHint': 'A temporary chat is deleted after it has been empty for a day.',
    'index.permanentTitle': 'Permanent rooms',
    'index.permanentHint': 'Never deleted automatically, messages are kept. The room address never changes, so you can bookmark it.',
    'index.noRooms': 'No permanent rooms yet.',
    'index.roomNamePlaceholder': 'Name, e.g. “Family”',
    'index.createRoom': 'Create',
    'index.haveLink': 'Have a chat link or code?',
    'index.linkPlaceholder': 'https://…/room/abc123 or abc123',
    'index.join': 'Join',
    'index.peopleNow': '{n} online',
    'index.turnsOn': 'Enable TURN/TLS :443',
    'index.turnsOff': 'Disable TURN/TLS :443',
    'index.deleteRoom': 'Delete room',
    'index.confirmDelete': 'Delete room “{name}” together with its messages?',
    'index.errCreateChat': 'Could not create a chat. Please try again.',
    'index.errLoadRooms': 'Could not load the room list.',
    'index.errUpdateRoom': 'Could not update the room.',
    'index.errDeleteRoom': 'Could not delete the room.',
    'index.errCreateRoom': 'Could not create the room.',
    'api.NAME_REQUIRED': 'Enter a room name.',
    'api.NAME_TAKEN': 'A room with this name already exists.',
    'api.LIMIT': 'The maximum number of permanent rooms has been reached. Delete some first.',
    'api.FORBIDDEN': 'Only the person who created the room can do this.',

    'room.pageTitle': 'Video chat — room',
    'room.titleWithName': '{name} — Video chat',
    'room.somethingWrong': 'Something went wrong',
    'room.newChat': 'Start a new chat',
    'room.reconnect': 'Reconnect',
    'room.cameraOff': 'Camera is off',
    'room.lobbyTitle': 'Join the chat',
    'room.yourName': 'Your name',
    'room.namePlaceholder': 'What should we call you?',
    'room.camera': 'Camera',
    'room.mic': 'Microphone',
    'room.enter': 'Join',
    'room.textOnlyHint': 'You can turn off the camera and microphone and use text chat only.',
    'room.copyLink': 'Copy invite link',
    'room.chat': 'Chat',
    'room.leave': 'Leave',
    'room.invite': 'Invite',
    'room.messagePlaceholder': 'Message…',
    'room.send': 'Send',
    'room.closeChat': 'Close chat',
    'room.you': 'You',
    'room.youSuffix': '{name} (you)',
    'room.guest': 'Guest',
    'room.participants': { one: '{n} participant', other: '{n} participants' },
    'room.emptyLobby': 'Nobody is here yet. Join and send the link to others.',
    'room.lobbyCount': 'In the chat now: {n} of {max}.',
    'room.turnsMode': '🛡️ TURN/TLS :443 mode.',
    'room.turnsToggle': '🛡️ TURN/TLS :443',
    'room.turnsOnInfo': 'TURN/TLS :443 mode is on: media goes through the relay server',
    'room.turnsEnabled': 'TURN/TLS :443 mode is on: media goes through the relay server.',
    'room.turnsDisabled': 'TURN/TLS :443 mode is off.',
    'room.errTurns': 'Could not switch TURN/TLS mode.',
    'room.aloneInChat': 'You are alone here. Send the invite link to others.',
    'room.joined': '{name} joined the chat',
    'room.left': '{name} left the chat',
    'room.micOn': 'Turn microphone on',
    'room.micOff': 'Turn microphone off',
    'room.camOn': 'Turn camera on',
    'room.camOff': 'Turn camera off',
    'room.linkCopied': 'Link copied — send it to the others',
    'room.copyPrompt': 'Copy the link and send it to the others:',
    'room.connecting': 'Connecting…',
    'room.media.NotAllowedError': 'Camera/microphone access is blocked in the browser settings.',
    'room.media.NotFoundError': 'Device not found.',
    'room.media.NotReadableError': 'The device is in use by another application.',
    'room.media.other': 'Could not access the device.',
    'room.media.canEnterWithout': 'You can join without it.',
    'room.err.connectionLost': 'Connection lost',
    'room.err.connectionLostText': 'The connection to the server was interrupted.',
    'room.err.ROOM_NOT_FOUND': 'Chat not found',
    'room.err.ROOM_NOT_FOUND.text': 'The link may be wrong or the chat has been deleted. Start a new one.',
    'room.err.ROOM_FULL': 'Chat is full',
    'room.err.ROOM_FULL.text': 'The chat already has the maximum number of participants ({max}).',
    'room.err.ROOM_DELETED': 'Room deleted',
    'room.err.ROOM_DELETED.text': 'The room was deleted by its creator.',
    'room.err.serverDown': 'Server unavailable',
    'room.err.serverDownText': 'Could not reach the server.',
  },
};

function detect() {
  const saved = localStorage.getItem(STORAGE_KEY);
  if (LANGS.includes(saved)) return saved;
  const browser = (navigator.languages?.[0] || navigator.language || '').toLowerCase();
  return /^(ru|uk|be)\b/.test(browser) ? 'ru' : 'en';
}

export let lang = detect();

export function t(key, vars = {}) {
  let value = dict[lang][key] ?? dict.ru[key] ?? key;
  if (typeof value === 'object') {
    const form = new Intl.PluralRules(lang).select(vars.n ?? 0);
    value = value[form] ?? value.other;
  }
  return value.replace(/\{(\w+)\}/g, (m, name) => (name in vars ? String(vars[name]) : m));
}

/** Переводит размеченные элементы страницы. */
export function applyI18n(root = document) {
  document.documentElement.lang = lang;
  for (const el of root.querySelectorAll('[data-i18n]')) el.textContent = t(el.dataset.i18n);
  for (const el of root.querySelectorAll('[data-i18n-placeholder]')) el.placeholder = t(el.dataset.i18nPlaceholder);
  for (const el of root.querySelectorAll('[data-i18n-title]')) el.title = t(el.dataset.i18nTitle);
  // CSS-подпись «Подключение…» на плитках
  document.documentElement.style.setProperty('--i18n-connecting', JSON.stringify(t('room.connecting')));
}

export function setLang(value) {
  if (!LANGS.includes(value) || value === lang) return;
  lang = value;
  localStorage.setItem(STORAGE_KEY, value);
  applyI18n();
  updateSwitch();
  document.dispatchEvent(new CustomEvent('langchange'));
}

let switchEl;
function updateSwitch() {
  for (const b of switchEl?.querySelectorAll('button') ?? []) b.setAttribute('aria-pressed', b.dataset.lang === lang);
}

/** Переключатель RU | EN в правом верхнем углу. */
export function mountLangSwitch() {
  switchEl = document.createElement('div');
  switchEl.className = 'lang-switch';
  for (const code of LANGS) {
    const b = document.createElement('button');
    b.type = 'button';
    b.dataset.lang = code;
    b.textContent = code.toUpperCase();
    b.addEventListener('click', () => setLang(code));
    switchEl.append(b);
  }
  document.body.append(switchEl);
  updateSwitch();
}

applyI18n();
