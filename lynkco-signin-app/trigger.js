/**
 * trigger.js —— 到点触发入口（无界面）
 *
 * 谁调用它：常驻循环脚本（AutoJs6「运行」trigger.js 后常驻后台，每 15 秒醒一次、每分钟判断一次是否到点）。
 *           AutoJs6「定时任务 → 广播触发任务」勾选「开机时 / AutoJs6 启动时 / 每分钟一次」作为看门狗反复拉起它：
 *           已在跑（trigger_loop.lock 4 分钟内有更新）时新实例立刻退出，不会重复执行。
 *           打开「领克助手」界面（main.js）永远不会执行本文件，也不会自动跑任何任务。
 *           每 15 秒写 DATA_DIR/trigger_heartbeat.txt，界面「体检」据此显示后台定时是否在跑。
 *
 * 它做什么：读同一份 settings.json / state.json，找出“现在这一分钟到点、今天该执行、且今天还没执行过”的任务，
 *           依次执行（空调预约 → 签到 → 分享），写日志与状态，继续下一轮。
 *           空调预约优先走 USP 接口直发（usp-api.js，纯 HTTP，不亮屏、不需要无障碍、锁屏也能跑）；
 *           接口不可用或未成功时回退界面模拟（需要亮屏解锁 + 无障碍）。
 *           签到 / 分享优先走接口直调（lynkco-api.js，纯 HTTP，不亮屏，锁屏也能跑）；
 *           接口凭据不可用或失败时回退界面模拟（需要亮屏解锁 + 无障碍）。
 *           常驻循环还会检查 DATA_DIR/usp_command.json（你明确写入的单条指定动作），执行后写 usp_command_result.json。
 *           某条任务需要本人完成验证（need_confirm）时立即停止，把领克 APP 的验证页留在屏幕上等你。
 *
 * 调度：AutoJs6 定时任务「每分钟一次」调用本脚本，脚本自己做时间窗口判断（0~20 分钟），无到点任务时秒退。
 * 随机时刻：签到 / 分享每天在「基准时间 ~ 基准+随机分钟」内取一个固定时刻（main.js 同算法），降低规律性检测风险。
 * 积分记账：签到 / 分享成功后按设置里的固定值在 state.points 记账（+2 / +5 默认），界面显示真实核对值 + 记账。
 */

var tasks = require("./tasks.js");
var api = require("./lynkco-api.js");
var uspApi = require("./usp-api.js");

var CFG = {
    windowMinutes: 20,     // 到点后多少分钟内仍算“命中”
    splashWaitMin: 5000,
    maxSchedules: 3,
    loopIntervalMs: 15000, // 常驻循环唤醒间隔（毫秒）
    loopStaleMs: 240000,   // 锁文件超过 4 分钟未更新才认为常驻实例已死、允许新实例接管
    wakeRenewMs: 480000,   // 唤醒锁 8 分钟续一次
    wakeTimeoutMs: 540000  // 唤醒锁单次时长（9 分钟）
};

// ============================ 数据目录（与 main.js 一致） ============================
function resolveDataDir() {
    var shared = "/sdcard/LynkCoAutoSignin";
    var own = "";
    try {
        if (typeof context !== "undefined" && context && context.getExternalFilesDir) {
            var pkg = "" + (context.getPackageName ? context.getPackageName() : "");
            var ext = context.getExternalFilesDir(null);
            if (ext && pkg && pkg.indexOf("autojs") < 0 && pkg.indexOf("autox") < 0) {
                own = ext.getAbsolutePath() + "/LynkCoAutoSignin";
            }
        }
    } catch (e) {}
    if (!own) return shared;   // AutoJs6 本体：沿用 /sdcard/LynkCoAutoSignin
    // 打包后的独立应用：若已获“所有文件访问权限”，优先与 AutoJs6 版共用同一份数据（状态/积分/token），否则退回应用专属目录
    try {
        files.ensureDir(shared);
        var probe = shared + "/.probe_own_app";
        files.write(probe, "1");
        files.remove(probe);
        return shared;
    } catch (e2) {}
    try { files.ensureDir(own); } catch (e3) {}
    return own;
}

