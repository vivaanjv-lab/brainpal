const DAY_CHECKBOXES = () => Array.from(document.querySelectorAll("#days input[type=checkbox]"));

const DEFAULTS = {
  alwaysBlock: true,
  studyEnabled: false,
  days: [1, 2, 3, 4, 5],
  startMin: 9 * 60,
  endMin: 23 * 60 + 59,
  dailyLimitMin: 0
};

function minToTime(m) {
  return String(Math.floor(m / 60)).padStart(2, "0") + ":" + String(m % 60).padStart(2, "0");
}
function timeToMin(s) {
  const parts = (s || "00:00").split(":");
  return parseInt(parts[0], 10) * 60 + parseInt(parts[1], 10);
}
function dayKey(d) {
  const p = n => String(n).padStart(2, "0");
  return d.getFullYear() + "-" + p(d.getMonth() + 1) + "-" + p(d.getDate());
}
function inStudyWindow(st, now) {
  if (!st.studyEnabled) return false;
  const day = now.getDay();
  const t = now.getHours() * 60 + now.getMinutes();
  if (st.startMin <= st.endMin) {
    return st.days.includes(day) && t >= st.startMin && t < st.endMin;
  }
  const prev = (day + 6) % 7;
  return (st.days.includes(day) && t >= st.startMin) || (st.days.includes(prev) && t < st.endMin);
}
function isLocked(lock) {
  return lock.lockedUntil && lock.lockedUntil > Date.now();
}
function fmt(ts) {
  return new Date(ts).toLocaleString();
}

let currentLock = { lockedUntil: 0, unlockRequestedAt: 0 };

async function load() {
  const s = await chrome.storage.local.get(["settings", "usage", "lock"]);
  const st = Object.assign({}, DEFAULTS, s.settings || {});
  currentLock = s.lock || { lockedUntil: 0, unlockRequestedAt: 0 };

  document.getElementById("alwaysBlock").checked = st.alwaysBlock;
  document.getElementById("studyEnabled").checked = st.studyEnabled;
  DAY_CHECKBOXES().forEach(cb => { cb.checked = st.days.includes(parseInt(cb.value, 10)); });
  document.getElementById("start").value = minToTime(st.startMin);
  document.getElementById("end").value = minToTime(st.endMin);
  document.getElementById("dailyLimitMin").value = st.dailyLimitMin;

  renderStatus(st, s.usage || { date: dayKey(new Date()), seconds: 0 });
  renderLock();
  renderIncognito();
}

function renderStatus(st, usage) {
  const now = new Date();
  const u = usage.date === dayKey(now) ? usage : { date: dayKey(now), seconds: 0 };
  const usedMin = Math.floor(u.seconds / 60);
  const study = inStudyWindow(st, now);
  const limit = st.dailyLimitMin > 0 && u.seconds >= st.dailyLimitMin * 60;
  const blocking = st.alwaysBlock || study || limit;
  let text = "Right now: Instagram is <b>" + (blocking ? "BLOCKED" : "allowed") + "</b>";
  if (st.alwaysBlock) text += " (main switch: blocked at all times)";
  if (!st.alwaysBlock && study) text += " (study hours " + minToTime(st.startMin) + "-" + minToTime(st.endMin) + ")";
  if (!st.alwaysBlock && limit) text += " (daily limit reached)";
  text += "<br>Today: " + usedMin + " min on Instagram" +
    (st.dailyLimitMin > 0 ? " of " + st.dailyLimitMin + " min" : "") + ".";
  document.getElementById("status").innerHTML = text;
}

function renderIncognito() {
  if (!chrome.extension.isAllowedIncognitoAccess) return;
  chrome.extension.isAllowedIncognitoAccess(allowed => {
    if (!allowed) {
      const el = document.getElementById("incog");
      el.style.display = "block";
      el.textContent = "Private windows are NOT covered right now. To block Instagram there too: brave://extensions, BrainPal Lite, Details, turn on \"Allow in private\".";
    }
  });
}

