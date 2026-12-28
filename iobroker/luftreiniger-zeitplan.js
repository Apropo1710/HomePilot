/*
 * HomePilot – Zeitpläne für den Luftreiniger (Philips AC0950, Adapter philips-air)
 *
 * Einrichten: in ioBroker unter „Skripte“ ein neues JavaScript-Skript anlegen, diesen Text einfügen,
 * speichern und starten. Zeitpläne danach nur noch in HomePilot (Luftreiniger > Zeitpläne) ändern.
 *
 * Geschaltet wird nur am Anfang und am Ende eines Zeitraums. Was dazwischen von Hand geändert wird, bleibt.
 */
const VERSION = 1;
const AIR = 'philips-air.0';
const BASE = '0_userdata.0.HomePilot';
const PLAN = BASE + '.airSchedule';         // Zeitpläne aus HomePilot
const STATUS = BASE + '.airScheduleStatus'; // Lebenszeichen und Fehler für HomePilot
const MEMORY = BASE + '.airScheduleMemory'; // merkt sich den laufenden Zeitraum über Neustarts
const MODES = { off: 'Aus', auto: 'Auto', sleep: 'Schlaf', medium: 'Mittel', turbo: 'Turbo' };
const MAX_TRIES = 10;
const LATE_MS = 12 * 3600 * 1000;

let memory = { key: null, after: null, end: 0 };
let job = null;    // { mode, tries } – noch nicht bestätigter Schaltbefehl
let lastError = '';

const pad = n => String(n).padStart(2, '0');
const dateKey = d => `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
const weekday = d => d.getDay() || 7; // 1 = Montag … 7 = Sonntag
const dayNumber = d => Math.round(Date.UTC(d.getFullYear(), d.getMonth(), d.getDate()) / 86400000);
const weekNumber = d => Math.floor((dayNumber(d) - (weekday(d) - 1)) / 7);

function parseDate(text) {
    const m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(String(text));
    return m ? new Date(+m[1], +m[2] - 1, +m[3]) : null;
}

function parseTime(text) {
    const m = /^(\d{2}):(\d{2})$/.exec(String(text));
    return m && +m[1] < 24 && +m[2] < 60 ? [+m[1], +m[2]] : null;
}

/** Beginnt der Zeitplan an diesem Tag? every: 0 = einmalig, sonst alle n Wochen ab der Woche des Startdatums. */
function occursOn(item, day) {
    const start = parseDate(item.start);
    if (!start || item.enabled === false) return false;
    if ((item.skip || []).includes(dateKey(day))) return false;
    if (!item.every) return dateKey(day) === dateKey(start);
    if (dayNumber(day) < dayNumber(start) || !(item.days || []).includes(weekday(day))) return false;
    return (weekNumber(day) - weekNumber(start)) % item.every === 0;
}

/** Laufender Zeitraum; überschneiden sich mehrere, gilt der zuletzt begonnene. */
function activePeriod(items, now) {
    let best = null;
    for (const item of items) {
        const from = parseTime(item.from), to = parseTime(item.to);
        if (!from || !to || !MODES[item.mode] || !MODES[item.after]) continue;
        for (const offset of [0, -1]) {
            const day = new Date(now.getFullYear(), now.getMonth(), now.getDate() + offset);
            if (!occursOn(item, day)) continue;
            const nextDay = to[0] * 60 + to[1] <= from[0] * 60 + from[1] ? 1 : 0;
            const begin = new Date(day.getFullYear(), day.getMonth(), day.getDate(), from[0], from[1]);
            const end = new Date(day.getFullYear(), day.getMonth(), day.getDate() + nextDay, to[0], to[1]);
            if (now >= begin && now < end && (!best || begin > best.begin)) {
                best = { key: `${item.id}|${dateKey(day)}|${item.mode}`, mode: item.mode, after: item.after, begin, end };
            }
        }
    }
    return best;
}

function readPlan() {
    const state = getState(PLAN);
    const doc = JSON.parse((state && state.val) || '{"items":[]}');
    return Array.isArray(doc.items) ? doc.items : [];
}

function confirmed(id, value) {
    const state = getState(id);
    return !!state && state.ack === true && state.val === value;
}

const done = mode => mode === 'off'
    ? confirmed(AIR + '.control.power', false)
    : confirmed(AIR + '.control.power', true) && confirmed(AIR + '.control.mode', mode);

function work() {
    if (!job) return;
    const current = job;
    if (done(current.mode)) { job = null; lastError = ''; return; }
    const online = getState(AIR + '.info.connection');
    if (!online || online.val !== true) { lastError = 'Luftreiniger nicht erreichbar'; return; } // wartet weiter
    if (current.tries >= MAX_TRIES) {
        lastError = `${MODES[current.mode]} wurde vom Luftreiniger nicht bestätigt`;
        log(lastError, 'warn');
        job = null;
        return;
    }
    current.tries++;
    const on = current.mode !== 'off';
    const needPower = !confirmed(AIR + '.control.power', on);
    if (needPower) setState(AIR + '.control.power', on, false);
    if (on) setTimeout(() => {
        if (job === current && !confirmed(AIR + '.control.mode', current.mode)) setState(AIR + '.control.mode', current.mode, false);
    }, needPower ? 3000 : 0);
    // Nach der Bestätigung gilt der Auftrag als erledigt; spätere Änderungen von Hand bleiben.
    setTimeout(() => { if (job === current && done(current.mode)) { job = null; lastError = ''; writeStatus(); } }, 15000);
}

function apply(mode, reason) {
    log(`Luftreiniger: ${MODES[mode]} (${reason})`);
    job = { mode, tries: 0 };
}

function remember(value) {
    memory = value;
    setState(MEMORY, JSON.stringify(value), true);
}

function writeStatus() {
    setState(STATUS, JSON.stringify({ version: VERSION, ts: Date.now(), active: memory.key, error: lastError }), true);
}

function tick() {
    try {
        const now = new Date();
        const period = activePeriod(readPlan(), now);
        if (period) {
            if (period.key !== memory.key) apply(period.mode, 'Zeitplan beginnt');
            if (period.key !== memory.key || period.after !== memory.after || period.end.getTime() !== memory.end) {
                remember({ key: period.key, after: period.after, end: period.end.getTime() });
            }
        } else if (memory.key) {
            // Endete der Zeitraum, während ioBroker lange aus war, wird nicht mehr nachträglich geschaltet.
            if (now.getTime() - memory.end < LATE_MS && MODES[memory.after]) apply(memory.after, 'Zeitplan endet');
            remember({ key: null, after: null, end: 0 });
        }
        work();
    } catch (e) {
        lastError = 'Zeitplan nicht lesbar: ' + e.message;
        log(lastError, 'error');
    }
    writeStatus();
}

const common = name => ({ name, type: 'string', role: 'json', read: true, write: true });
createState(PLAN, '{"items":[]}', common('HomePilot: Zeitpläne Luftreiniger'), () =>
    createState(STATUS, '{}', common('HomePilot: Zustand der Luftreiniger-Zeitpläne'), () =>
        createState(MEMORY, '{}', common('HomePilot: laufender Luftreiniger-Zeitplan'), () => {
            try {
                const saved = JSON.parse(getState(MEMORY).val || '{}');
                if (saved.key) memory = saved;
            } catch (e) { /* beginnt neu */ }
            on({ id: PLAN, change: 'any' }, tick);
            schedule('* * * * *', tick);
            tick();
        })));