var DATA_DIR = resolveDataDir();
var STATE_FILE = DATA_DIR + "/state.json";
var SETTINGS_FILE = DATA_DIR + "/settings.json";
var LOG_FILE = DATA_DIR + "/log.txt";
api.configure(DATA_DIR);
uspApi.configure(DATA_DIR);

function pad2(n) { return n < 10 ? "0" + n : "" + n; }
function fmtDate(d) { return d.getFullYear() + "-" + pad2(d.getMonth() + 1) + "-" + pad2(d.getDate()); }
function todayStr() { return fmtDate(new Date()); }
function nowHM() {
    var d = new Date();
    return pad2(d.getHours()) + ":" + pad2(d.getMinutes());
}
function nowTimeStr() {
    var d = new Date();
    return pad2(d.getHours()) + ":" + pad2(d.getMinutes()) + ":" + pad2(d.getSeconds());
}
function ensureDataDir() { try { files.ensureDir(DATA_DIR + "/"); } catch (e) {} }
function readJson(path, def) {
    try {
        if (files.exists(path)) {
            var o = JSON.parse("" + files.read(path));
            if (o) return o;
        }
    } catch (e) {}
    return def;
}
function writeJson(path, obj) {
    try { ensureDataDir(); files.write(path, JSON.stringify(obj)); } catch (e) {}
}
// 写回 state.json 前先与磁盘最新内容合并：常驻循环执行任务可能耗时几十秒（车控轮询/分享等），
// 期间界面侧写入的车况、行程缓存等字段不能被循环启动时的旧快照覆盖（其余字段仍是本次任务改后的值）
function saveStateMerged(st) {
    try {
        var latest = readJson(STATE_FILE, {});
        if (latest && typeof latest === "object") {
            var keep = ["vehicle", "vehicleTs", "trips", "comfort", "acTemp"];
            for (var i = 0; i < keep.length; i++) {
                var k = keep[i];
                if (latest[k] !== undefined) st[k] = latest[k];
            }
        }
    } catch (e) {}
    writeJson(STATE_FILE, st);
}
function parseTime(str) {
    var m = /^(\d{1,2}):(\d{2})$/.exec(("" + str).trim());
    if (!m) return null;
    var h = parseInt(m[1], 10);
    var mi = parseInt(m[2], 10);
    if (h < 0 || h > 23 || mi < 0 || mi > 59) return null;
    return { h: h, m: mi };
}
function toMinutes(t) { return t.h * 60 + t.m; }
function clampInt(v, lo, hi, def) {
    var n = parseInt(v, 10);
    if (isNaN(n)) n = def;
    if (n < lo) n = lo;
    if (n > hi) n = hi;
    return n;
}

// 随机时刻（与 main.js 完全相同的算法）：每天在 [基准时间, 基准时间+随机分钟] 取一个固定时刻
function dailyOffset(dateStr, key, jitter) {
    var j = parseInt(jitter, 10) || 0;
    if (j <= 0) return 0;
    var str = "" + dateStr + "|" + key;
    var h = 7;
    for (var i = 0; i < str.length; i++) h = (h * 131 + str.charCodeAt(i)) % 2147483647;
    return h % (j + 1);
}
function targetMinutes(baseTime, dateStr, key, jitter) {
    var t = parseTime(baseTime);
    if (!t) return -1;
    var m = t.h * 60 + t.m + dailyOffset(dateStr, key, jitter);
    if (m >= 1440) m = m % 1440;
    return m;
}
function fmtMinutes(m) {
    if (m < 0) return "--:--";
    var h = Math.floor(m / 60) % 24;
    var mi = m % 60;
    return pad2(h) + ":" + pad2(mi);
}