function setInputsDisabled(dis) {
  document.getElementById("alwaysBlock").disabled = dis;
  document.getElementById("studyEnabled").disabled = dis;
  DAY_CHECKBOXES().forEach(cb => { cb.disabled = dis; });
  document.getElementById("start").disabled = dis;
  document.getElementById("end").disabled = dis;
  document.getElementById("dailyLimitMin").disabled = dis;
  document.getElementById("save").disabled = dis;
}

function renderLock() {
  const area = document.getElementById("lockArea");
  const now = Date.now();
  const lock = currentLock;
  area.innerHTML = "";
  if (isLocked(lock)) {
    setInputsDisabled(true);
    const p = document.createElement("p");
    p.innerHTML = "<b>Locked until " + fmt(lock.lockedUntil) + ".</b> Settings are read-only.";
    area.appendChild(p);
    const cooldownEnd = (lock.unlockRequestedAt || 0) + 24 * 3600 * 1000;
    if (!lock.unlockRequestedAt) {
      const b = document.createElement("button");
      b.textContent = "Request early unlock (starts 24h cooldown)";
      b.onclick = async () => {
        currentLock.unlockRequestedAt = Date.now();
        await chrome.storage.local.set({ lock: currentLock });
        renderLock();
      };
      area.appendChild(b);
    } else if (now < cooldownEnd) {
      const p2 = document.createElement("p");
      p2.textContent = "Early unlock requested. You can unlock at " + fmt(cooldownEnd) + ".";
      area.appendChild(p2);
    } else {
      const b = document.createElement("button");
      b.textContent = "Unlock now (cooldown finished)";
      b.onclick = async () => {
        currentLock = { lockedUntil: 0, unlockRequestedAt: 0 };
        await chrome.storage.local.set({ lock: currentLock });
        setInputsDisabled(false);
        renderLock();
      };
      area.appendChild(b);
    }
  } else {
    setInputsDisabled(false);
    const p = document.createElement("p");
    p.textContent = "Not locked.";
    area.appendChild(p);
    const lab = document.createElement("label");
    lab.textContent = "Lock settings until: ";
    const inp = document.createElement("input");
    inp.type = "datetime-local";
    inp.id = "lockUntil";
    lab.appendChild(inp);
    area.appendChild(lab);
    const b = document.createElement("button");
    b.textContent = "Lock";
    b.onclick = async () => {
      const v = document.getElementById("lockUntil").value;
      if (!v) return;
      const ts = new Date(v).getTime();
      if (!ts || ts <= Date.now() + 60000) {
        alert("Pick a time at least a minute in the future.");
        return;
      }
      currentLock = { lockedUntil: ts, unlockRequestedAt: 0 };
      await chrome.storage.local.set({ lock: currentLock });
      renderLock();
    };
    area.appendChild(b);
  }
}

document.getElementById("save").addEventListener("click", async () => {
  if (isLocked(currentLock)) return;
  const days = DAY_CHECKBOXES().filter(cb => cb.checked).map(cb => parseInt(cb.value, 10));
  let lim = parseInt(document.getElementById("dailyLimitMin").value, 10);
  if (isNaN(lim) || lim < 0) lim = 0;
  if (lim > 1440) lim = 1440;
  const settings = {
    alwaysBlock: document.getElementById("alwaysBlock").checked,
    studyEnabled: document.getElementById("studyEnabled").checked,
    days: days.length ? days : DEFAULTS.days,
    startMin: timeToMin(document.getElementById("start").value),
    endMin: timeToMin(document.getElementById("end").value),
    dailyLimitMin: lim
  };
  await chrome.storage.local.set({ settings: settings });
  document.getElementById("savedMsg").textContent = " Saved.";
  setTimeout(() => { document.getElementById("savedMsg").textContent = ""; }, 2000);
  load();
});

load();
setInterval(load, 10000);
