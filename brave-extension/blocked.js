const DEFAULTS = {
  alwaysBlock: true,
  studyEnabled: false, days: [1, 2, 3, 4, 5],
  startMin: 9 * 60, endMin: 23 * 60 + 59, dailyLimitMin: 0
};
function dayKey(d) {
  const p = n => String(n).padStart(2, "0");
  return d.getFullYear() + "-" + p(d.getMonth() + 1) + "-" + p(d.getDate());
}
function minToTime(m) {
  return String(Math.floor(m / 60)).padStart(2, "0") + ":" + String(m % 60).padStart(2, "0");
}
function inStudyWindow(st, now) {
  if (!st.studyEnabled) return false;
  const day = now.getDay();
  const t = now.getHours() * 60 + now.getMinutes();
  if (st.startMin <= st.endMin) return st.days.includes(day) && t >= st.startMin && t < st.endMin;
  const prev = (day + 6) % 7;
  return (st.days.includes(day) && t >= st.startMin) || (st.days.includes(prev) && t < st.endMin);
}

async function render() {
  const s = await chrome.storage.local.get(["settings", "usage", "lock"]);
  const st = Object.assign({}, DEFAULTS, s.settings || {});
  const now = new Date();
  const usage = s.usage && s.usage.date === dayKey(now) ? s.usage : { seconds: 0 };
  const study = inStudyWindow(st, now);
  const limit = st.dailyLimitMin > 0 && usage.seconds >= st.dailyLimitMin * 60;

  if (!st.alwaysBlock && !study && !limit) {
    window.location.href = "https://www.instagram.com/";
    return;
  }
  let reason = "";
  if (st.alwaysBlock) {
    reason = "BrainPal is set to block Instagram at all times. To change that, open BrainPal Lite settings and turn off the main switch.";
  } else if (study) {
    reason = "Study hours are on (" + minToTime(st.startMin) + " to " + minToTime(st.endMin) +
      "). Instagram opens again at " + minToTime(st.endMin) + ".";
  } else {
    reason = "You hit your daily limit of " + st.dailyLimitMin + " minutes. It resets at midnight.";
  }
  document.getElementById("reason").textContent = reason;
  document.getElementById("usage").textContent =
    "Today: " + Math.floor(usage.seconds / 60) + " min on Instagram" +
    (st.dailyLimitMin > 0 ? " of " + st.dailyLimitMin + " min" : "") + ".";
  const lock = s.lock || { lockedUntil: 0 };
  if (lock.lockedUntil > Date.now()) {
    document.getElementById("lock").textContent =
      "Settings are locked until " + new Date(lock.lockedUntil).toLocaleString() + ".";
  }
  setTimeout(render, 30000);
}
render();