// ============================ 日志 ============================
function trimLog() {
    try {
        var txt = files.exists(LOG_FILE) ? ("" + files.read(LOG_FILE)) : "";
        var arr = txt.split("\n");
        if (arr.length > 900) files.write(LOG_FILE, arr.slice(arr.length - 820).join("\n"));
    } catch (e) {}
}
function appLog(tag, msg) {
    ensureDataDir();
    var line = "[" + todayStr() + " " + nowTimeStr() + "] [" + tag + "] " + msg;
    try { files.append(LOG_FILE, line + "\n"); trimLog(); } catch (e) {}
    writeLoopLock(); // 执行耗时任务期间也刷新锁，避免看门狗误判常驻实例已死
}

// ============================ 设置 / 状态 ============================
function normalizeSchedules(list) {
    var out = [];
    if (list && typeof list.length === "number") {
        for (var i = 0; i < list.length && out.length < CFG.maxSchedules; i++) {
            var s = list[i] || {};
            var t = parseTime(s.time) ? s.time : "07:45";
            var temp = parseInt(s.temp, 10);
            if (!(temp >= 16 && temp <= 30)) temp = 24;
            var days = [];
            if (s.days && typeof s.days.length === "number") {
                for (var j = 0; j < s.days.length; j++) {
                    var dv = parseInt(s.days[j], 10);
                    if (dv >= 0 && dv <= 6 && days.indexOf(dv) < 0) days.push(dv);
                }
            }
            if (days.length === 0) days = [1, 2, 3, 4, 5];
            var seat = parseInt(s.seat, 10);
            if (!(seat >= 0 && seat <= 3)) seat = 0;
            out.push({
                id: s.id ? ("" + s.id) : ("s" + (i + 1)),
                enabled: s.enabled === undefined ? true : !!s.enabled,
                time: t, temp: temp, days: days, seat: seat, wheel: !!s.wheel
            });
        }
    }
    return out;
}

function loadSettings() {
    var saved = readJson(SETTINGS_FILE, {});
    var out = {
        signinTime: parseTime(saved.signinTime) ? saved.signinTime : "08:30",
        signinWeekdaysOnly: !!saved.signinWeekdaysOnly,
        shareTime: parseTime(saved.shareTime) ? saved.shareTime : "12:00",
        shareChannel: saved.shareChannel === "poster" ? "poster" : "link",
        signinJitter: clampInt(saved.signinJitter, 0, 240, 30),
        shareJitter: clampInt(saved.shareJitter, 0, 240, 60),
        signinPoints: clampInt(saved.signinPoints, 0, 100, 2),
        sharePoints: clampInt(saved.sharePoints, 0, 100, 5),
        backToPrevApp: saved.backToPrevApp === undefined ? true : !!saved.backToPrevApp,
        schedules: normalizeSchedules(saved.schedules)
    };
    if (!saved.schedules && saved.acTime) {
        // 兼容 v1.x 设置
        var temp = parseInt(saved.acTemp, 10);
        if (!(temp >= 16 && temp <= 30)) temp = 24;
        out.schedules = [{
            id: "s1",
            enabled: saved.acEnabled === undefined ? true : !!saved.acEnabled,
            time: parseTime(saved.acTime) ? saved.acTime : "07:45",
            temp: temp,
            days: saved.acWeekdaysOnly ? [1, 2, 3, 4, 5] : [0, 1, 2, 3, 4, 5, 6],
            seat: 0, wheel: false
        }];
    }
    return out;
}

