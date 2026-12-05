// BrainPal Lite - Brave/Chrome extension.
// Blocks instagram.com during study hours and after the daily limit.
// No-secret commitment lock, same design as the phone app.

const RULE_ID = 4101;
const TICK_ALARM = "bp-tick";
const TICK_MIN = 0.5; // 30 s; older Chromium clamps this to 1 min, still fine

const DEFAULTS = {
  alwaysBlock: true,   // main switch: block Instagram at all times
  studyEnabled: false,
  days: [1, 2, 3, 4, 5], // 0 = Sunday
  startMin: 9 * 60,
  endMin: 23 * 60 + 59,
  dailyLimitMin: 0       // 0 = no daily limit
};

function dayKey(d) {
  const p = n => String(n).padStart(2, "0");
  return d.getFullYear() + "-" + p(d.getMonth() + 1) + "-" + p(d.getDate());
}

async function readAll() {
  const s = await chrome.storage.local.get(["settings", "usage", "lock", "lastBeat"]);
  return {
    settings: Object.assign({}, DEFAULTS, s.settings || {}),
    usage: s.usage || { date: dayKey(new Date()), seconds: 0 },
    lock: s.lock || { lockedUntil: 0, unlockRequestedAt: 0 },
    lastBeat: s.lastBeat || 0
  };
}

function inStudyWindow(st, now) {
  if (!st.studyEnabled) return false;
  const day = now.getDay();
  const t = now.getHours() * 60 + now.getMinutes();
  const { startMin, endMin, days } = st;
  if (startMin <= endMin) {
    return days.includes(day) && t >= startMin && t < endMin;
  }
  const prev = (day + 6) % 7;
  return (days.includes(day) && t >= startMin) || (days.includes(prev) && t < endMin);
}

function limitReached(st, usage) {
  return st.dailyLimitMin > 0 && usage.seconds >= st.dailyLimitMin * 60;
}

async function isBlockedNow() {
  const { settings, usage } = await readAll();
  const now = new Date();
  const study = inStudyWindow(settings, now);
  const limit = limitReached(settings, usage);
  return {
    blocked: settings.alwaysBlock || study || limit,
    always: !!settings.alwaysBlock,
    study: study,
    limit: limit
  };
}

async function refreshRules() {
  const b = await isBlockedNow();
  const existing = await chrome.declarativeNetRequest.getDynamicRules();
  const has = existing.some(r => r.id === RULE_ID);
  if (b.blocked && !has) {
    await chrome.declarativeNetRequest.updateDynamicRules({
      removeRuleIds: [RULE_ID],
      addRules: [{
        id: RULE_ID,
        priority: 1,
        action: { type: "redirect", redirect: { extensionPath: "/blocked.html" } },
        condition: { requestDomains: ["instagram.com"], resourceTypes: ["main_frame"] }
      }]
    });
    // Redirect tabs that are already sitting on Instagram.
    const tabs = await chrome.tabs.query({ url: "*://*.instagram.com/*" });
    for (const t of tabs) {
      if (t.id) chrome.tabs.update(t.id, { url: chrome.runtime.getURL("blocked.html") });
    }
  } else if (!b.blocked && has) {
    await chrome.declarativeNetRequest.updateDynamicRules({ removeRuleIds: [RULE_ID] });
  }
}

async function isInstagramActive() {
  try {
    const win = await chrome.windows.getLastFocused();
    if (!win || !win.focused) return false;
    const tabs = await chrome.tabs.query({ active: true, windowId: win.id });
    const tab = tabs && tabs[0];
    if (!tab || !tab.url) return false;
    const host = new URL(tab.url).hostname;
    return host === "instagram.com" || host.endsWith(".instagram.com");
  } catch (e) {
    return false;
  }
}

async function tick() {
  const all = await readAll();
  const now = new Date();
  const key = dayKey(now);
  let usage = all.usage;
  if (usage.date !== key) usage = { date: key, seconds: 0 };
  if (await isInstagramActive()) usage.seconds += 30;
  await chrome.storage.local.set({ usage: usage, lastBeat: Date.now() });
  await refreshRules();
}

async function tamperCheck() {
  const { lastBeat } = await readAll();
  if (!lastBeat) return;
  const gapMin = Math.round((Date.now() - lastBeat) / 60000);
  if (gapMin >= 15) {
    const span = gapMin >= 90 ? Math.round(gapMin / 60) + " hours" : gapMin + " minutes";
    chrome.notifications.create("bp-tamper", {
      type: "basic",
      iconUrl: "icon128.png",
      title: "BrainPal was off",
      message: "BrainPal was disabled or the browser was closed for about " + span +
        ". Instagram was not blocked during that time."
    });
  }
}

chrome.runtime.onInstalled.addListener(async () => {
  const s = await chrome.storage.local.get(["settings"]);
  if (!s.settings) await chrome.storage.local.set({ settings: DEFAULTS });
  chrome.alarms.create(TICK_ALARM, { periodInMinutes: TICK_MIN });
  await refreshRules();
  chrome.runtime.openOptionsPage();
});

chrome.runtime.onStartup.addListener(async () => {
  chrome.alarms.create(TICK_ALARM, { periodInMinutes: TICK_MIN });
  await tamperCheck();
  await refreshRules();
});

chrome.alarms.onAlarm.addListener(alarm => {
  if (alarm.name === TICK_ALARM) tick();
});

chrome.storage.onChanged.addListener((changes, area) => {
  if (area === "local" && (changes.settings || changes.lock)) refreshRules();
});

chrome.action.onClicked.addListener(() => chrome.runtime.openOptionsPage());

// Make sure the alarm exists even after a service-worker restart.
chrome.alarms.get(TICK_ALARM, a => {
  if (!a) chrome.alarms.create(TICK_ALARM, { periodInMinutes: TICK_MIN });
});
refreshRules();