function loadState() {
    var st = readJson(STATE_FILE, {});
    if (!st.signinDays || typeof st.signinDays !== "object") st.signinDays = {};
    if (!st.signinDate) st.signinDate = "";
    if (!st.signinPaused) st.signinPaused = "";
    if (!st.signinAt) st.signinAt = "";
    if (!st.shareDate) st.shareDate = "";
    if (!st.shareStatus) st.shareStatus = "";
    if (!st.shareMsg) st.shareMsg = "";
    if (!st.shareAt) st.shareAt = "";
    if (!st.runs || typeof st.runs !== "object") st.runs = {};
    if (!st.points || typeof st.points !== "object") st.points = {};
    if (typeof st.points.verified !== "number" || isNaN(st.points.verified)) st.points.verified = 0;
    if (!st.points.verifiedAt) st.points.verifiedAt = 0;
    if (!st.points.credits || typeof st.points.credits !== "object") st.points.credits = {};
    return st;
}

// 积分记账（与 main.js 同一份 state.points 结构）：每天每类只记一次
function addPointCredit(st, kind, value) {
    var v = parseInt(value, 10) || 0;
    if (v <= 0) return false;
    var k = todayStr() + "|" + kind;
    if (st.points.credits[k]) return false;
    st.points.credits[k] = { v: v, at: new Date().getTime() };
    return true;
}
function pendingPoints(st) {
    var base = st.points.verifiedAt || 0, sum = 0;
    for (var k in st.points.credits) {
        var it = st.points.credits[k];
        if (it && it.at > base) sum += (parseInt(it.v, 10) || 0);
    }
    return sum;
}

// ============================ 环境检查 ============================
function isLocked() {
    try {
        var km = context.getSystemService("keyguard");
        if (km) return !!km.isKeyguardLocked();
    } catch (e) {}
    try { return !device.isScreenOn(); } catch (e2) { return false; }
}

function a11yOn() {
    try { return !!auto.service; } catch (e) { return false; }
}

function markRun(st, today, id, status) {
    if (!st.runs[today]) st.runs[today] = {};
    st.runs[today][id] = { status: status, at: nowHM() };
}

// ============================ 主流程 ============================
function heartbeat() {
    try { ensureDataDir(); files.write(DATA_DIR + "/trigger_heartbeat.txt", todayStr() + " " + nowTimeStr()); } catch (e) {}
}

function main() {
    heartbeat();
    var now = new Date();
    var hour = now.getHours();
    if (hour >= 23) return; // 23:00 后不自动触发
    var locked = isLocked();
    var a11y = a11yOn();
    var ast = null;
    try { api.reload(); ast = api.status(); } catch (eA) { ast = { available: false }; }
    var apiOk = !!(ast && ast.available && !ast.expired);
    if (!apiOk && !a11y) {
        appLog("系统", "到点触发时无障碍未开启，且接口凭据不可用，跳过本次");
        return;
    }
    var unlockedOnce = false;
    // 需要做界面任务时才调用（不会空跑亮屏）：无安全锁屏时自动点亮 + 上滑解锁；有安全锁屏则返回 false
    function ensureUi() {
        if (!a11y) return false;
        if (!locked) return true;
        if (!unlockedOnce) {
            unlockedOnce = true;
            var okW = false;
            try { okW = tasks.wakeUnlock(function (m) { appLog("系统", m); }); } catch (eW) {}
            locked = isLocked();
            if (okW && !locked) appLog("系统", "已自动点亮屏幕并解锁（无安全锁屏）");
        }
        return !locked;
    }

    var settings = loadSettings();
    var state = loadState();
    var today = todayStr();
    var weekDay = now.getDay();
    var nowMin = hour * 60 + now.getMinutes();
    var prevPkg = "";
    try { prevPkg = currentPackage(); } catch (e0) {}

    function due(target) {
        var t = parseTime(target);
        if (!t) return false;
        var diff = nowMin - toMinutes(t);
        return diff >= 0 && diff <= CFG.windowMinutes;
    }

    // 1) 空调预约
    for (var i = 0; i < settings.schedules.length; i++) {
        var s = settings.schedules[i];
        if (!s.enabled) continue;
        if (s.days.indexOf(weekDay) < 0) continue;
        if (state.runs[today] && state.runs[today][s.id]) continue; // 今天已处理过（无论结果，不重复刷）
        if (!due(s.time)) continue;

        appLog("空调", "到点触发：" + s.time + " · " + s.temp + "°C" + (s.seat > 0 ? " · 主驾座椅" + s.seat + "档" : "") + (s.wheel ? " · 方向盘加热" : ""));
        var ra = null;
        var viaApi = false;
        try {
            if (uspApi.available()) {
                appLog("空调", "先走接口直发（USP，不亮屏、不需要无障碍）");
                ra = uspApi.runAircon({ temp: s.temp, seat: s.seat, wheel: s.wheel, onLog: function (m) { appLog("空调", m); } });
                viaApi = !!(ra && ra.source === "usp");
                if (ra && !ra.ok) {
                    appLog("空调", "接口未成功：" + (ra.msg || "未知原因")
                        + (ra.status === "blocked_in_use" ? "（车辆使用中，接口/界面都无法远控）" : "，改用界面模拟"));
                }
            }
        } catch (eAc) {
            appLog("空调", "接口异常：" + eAc + "，改用界面模拟");
            ra = null;
        }
        if (!ra || !ra.ok) {
            if (viaApi && ra && ra.status === "blocked_in_use") {
                markRun(state, today, s.id, "failed");
                appLog("空调", "未成功：" + (ra.msg || "车辆正在使用中"));
                saveStateMerged(state);
                break;
            }
            if (locked && !ensureUi()) {
                markRun(state, today, s.id, "skipped");
                saveStateMerged(state);
                appLog("空调", "到点但手机处于安全锁屏无法自动解锁，或无障碍未开启，跳过本次空调预约");
                break;
            }
            if (!a11y) {
                markRun(state, today, s.id, "skipped");
                saveStateMerged(state);
                appLog("空调", "到点但无障碍未开启，跳过本次空调预约");
                break;
            }
            ra = tasks.runAircon({ temp: s.temp, seat: s.seat, wheel: s.wheel, onLog: function (m) { appLog("空调", m); } });
        }
        if (ra && ra.ok) {
            markRun(state, today, s.id, "ok");
            appLog("空调", "成功：" + (ra.msg || "已执行"));
        } else if (ra && ra.status === "need_confirm") {
            markRun(state, today, s.id, "need_confirm");
            saveStateMerged(state);
            appLog("空调", "需要你在领克APP里完成控车验证，已停止本次后续任务");
            return;
        } else {
            markRun(state, today, s.id, "failed");
            appLog("空调", "未成功：" + ((ra && ra.msg) || "未知原因"));
        }
        saveStateMerged(state);
        break; // 同一分钟只做一个预约
    }

    // 2) 签到（随机时刻：基准时间 + 当天固定偏移）
    if (settings.signinTime) {
        var wdSkip = settings.signinWeekdaysOnly && (weekDay === 0 || weekDay === 6);
        var sTarget = targetMinutes(settings.signinTime, today, "signin", settings.signinJitter);
        var sDue = (sTarget >= 0) && (nowMin >= sTarget) && (nowMin <= sTarget + CFG.windowMinutes);
        if (!wdSkip && state.signinDate !== today && state.signinPaused !== today && sDue) {
            appLog("签到", "到点触发：基准 " + settings.signinTime + " + 随机 → 今日 " + fmtMinutes(sTarget) + "（窗口 " + CFG.windowMinutes + " 分钟）");
            var rs = null;
            if (apiOk) {
                appLog("签到", "先走接口直调（不亮屏）");
                rs = api.runCheckin({ onLog: function (m) { appLog("签到", m); } });
                if (!rs || !rs.ok) {
                    if (ensureUi()) {
                        appLog("签到", "接口未成功：" + ((rs && rs.msg) || "未知原因") + "，改用界面模拟");
                        rs = tasks.runCheckin({ onLog: function (m) { appLog("签到", m); } });
                    } else {
                        appLog("签到", "接口未成功且当前锁屏/无无障碍，无法回退界面模拟：" + ((rs && rs.msg) || "未知原因"));
                    }
                }
            } else if (ensureUi()) {
                appLog("签到", "接口凭据不可用，改用界面模拟");
                rs = tasks.runCheckin({ onLog: function (m) { appLog("签到", m); } });
            } else {
                appLog("签到", "接口凭据不可用且锁屏/无无障碍，跳过本次");
            }
            if (rs) {
                if (rs.ok) {
                    state.signinDate = today;
                    state.signinAt = nowHM();
                    state.signinDays[today] = 1;
                    state.signinPaused = "";
                    appLog("签到", "成功：" + (rs.msg || "签到成功"));
                    if (!rs.already && addPointCredit(state, "signin", settings.signinPoints)) {
                        appLog("积分", "签到完成记账 +" + settings.signinPoints + "（固定值）→ 显示 " + (state.points.verified + pendingPoints(state)) + "（待核对）");
                    }
                } else if (rs.status === "need_confirm") {
                    state.signinPaused = today;
                    saveStateMerged(state);
                    appLog("签到", "需要你在领克APP里完成验证，已停止本次后续任务");
                    return;
                } else {
                    appLog("签到", "未确认成功：" + ((rs && rs.msg) || "未知原因"));
                }
            }
            saveStateMerged(state);
        }
    }

    // 3) 分享（每天只尝试一次；随机时刻）
    var shTarget = settings.shareTime ? targetMinutes(settings.shareTime, today, "share", settings.shareJitter) : -1;
    var shDue = (shTarget >= 0) && (nowMin >= shTarget) && (nowMin <= shTarget + CFG.windowMinutes);
    if (settings.shareTime && state.shareDate !== today && shDue) {
        appLog("分享", "到点触发：基准 " + settings.shareTime + " + 随机 → 今日 " + fmtMinutes(shTarget) + "（窗口 " + CFG.windowMinutes + " 分钟）");
        var rsh = null;
        if (apiOk) {
            appLog("分享", "先走接口直调（不亮屏）");
            rsh = api.runShare({ onLog: function (m) { appLog("分享", m); } });
            if (!rsh || !rsh.ok) {
                if (ensureUi()) {
                    appLog("分享", "接口未成功：" + ((rsh && rsh.msg) || "未知原因") + "，改用界面模拟");
                    rsh = tasks.runShare({ channel: settings.shareChannel, onLog: function (m) { appLog("分享", m); } });
                } else {
                    appLog("分享", "接口未成功且当前锁屏/无无障碍，无法回退界面模拟：" + ((rsh && rsh.msg) || "未知原因"));
                }
            }
        } else if (ensureUi()) {
            appLog("分享", "接口凭据不可用，改用界面模拟（渠道：" + (settings.shareChannel === "poster" ? "保存海报" : "复制链接") + "）");
            rsh = tasks.runShare({ channel: settings.shareChannel, onLog: function (m) { appLog("分享", m); } });
        } else {
            appLog("分享", "接口凭据不可用且锁屏/无无障碍，跳过本次");
        }
        if (rsh) {
            state.shareDate = today;
            state.shareAt = nowHM();
            if (rsh.ok && rsh.status === "confirmed") {
                state.shareStatus = "confirmed";
                state.shareMsg = rsh.msg || "已分享并核对通过";
                appLog("分享", "成功：" + state.shareMsg);
            } else if (rsh.ok) {
                state.shareStatus = "unverified";
                state.shareMsg = (rsh && rsh.msg) || "已分享，积分暂未变化";
                appLog("分享", "已上报，积分暂未变化（记为待关注）");
            } else {
                state.shareStatus = "failed";
                state.shareMsg = (rsh && rsh.msg) || "分享未完成";
                appLog("分享", "未完成：" + state.shareMsg);
            }
            if (rsh.ok && addPointCredit(state, "share", settings.sharePoints)) {
                appLog("积分", "分享已上报记账 +" + settings.sharePoints + "（固定值）→ 显示 " + (state.points.verified + pendingPoints(state)) + "（待核对）");
            }
            saveStateMerged(state);
        }
    }
}

// ============================ 常驻循环 ============================
function myPid() {
    try { return android.os.Process.myPid(); } catch (e) { return 0; }
}
function readLoopLock() {
    try {
        var a = ("" + files.read(DATA_DIR + "/trigger_loop.lock")).split(":");
        return { pid: parseInt(a[0], 10) || 0, ts: parseInt(a[1], 10) || 0 };
    } catch (e) { return { pid: 0, ts: 0 }; }
}
function writeLoopLock() {
    try { ensureDataDir(); files.write(DATA_DIR + "/trigger_loop.lock", myPid() + ":" + new Date().getTime()); } catch (e) {}
}
function pidAlive(pid) {
    try { return pid > 0 && files.exists("/proc/" + pid); } catch (e) { return false; }
}
var wakeLock = null;
function acquireWake(timeoutMs) {
    try {
        if (typeof power !== "undefined" && power && power.acquireWakeLock) {
            power.acquireWakeLock(timeoutMs);
            return true;
        }
    } catch (e) {}
    // AutoJs6 无 power 模块：直接用 Java PowerManager 申请部分唤醒锁（CPU 保持，屏幕不亮）
    try {
        if (!wakeLock) {
            var pm = context.getSystemService(android.content.Context.POWER_SERVICE);
            if (pm) wakeLock = pm.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "lynkco:trigger_loop");
        }
        if (wakeLock) {
            wakeLock.acquire(timeoutMs);
            return true;
        }
    } catch (e2) {}
    return false;
}

function startResident() {
    var nowMs = new Date().getTime();
    var me = myPid();
    var lk = readLoopLock();
    // 已有常驻实例在跑：同进程且锁很新 → 本进程另一个线程；或另一存活进程持锁 → 立刻退出（看门狗幂等）
    if (lk.ts > 0 && nowMs - lk.ts < CFG.loopStaleMs) {
        if (lk.pid === me) return false;
        if (pidAlive(lk.pid)) return false;
        // 持锁进程已死（如被系统清理后由「开机时 / AutoJs6 启动时」重新拉起）：直接接管
    }
    writeLoopLock();
    try {
        tasks.CFG.backToPrevApp = true;
        tasks.CFG.splashWaitMin = CFG.splashWaitMin;
        tasks.CFG.splashWaitMax = CFG.splashWaitMin + 3000;
    } catch (e) {}
    var wakeOk = acquireWake(CFG.wakeRenewMs + 60000);
    appLog("系统", "常驻循环启动（每 " + Math.round(CFG.loopIntervalMs / 1000) + " 秒轮询，每分钟判断到点）" + (wakeOk ? " · 已申请唤醒锁" : " · 未申请到唤醒锁"));
    var lastMinute = "";
    var lastWake = new Date().getTime();
    while (true) {
        try {
            heartbeat();
            writeLoopLock();
            // 处理单次指定动作命令文件（DATA_DIR/usp_command.json，只在文件存在时执行）
            try { uspApi.pollCommand(function (m) { appLog("接口车控", m); }); } catch (eCmd) {}
            var now = new Date();
            if (wakeOk && now.getTime() - lastWake > CFG.wakeRenewMs) {
                acquireWake(CFG.wakeTimeoutMs);
                lastWake = now.getTime();
            }
            var curHM = pad2(now.getHours()) + ":" + pad2(now.getMinutes());
            if (curHM !== lastMinute) {
                lastMinute = curHM;
                main();
            }
        } catch (err) {
            appLog("系统", "trigger 循环异常：" + err);
        }
        sleep(CFG.loopIntervalMs);
    }
}

try {
    startResident();
} catch (err) {
    appLog("系统", "trigger 异常：" + err);
}
try { exit(); } catch (e2) {}
