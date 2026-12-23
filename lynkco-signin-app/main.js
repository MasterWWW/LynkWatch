/**
 * 领克助手 v2.0.0 —— AutoJs6 带界面版主脚本（"ui" 模式）
 *
 * 设计稿 v2 落地：5 个 Tab（今日 / 车控 / 行车 / 计划 / 记录）+ 设置页 + 编辑预约页 + 行程详情页
 * 行为原则：打开应用只显示状态，绝不自动执行任何任务；点哪个按钮做哪件事。
 *           定时执行交由常驻脚本 trigger.js（AutoJs6 后台循环轮询，定时任务负责开机/启动时拉起），与界面无关。
 *
 * 数据层：签到/分享/积分 → 接口直调层 lynkco-api.js（纯 HTTP，不亮屏，凭据在 api_creds.json）；
 *           车况/车控（空调/座椅/方向盘加热）→ USP 接口层 usp-api.js（纯 HTTP，不亮屏、不依赖无障碍）；
 *           仅接口不可用时回退无障碍层 tasks.js（不保存账号与控车密码）。
 * 接口登录凭证有效期（refreshToken 名义约 30 天，实测每次续期顺延 ≈30 天）显示在今日页「接口层」与「设置 → 接口凭据」；
 * 只要 30 天内续期过一次就无需重新登录，连续 30 天不用才需在电脑上重登一次。
 * 自动化流程在 tasks.js。
 *
 * 数据文件（state.json / settings.json / log.txt）在数据目录：
 *   AutoJs6 里跑：/sdcard/LynkCoAutoSignin/
 *   打包成 APP 后：/sdcard/Android/data/com.lynkco.autosignin/files/LynkCoAutoSignin/
 */

"ui";

var tasks = require("./tasks.js");
var api = require("./lynkco-api.js");
var uspApi = require("./usp-api.js");
var APP_VERSION = "2.3.3";

var CFG = {
    logKeepLines: 800,
    logShowLines: 36,
    vehicleMaxChars: 1600,
    maxSchedules: 3
};

// ============================ 颜色 ============================
var C = {
    bg: "#F4F5F7", card: "#FFFFFF", txt: "#17202A", sub: "#8A8F99", muted: "#A0A6B0",
    div: "#E7E9ED", chip: "#F0F2F5", box: "#F4F5F7", body: "#5D6470",
    orange: "#E8641A", green: "#1E9E5A", amber: "#C77700", red: "#D64545",
    blue: "#1F6FEB", gray: "#8A8F99", dotOff: "#C9CDD4", white: "#FFFFFF"
};

// ============================ 数据目录与读写 ============================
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

// ============================ 图标资源 ============================
// 界面图标取自领克 APP 4.2.8 原资源（部分白色线性图标按浅色界面重新着色），随脚本 icons/ 目录分发；
// 启动时复制到固定位置，UI XML 里用 file:/// 绝对路径引用（AutoJs6 运行与打包版通用）。
var ICON_DIR = "/sdcard/LynkCoAutoSignin/icons";
var ICON_FILES = ["veh_car", "veh_elec", "veh_oil", "veh_temp_in", "veh_temp_out",
    "ac_fan_on", "ac_fan_off", "ac_plus", "ac_minus", "ac_rapid_cool", "ac_rapid_heat", "ac_air",
    "heat_seat", "heat_wheel", "seat_vent", "refresh",
    "qc_lock", "qc_window", "qc_trunk", "qc_find",
    "qc_lock_w", "qc_window_w", "qc_trunk_w", "qc_find_w"];
function iconUrl(name) { return "file://" + ICON_DIR + "/" + name + ".png"; }
function ensureIcons() {
    var srcDir = "";
    try { srcDir = files.path("./icons"); } catch (e0) { return; }
    try { files.ensureDir(ICON_DIR + "/"); } catch (e1) { return; }
    for (var i = 0; i < ICON_FILES.length; i++) {
        var n = ICON_FILES[i];
        var sp = srcDir + "/" + n + ".png";
        var fp = ICON_DIR + "/" + n + ".png";
        try {
            if (!files.exists(sp)) continue;
            try { if (files.exists(fp)) files.remove(fp); } catch (eR) {}
            files.copy(sp, fp);
        } catch (eC) {}
    }
}
ensureIcons();

function pad2(n) { return n < 10 ? "0" + n : "" + n; }
function fmtDate(d) { return d.getFullYear() + "-" + pad2(d.getMonth() + 1) + "-" + pad2(d.getDate()); }
function todayStr() { return fmtDate(new Date()); }
function nowTimeStr() {
    var d = new Date();
    return pad2(d.getHours()) + ":" + pad2(d.getMinutes()) + ":" + pad2(d.getSeconds());
}
function nowHM() {
    var d = new Date();
    return pad2(d.getHours()) + ":" + pad2(d.getMinutes());
}
function ensureDataDir() {
    try { files.ensureDir(DATA_DIR + "/"); } catch (e) {}
}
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
    try {
        ensureDataDir();
        files.write(path, JSON.stringify(obj));
    } catch (e) {}
}

function parseTime(str) {
    var m = /^(\d{1,2}):(\d{2})$/.exec(("" + str).trim());
    if (!m) return null;
    var h = parseInt(m[1], 10);
    var mi = parseInt(m[2], 10);
    if (h < 0 || h > 23 || mi < 0 || mi > 59) return null;
    return { h: h, m: mi };
}

function clampInt(v, lo, hi, def) {
    var n = parseInt(v, 10);
    if (isNaN(n)) n = def;
    if (n < lo) n = lo;
    if (n > hi) n = hi;
    return n;
}

// ============================ 随机时刻（同一天固定，每天重算） ============================
// 每天在 [基准时间, 基准时间+随机分钟] 内用日期做种子取一个固定时刻；trigger.js 用同一算法保持一致。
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

// ============================ 设置 ============================
var DEFAULT_SETTINGS = {
    signinTime: "08:30", signinWeekdaysOnly: false,
    shareTime: "12:00", shareChannel: "link",   // link = 复制链接 | poster = 保存海报
    signinJitter: 30, shareJitter: 60,          // 随机分钟：当天在 [基准时间, 基准+N 分] 取一个固定时刻
    signinPoints: 2, sharePoints: 5,            // 固定加分（记账用，可在设置里改）
    backToPrevApp: true, showCapsule: true,
    // 车控页卡片顺序（长按板块可上下调整）：model 3D车模(底部合并车锁/车窗/尾门/寻车四个图标) | veh 车辆状态 | loc 车辆位置 | ac 空调调节 | comfort 舒适加热
    carCardOrder: ["model", "veh", "loc", "ac", "comfort"],
    // 车控页顶部标题 / 副标题（可点击重命名）
    carTitle: "车控", carSubTitle: "领克08 · 2023款",
    // 地图（选填）：none 不填（仅跳转手机地图 App）| tencent | amap；Key 由用户自行到开放平台申请，只存本机
    mapProvider: "none", mapKey: "", mapSecret: "", mapStyleId: ""
};

function normalizeSchedules(list, saved) {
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
            seat = (seat >= 1 ? 1 : 0);   // APP 里座椅加热只有开/关，旧数据 2、3 档统一按「开」
            out.push({
                id: s.id ? ("" + s.id) : ("s" + (i + 1)),
                enabled: s.enabled === undefined ? true : !!s.enabled,
                time: t, temp: temp, days: days, seat: seat, wheel: !!s.wheel
            });
        }
        return out;
    }
    // 迁移 v1.x 的单一空调计划（acTime / acTemp / acWeekdaysOnly）
    if (saved && saved.acTime) {
        var t2 = parseTime(saved.acTime) ? saved.acTime : "07:45";
        var temp2 = parseInt(saved.acTemp, 10);
        if (!(temp2 >= 16 && temp2 <= 30)) temp2 = 24;
        out.push({
            id: "s1",
            enabled: saved.acEnabled === undefined ? true : !!saved.acEnabled,
            time: t2, temp: temp2,
            days: saved.acWeekdaysOnly ? [1, 2, 3, 4, 5] : [0, 1, 2, 3, 4, 5, 6],
            seat: 0, wheel: false
        });
        return out;
    }
    out.push({ id: "s1", enabled: true, time: "07:45", temp: 24, days: [1, 2, 3, 4, 5], seat: 0, wheel: false });
    return out;
}

function loadSettings() {
    var saved = readJson(SETTINGS_FILE, {});
    var out = {};
    for (var k in DEFAULT_SETTINGS) {
        out[k] = (saved[k] === undefined || saved[k] === null) ? DEFAULT_SETTINGS[k] : saved[k];
    }
    out.signinWeekdaysOnly = !!out.signinWeekdaysOnly;
    out.backToPrevApp = !!out.backToPrevApp;
    out.showCapsule = !!out.showCapsule;
    if (!parseTime(out.signinTime)) out.signinTime = "08:30";
    if (!parseTime(out.shareTime)) out.shareTime = "12:00";
    if (out.shareChannel !== "poster" && out.shareChannel !== "link") out.shareChannel = "link";
    out.signinJitter = clampInt(out.signinJitter, 0, 240, 30);
    out.shareJitter = clampInt(out.shareJitter, 0, 240, 60);
    out.signinPoints = clampInt(out.signinPoints, 0, 100, 2);
    out.sharePoints = clampInt(out.sharePoints, 0, 100, 5);
    if (out.mapProvider !== "tencent" && out.mapProvider !== "amap") out.mapProvider = "none";
    out.mapKey = (out.mapKey === null || out.mapKey === undefined) ? "" : ("" + out.mapKey).replace(/^\s+|\s+$/g, "");
    out.mapSecret = (out.mapSecret === null || out.mapSecret === undefined) ? "" : ("" + out.mapSecret).replace(/^\s+|\s+$/g, "");
    out.mapStyleId = (out.mapStyleId === null || out.mapStyleId === undefined) ? "" : ("" + out.mapStyleId).replace(/^\s+|\s+$/g, "");
    if (out.mapProvider !== "none" && !out.mapKey) out.mapProvider = "none";
    out.carCardOrder = normCarCardOrder(out.carCardOrder);
    out.carTitle = normCarText(out.carTitle, 12, DEFAULT_SETTINGS.carTitle);
    out.carSubTitle = normCarText(out.carSubTitle, 24, DEFAULT_SETTINGS.carSubTitle);
    out.schedules = normalizeSchedules(saved.schedules, saved);
    return out;
}
function normCarText(v, maxLen, dft) {
    var s = (v === null || v === undefined) ? "" : ("" + v).replace(/^\s+|\s+$/g, "");
    if (!s) return dft;
    if (s.length > maxLen) s = s.substring(0, maxLen);
    return s;
}
// qc（快捷车控四个按钮）已合并进 3D 车模板块底部，不再作为独立卡片
var CAR_CARD_IDS = ["model", "veh", "loc", "ac", "comfort"];
var CAR_CARD_NAMES = { model: "3D 车模", veh: "车辆状态", loc: "车辆位置", ac: "空调调节", comfort: "舒适加热" };
function normCarCardOrder(order) {
    var out = [];
    var hadModel = false;
    if (order && typeof order.length === "number") {
        for (var i = 0; i < order.length; i++) {
            var k = "" + order[i];
            if (CAR_CARD_IDS.indexOf(k) >= 0 && out.indexOf(k) < 0) {
                if (k === "model") hadModel = true;
                out.push(k);
            }
        }
    }
    // 老版本保存的顺序没有 model：3D 车模补到最前面（旧的 qc 会被过滤掉，四个按钮已在车模底部）
    if (!hadModel) out.unshift("model");
    for (var j = 0; j < CAR_CARD_IDS.length; j++) if (out.indexOf(CAR_CARD_IDS[j]) < 0) out.push(CAR_CARD_IDS[j]);
    return out;
}

var settings = loadSettings();
tasks.CFG.backToPrevApp = settings.backToPrevApp;

// ============================ 状态 ============================
var state = readJson(STATE_FILE, {});

function normalizeState() {
    if (!state.signinDays || typeof state.signinDays !== "object") state.signinDays = {};
    if (!state.signinDate) state.signinDate = "";
    if (!state.shareDate) state.shareDate = "";
    if (!state.shareStatus) state.shareStatus = "";
    if (!state.shareMsg) state.shareMsg = "";
    if (!state.signinPaused) state.signinPaused = "";
    if (!state.vehicleTs) state.vehicleTs = 0;
    // 结构化车况（电量续航 / 油量续航 / 车内温度 / 车外温度 + 车辆定位，全部来自只读车况接口）
    if (!state.vehicle || typeof state.vehicle !== "object") state.vehicle = null;
    if (state.vehicle) {
        state.vehicle = {
            elecRange: state.vehicle.elecRange,
            fuelRange: state.vehicle.fuelRange,
            interiorTemp: state.vehicle.interiorTemp,
            exteriorTemp: state.vehicle.exteriorTemp,
            humidity: state.vehicle.humidity,
            latitude: state.vehicle.latitude,
            longitude: state.vehicle.longitude,
            altitude: state.vehicle.altitude,
            marsCoordinates: state.vehicle.marsCoordinates,
            posCanBeTrusted: state.vehicle.posCanBeTrusted,
            carLocatorStatUploadEn: state.vehicle.carLocatorStatUploadEn,
            locationTime: state.vehicle.locationTime,
            // 空调/座舱通风状态（用于车控页合并后的单按钮显示；climateOnAt 用于 15 分钟自动关闭后不再误判为开）
            climateOn: state.vehicle.climateOn === true,
            climateOnAt: parseInt(state.vehicle.climateOnAt, 10) || 0,
            airBlowerOpen: state.vehicle.airBlowerOpen === true,
            defrostOn: state.vehicle.defrostOn === true,
            health: (state.vehicle.health && typeof state.vehicle.health === "object") ? state.vehicle.health : null
        };
    }
    // 行车日志缓存（最近 30 天行程列表；只存本机，不含轨迹点）
    if (!state.trips || typeof state.trips !== "object") state.trips = {};
    if (!state.trips.list || typeof state.trips.list.length !== "number") state.trips.list = [];
    state.trips.at = parseInt(state.trips.at, 10) || 0;
    state.trips.startTime = parseInt(state.trips.startTime, 10) || 0;
    state.trips.endTime = parseInt(state.trips.endTime, 10) || 0;
    state.trips.pageIndex = parseInt(state.trips.pageIndex, 10) || 0;
    state.trips.total = parseInt(state.trips.total, 10) || 0;
    if (!state.signinAt) state.signinAt = "";
    if (!state.shareAt) state.shareAt = "";
    if (!state.runs || typeof state.runs !== "object") state.runs = {};
    if (!state.comfort || typeof state.comfort !== "object") state.comfort = { seat: 0, passenger: 0, wheel: 0, seatVent: 0, passengerVent: 0 };
    // 档位：0=关，1~3=档位；旧版 wheel 为 true/false，旧版开启时发的是 2 档
    if (state.comfort.wheel === true) state.comfort.wheel = 2;
    else if (state.comfort.wheel === false) state.comfort.wheel = 0;
    state.comfort.seat = clampInt(state.comfort.seat, 0, 3, 0);
    state.comfort.passenger = clampInt(state.comfort.passenger, 0, 3, 0);
    state.comfort.wheel = clampInt(state.comfort.wheel, 0, 3, 0);
    state.comfort.seatVent = clampInt(state.comfort.seatVent, 0, 3, 0);
    state.comfort.passengerVent = clampInt(state.comfort.passengerVent, 0, 3, 0);
    // 车控激活态计时：车内通风 60 秒、急速调节 15 分钟（与车端自动关闭时间一致）
    state.airUntil = parseInt(state.airUntil, 10) || 0;
    state.rapidMode = (state.rapidMode === "cool" || state.rapidMode === "heat") ? state.rapidMode : "";
    state.rapidUntil = parseInt(state.rapidUntil, 10) || 0;
    // 今日签到真实收益（来自接口前后积分对比/接口返回奖励）与领克接口给出的连续签到天数
    if (!state.signinGain || typeof state.signinGain !== "object") state.signinGain = { date: "", value: 0 };
    if (!state.signinContinue || typeof state.signinContinue !== "object") state.signinContinue = { date: "", days: 0 };
    // 手动空调温度（16~30℃，0.5 步进）
    var acT = parseFloat(state.acTemp);
    if (!(acT >= 16 && acT <= 30)) acT = 24;
    state.acTemp = Math.round(acT * 2) / 2;
    // 积分：verified = 最近一次核对到的真实积分；credits = 旧版本固定值记账遗留（兼容读取，不再新增）
    if (!state.points || typeof state.points !== "object") state.points = {};
    if (typeof state.points.verified !== "number" || isNaN(state.points.verified)) state.points.verified = 0;
    if (!state.points.verifiedAt) state.points.verifiedAt = 0;
    if (!state.points.credits || typeof state.points.credits !== "object") state.points.credits = {};
}
normalizeState();

function saveState() { writeJson(STATE_FILE, state); }
function saveSettings() { writeJson(SETTINGS_FILE, settings); tasks.CFG.backToPrevApp = settings.backToPrevApp; }

function markRun(today, id, status) {
    if (!state.runs[today]) state.runs[today] = {};
    state.runs[today][id] = { status: status, at: nowHM() };
    saveState();
}

// ============================ 积分（真实积分更新 + 旧固定值记账兼容读取） ============================
// 每次签到 / 分享完成，按设置里的固定值记一笔（同一天同类只记一次）；
// 积分真实值只在「启动只读核对 / 点补拉」时更新：verified 设为真实值，并清掉之前的记账。
function addPointCredit(kind, value) {
    var v = parseInt(value, 10) || 0;
    if (v <= 0) return false;
    var today = todayStr();
    var k = today + "|" + kind;
    if (state.points.credits[k]) return false;
    state.points.credits[k] = { v: v, at: new Date().getTime() };
    saveState();
    return true;
}
function pendingPoints() {
    var base = state.points.verifiedAt || 0;
    var sum = 0;
    for (var k in state.points.credits) {
        var it = state.points.credits[k];
        if (it && it.at > base) sum += (parseInt(it.v, 10) || 0);
    }
    return sum;
}
function pointsDisplayValue() {
    return (state.points.verified || 0) + pendingPoints();
}
function setPointsVerified(value) {
    state.points.verified = parseInt(value, 10) || 0;
    state.points.verifiedAt = new Date().getTime();
    for (var k in state.points.credits) {
        var it = state.points.credits[k];
        if (it && it.at <= state.points.verifiedAt) delete state.points.credits[k];
    }
    saveState();
}
function fmtTsShort(ts) {
    if (!ts) return "";
    var d = new Date(parseInt(ts, 10));
    return pad2(d.getMonth() + 1) + "-" + pad2(d.getDate()) + " " + pad2(d.getHours()) + ":" + pad2(d.getMinutes());
}

// ============================ 状态文案 ============================
var DAY_NAMES = ["星期日", "星期一", "星期二", "星期三", "星期四", "星期五", "星期六"];
var DAY_ORDER = [1, 2, 3, 4, 5, 6, 0];      // UI 顺序：周一..周日
var DAY_CHARS = ["一", "二", "三", "四", "五", "六", "日"];
var DAY_SHORT = ["周日", "周一", "周二", "周三", "周四", "周五", "周六"];

function hasAll(arr, sub) {
    for (var i = 0; i < sub.length; i++) if (arr.indexOf(sub[i]) < 0) return false;
    return true;
}
function fmtDaysShort(days) {
    if (days.length === 7) return "每天";
    if (days.length === 5 && hasAll(days, [1, 2, 3, 4, 5])) return "工作日";
    if (days.length === 2 && hasAll(days, [6, 0])) return "周末";
    var arr = [];
    for (var d = 0; d <= 6; d++) if (days.indexOf(d) >= 0) arr.push(DAY_SHORT[d]);
    return arr.join("、");
}

function signinStatusView(today) {
    if (state.signinDate === today) {
        var gain = (state.signinGain && state.signinGain.date === today) ? (parseInt(state.signinGain.value, 10) || 0) : 0;
        return { pill: "已完成", color: C.green, sub: "今日已完成" + (state.signinAt ? " · " + state.signinAt : "") + (gain > 0 ? " · 积分 +" + gain : "") };
    }
    if (state.signinPaused === today) {
        return { pill: "待确认", color: C.amber, sub: "领克 APP 需要验证一次，完成后回来" };
    }
    var sj = settings.signinJitter > 0 ? (" 起随机 → 今日 " + fmtMinutes(targetMinutes(settings.signinTime, today, "signin", settings.signinJitter))) : "";
    return { pill: "待签到", color: C.orange, sub: "接口直签 · 按真实积分入账 · 定时 " + settings.signinTime + sj };
}

function shareStatusView(today) {
    if (state.shareDate === today) {
        if (state.shareStatus === "confirmed") {
            return { pill: "已完成", color: C.green, sub: "已分享并核对通过" + (state.shareAt ? " · " + state.shareAt : "") };
        }
        if (state.shareStatus === "unverified") {
            return { pill: "待关注", color: C.amber, sub: "已分享，任务页未显示完成" };
        }
        return { pill: "未完成", color: C.red, sub: state.shareMsg || "上次分享未完成" };
    }
    var shj = settings.shareJitter > 0 ? (" 起随机 → 今日 " + fmtMinutes(targetMinutes(settings.shareTime, today, "share", settings.shareJitter))) : "";
    return { pill: "未完成", color: C.sub, sub: "预计 +" + settings.sharePoints + " · 定时 " + settings.shareTime + shj };
}

function schedMeta(s) {
    var parts = [fmtDaysShort(s.days)];
    if (s.seat > 0) parts.push("主驾座椅加热");
    if (s.wheel) parts.push("方向盘加热");
    return parts.join(" · ");
}

function schedSummary() {
    var lines = [];
    for (var i = 0; i < settings.schedules.length; i++) {
        var s = settings.schedules[i];
        var line = (s.enabled ? "" : "（停用）") + fmtDaysShort(s.days) + " " + s.time + " · " + s.temp + "°C";
        if (s.seat > 0) line += " · 座椅加热";
        if (s.wheel) line += " · 方向盘加热";
        lines.push(line);
    }
    if (lines.length === 0) return "还没有预约，点「编辑预约」新增（最多 3 条）";
    return lines.join("\n");
}

function firstEnabledSchedule() {
    for (var i = 0; i < settings.schedules.length; i++) {
        if (settings.schedules[i].enabled) return settings.schedules[i];
    }
    return null;
}

// ============================ 日志 ============================
function trimLog() {
    try {
        var txt = files.exists(LOG_FILE) ? ("" + files.read(LOG_FILE)) : "";
        var arr = txt.split("\n");
        if (arr.length > CFG.logKeepLines + 20) {
            files.write(LOG_FILE, arr.slice(arr.length - CFG.logKeepLines).join("\n"));
        }
    } catch (e) {}
}

function appLog(tag, msg) {
    ensureDataDir();
    var line = "[" + todayStr() + " " + nowTimeStr() + "] [" + tag + "] " + msg;
    try {
        files.append(LOG_FILE, line + "\n");
        trimLog();
    } catch (e) {}
    ui.run(function () {
        try { if (settingsOpen) refreshSettingsLog(); } catch (e2) {}
    });
}

function buildLogText() {
    var lines = [];
    try {
        if (files.exists(LOG_FILE)) {
            var all = ("" + files.read(LOG_FILE)).split("\n");
            for (var i = 0; i < all.length; i++) {
                if (all[i] && all[i].replace(/\s/g, "").length > 0) lines.push(all[i]);
            }
        }
    } catch (e) {}
    if (lines.length === 0) return "暂无记录";
    var start = Math.max(0, lines.length - CFG.logShowLines);
    var out = [], lastDate = "";
    var re = /^\[(\d{4}-\d{2}-\d{2}) (\d{2}:\d{2}):\d{2}\] \[([^\]]+)\] (.*)$/;
    for (var j = start; j < lines.length; j++) {
        var m = re.exec(lines[j]);
        if (m) {
            if (m[1] !== lastDate) {
                if (out.length) out.push("");
                out.push("【" + m[1] + "】");
                lastDate = m[1];
            }
            out.push(" " + m[2] + " [" + m[3] + "] " + m[4]);
        } else {
            out.push(lines[j]);
        }
    }
    return out.join("\n");
}

function exportLog() {
    try {
        if (!files.exists(LOG_FILE)) { toast("暂无记录可导出"); return; }
        var txt = "" + files.read(LOG_FILE);
        if (!txt.replace(/\s/g, "")) { toast("暂无记录可导出"); return; }
        // 自动脱敏：token / deviceId / 手机号 / 坐标
        txt = txt.replace(/(refreshToken|accessToken|token|gl_dev_id|hardwareDeviceId|deviceId)(["':：=\s]+)([A-Za-z0-9\-_\.]{4,})/gi, "$1$2******");
        txt = txt.replace(/(1[3-9]\d)\d{6}(\d{2})/g, "$1******$2");
        txt = txt.replace(/(-?\d{2}\.\d{2})\d+,\s*(-?\d{2}\.\d{2})\d+/g, "$1****, $2****");
        ensureDataDir();
        var p = DATA_DIR + "/log_export.txt";
        files.write(p, txt);
        appLog("系统", "日志已导出：" + p);
        toast("已导出到 " + p);
    } catch (e) {
        toast("导出失败：" + e);
    }
}

// ============================ 签到统计 ============================
function recordSigninDay(today) {
    state.signinDays[today] = 1;
    var dt = new Date();
    dt.setDate(dt.getDate() - 120);
    var cutoff = fmtDate(dt);
    for (var k in state.signinDays) {
        if (k < cutoff) delete state.signinDays[k];
    }
}

function calcStreak(today) {
    var count = 0;
    var d = new Date();
    if (state.signinDays[today] !== 1) d.setDate(d.getDate() - 1);
    for (var i = 0; i < 4000; i++) {
        if (state.signinDays[fmtDate(d)] === 1) {
            count++;
            d.setDate(d.getDate() - 1);
        } else {
            break;
        }
    }
    return count;
}

// ============================ 界面布局 ============================
ui.layout(
    <frame bg="#F4F5F7" w="*" h="*">
        <vertical id="mainRoot" w="*" h="*">
            <scroll id="pageToday" w="*" h="0dp" layout_weight="1">
                <vertical padding="16dp">
                    <horizontal gravity="center_vertical">
                        <vertical layout_weight="1">
                            <text text="领克助手" textSize="22sp" textColor="#17202A" textStyle="bold" />
                            <text id="txtDate" text="" textSize="12sp" textColor="#8A8F99" marginTop="2dp" />
                        </vertical>
                        <text id="btnOpenSettings" text="设置" textSize="13sp" textColor="#1F6FEB" padding="8dp" />
                    </horizontal>

                    <card w="*" cardCornerRadius="14dp" cardElevation="0dp" cardBackgroundColor="#FFFFFF" marginTop="14dp">
                        <vertical padding="14dp">
                            <horizontal gravity="center_vertical">
                                <text text="每日签到" textSize="15sp" textColor="#17202A" textStyle="bold" layout_weight="1" />
                                <card cardCornerRadius="10dp" cardElevation="0dp" cardBackgroundColor="#F0F2F5">
                                    <text id="pillSignin" text="待签到" textSize="11sp" textColor="#E8641A" paddingLeft="9dp" paddingRight="9dp" paddingTop="4dp" paddingBottom="4dp" />
                                </card>
                            </horizontal>
                            <text id="txtStreak" text="连续 0 天" textSize="22sp" textColor="#17202A" textStyle="bold" marginTop="8dp" />
                            <text id="txtSigninSub" text="" textSize="12sp" textColor="#5D6470" marginTop="4dp" w="*" />
                            <text id="txtSigninSub2" text="接口直调（不亮屏）· 凭据仅存本机" textSize="11sp" textColor="#A0A6B0" marginTop="2dp" />
                            <button id="btnSignin" text="立即签到" w="*" h="42dp" textSize="14sp" marginTop="10dp" />
                        </vertical>
                    </card>

                    <card w="*" cardCornerRadius="14dp" cardElevation="0dp" cardBackgroundColor="#FFFFFF" marginTop="12dp">
                        <vertical padding="14dp">
                            <horizontal gravity="center_vertical">
                                <text text="分享文章" textSize="15sp" textColor="#17202A" textStyle="bold" layout_weight="1" />
                                <card cardCornerRadius="10dp" cardElevation="0dp" cardBackgroundColor="#F0F2F5">
                                    <text id="pillShare" text="未完成" textSize="11sp" textColor="#8A8F99" paddingLeft="9dp" paddingRight="9dp" paddingTop="4dp" paddingBottom="4dp" />
                                </card>
                            </horizontal>
                            <text id="txtShareSub" text="" textSize="12sp" textColor="#5D6470" marginTop="8dp" w="*" />
                            <text id="txtShareSub2" text="" textSize="11sp" textColor="#A0A6B0" marginTop="2dp" w="*" />
                            <button id="btnShare" text="立即分享" w="*" h="42dp" textSize="14sp" marginTop="10dp" />
                        </vertical>
                    </card>

                    <card w="*" cardCornerRadius="14dp" cardElevation="0dp" cardBackgroundColor="#FFFFFF" marginTop="12dp">
                        <vertical padding="14dp">
                            <horizontal gravity="center_vertical">
                                <text text="我的积分" textSize="15sp" textColor="#17202A" textStyle="bold" layout_weight="1" />
                                <text id="btnPointsPull" text="补拉积分" textSize="12sp" textColor="#1F6FEB" padding="6dp" />
                            </horizontal>
                            <text id="txtPointsNow" text="—" textSize="26sp" textColor="#17202A" textStyle="bold" marginTop="4dp" />
                            <text id="txtPointsBreak" text="" textSize="11sp" textColor="#8A8F99" marginTop="2dp" w="*" />
                            <text id="txtPointsNote" text="" textSize="11sp" textColor="#A0A6B0" marginTop="2dp" w="*" />
                        </vertical>
                    </card>

                    <card w="*" cardCornerRadius="14dp" cardElevation="0dp" cardBackgroundColor="#FFFFFF" marginTop="12dp">
                        <vertical padding="12dp">
                            <horizontal gravity="center_vertical">
                                <text text="接口层" textSize="13sp" textColor="#17202A" layout_weight="1" />
                                <card cardCornerRadius="10dp" cardElevation="0dp" cardBackgroundColor="#F0F2F5">
                                    <text id="pillApi" text="未接入" textSize="11sp" textColor="#8A8F99" paddingLeft="9dp" paddingRight="9dp" paddingTop="4dp" paddingBottom="4dp" />
                                </card>
                            </horizontal>
                            <text id="txtApiLine" text="签到/分享走接口直调，不亮屏；未配置凭据时回退为手机辅助（无障碍模拟点击）" textSize="11sp" textColor="#8A8F99" marginTop="4dp" w="*" />
                        </vertical>
                    </card>

                    <text text="打开本应用只显示状态，不会自动执行任何任务；点哪个按钮做哪件事。" textSize="11sp" textColor="#A0A6B0" marginTop="14dp" w="*" />
                    <text text="" marginBottom="10dp" />
                </vertical>
            </scroll>

            <scroll id="pageCar" w="*" h="0dp" layout_weight="1" visibility="gone">
                <vertical padding="16dp">
                    <horizontal gravity="center_vertical">
                        <vertical layout_weight="1">
                            <horizontal id="carTitleRow" gravity="center_vertical" paddingTop="3dp" paddingBottom="3dp">
                                <text id="txtCarTitle" text="车控" textSize="22sp" textColor="#17202A" textStyle="bold" />
                            </horizontal>
                            <horizontal id="carSubRow" gravity="center_vertical" paddingTop="3dp" paddingBottom="3dp">
                                <text id="txtCarSub" text="领克08 · 2023款" textSize="12sp" textColor="#8A8F99" />
                            </horizontal>
                        </vertical>
                        <horizontal id="btnCarRefresh" gravity="center_vertical" padding="8dp">
                            <img src="file:///sdcard/LynkCoAutoSignin/icons/refresh.png" w="16dp" h="16dp" />
                            <text id="txtCarRefresh" text="读取" textSize="13sp" textColor="#1F6FEB" marginLeft="3dp" />
                        </horizontal>
                    </horizontal>

                    <card id="card3d" w="*" cardCornerRadius="14dp" cardElevation="0dp" cardBackgroundColor="#FFFFFF" marginTop="12dp">
                        <vertical>
                            <vertical id="car3dFrame" w="*" h="230dp" bg="#10151C">
                                <frame id="car3dBoxFrame" w="*" h="*">
                                    <frame id="car3dBox" w="*" h="*" />
                                    <text id="txt3dLoading" text="3D 车模加载中…" textSize="12sp" textColor="#A0A6B0" layout_gravity="center" />
                                    <vertical paddingLeft="16dp" paddingTop="14dp" paddingRight="12dp" paddingBottom="8dp">
                                        <horizontal gravity="bottom">
                                            <text id="txt3dTotalRange" text="—" textSize="36sp" textColor="#FFFFFF" textStyle="bold" />
                                            <text id="txt3dTotalUnit" text="km" textSize="14sp" textColor="#E6EAF0" marginLeft="4dp" marginBottom="7dp" />
                                        </horizontal>
                                        <horizontal marginTop="2dp" gravity="center_vertical">
                                            <img src="file:///sdcard/LynkCoAutoSignin/icons/veh_elec.png" w="15dp" h="15dp" />
                                            <text id="txt3dElecRange" text="—" textSize="12sp" textColor="#E6EAF0" textStyle="bold" marginLeft="3dp" />
                                            <img src="file:///sdcard/LynkCoAutoSignin/icons/veh_oil.png" w="15dp" h="15dp" marginLeft="12dp" />
                                            <text id="txt3dFuelRange" text="—" textSize="12sp" textColor="#E6EAF0" textStyle="bold" marginLeft="3dp" />
                                        </horizontal>
                                    </vertical>
                                </frame>
                            </vertical>
                        </vertical>
                    </card>
                    <card id="cardVehStatus" w="*" cardCornerRadius="14dp" cardElevation="0dp" cardBackgroundColor="#FFFFFF" marginTop="12dp">
                        <vertical padding="14dp">
                            <horizontal gravity="center_vertical">
                                <img src="file:///sdcard/LynkCoAutoSignin/icons/veh_car.png" w="18dp" h="18dp" />
                                <text text="车辆状态" textSize="15sp" textColor="#17202A" textStyle="bold" layout_weight="1" marginLeft="6dp" />
                                <text id="txtCarUpdated" text="未读取" textSize="11sp" textColor="#8A8F99" />
                                <text text="›" textSize="20sp" textColor="#C0C6CF" marginLeft="4dp" />
                            </horizontal>
                            <horizontal marginTop="12dp" gravity="center_vertical">
                                <horizontal w="0dp" layout_weight="1" gravity="center_vertical">
                                    <img src="file:///sdcard/LynkCoAutoSignin/icons/veh_elec.png" w="24dp" h="24dp" />
                                    <vertical marginLeft="8dp">
                                        <text text="电量续航" textSize="11sp" textColor="#8A8F99" />
                                        <text id="txtVehElec" text="—" textSize="18sp" textColor="#17202A" textStyle="bold" marginTop="1dp" />
                                    </vertical>
                                </horizontal>
                                <horizontal w="0dp" layout_weight="1" gravity="center_vertical">
                                    <img src="file:///sdcard/LynkCoAutoSignin/icons/veh_oil.png" w="24dp" h="24dp" />
                                    <vertical marginLeft="8dp">
                                        <text text="油量续航" textSize="11sp" textColor="#8A8F99" />
                                        <text id="txtVehFuel" text="—" textSize="18sp" textColor="#17202A" textStyle="bold" marginTop="1dp" />
                                    </vertical>
                                </horizontal>
                            </horizontal>
                            <horizontal marginTop="12dp" gravity="center_vertical">
                                <horizontal w="0dp" layout_weight="1" gravity="center_vertical">
                                    <img src="file:///sdcard/LynkCoAutoSignin/icons/veh_temp_in.png" w="24dp" h="24dp" />
                                    <vertical marginLeft="8dp">
                                        <text text="车内温度" textSize="11sp" textColor="#8A8F99" />
                                        <text id="txtVehTempIn" text="—" textSize="18sp" textColor="#17202A" textStyle="bold" marginTop="1dp" />
                                    </vertical>
                                </horizontal>
                                <horizontal w="0dp" layout_weight="1" gravity="center_vertical">
                                    <img src="file:///sdcard/LynkCoAutoSignin/icons/veh_temp_out.png" w="24dp" h="24dp" />
                                    <vertical marginLeft="8dp">
                                        <text text="车外温度" textSize="11sp" textColor="#8A8F99" />
                                        <text id="txtVehTempOut" text="—" textSize="18sp" textColor="#17202A" textStyle="bold" marginTop="1dp" />
                                    </vertical>
                                </horizontal>
                            </horizontal>
                        </vertical>
                    </card>

                    <card id="cardLoc" w="*" cardCornerRadius="14dp" cardElevation="0dp" cardBackgroundColor="#FFFFFF" marginTop="12dp">
                        <vertical padding="14dp">
                            <horizontal gravity="center_vertical">
                                <text text="车辆位置" textSize="15sp" textColor="#17202A" textStyle="bold" layout_weight="1" />
                                <text id="txtLocState" text="未读取" textSize="11sp" textColor="#8A8F99" />
                            </horizontal>
                            <text id="txtLocCoord" text="" textSize="17sp" textColor="#17202A" textStyle="bold" marginTop="8dp" visibility="gone" />
                            <text id="txtLocMeta" text="" textSize="11sp" textColor="#8A8F99" marginTop="4dp" w="*" visibility="gone" />
                            <frame id="carMapBox" w="*" h="200dp" marginTop="10dp" visibility="gone"></frame>
                            <text id="txtLocTip" text="" textSize="11sp" textColor="#A0A6B0" marginTop="8dp" w="*" visibility="gone" />
                        </vertical>
                    </card>

                    <card id="cardAc" w="*" cardCornerRadius="14dp" cardElevation="0dp" cardBackgroundColor="#FFFFFF" marginTop="12dp">
                        <vertical padding="14dp">
                            <horizontal gravity="center_vertical">
                                <img src="file:///sdcard/LynkCoAutoSignin/icons/ac_fan_on.png" w="22dp" h="22dp" />
                                <text text="空调调节" textSize="15sp" textColor="#17202A" textStyle="bold" layout_weight="1" marginLeft="6dp" />
                                <text id="txtAcState" text="未读取" textSize="12sp" textColor="#8A8F99" textStyle="bold" />
                            </horizontal>
                            <horizontal marginTop="14dp" gravity="center_vertical">
                                <card id="btnAcTempMinus" cardCornerRadius="21dp" cardElevation="0dp" cardBackgroundColor="#F0F2F5" w="42dp" h="42dp">
                                    <img src="file:///sdcard/LynkCoAutoSignin/icons/ac_minus.png" w="18dp" h="18dp" layout_gravity="center" />
                                </card>
                                <text id="txtAcTemp" text="24°C" textSize="30sp" textColor="#17202A" textStyle="bold" gravity="center" layout_weight="1" />
                                <card id="btnAcTempPlus" cardCornerRadius="21dp" cardElevation="0dp" cardBackgroundColor="#F0F2F5" w="42dp" h="42dp">
                                    <img src="file:///sdcard/LynkCoAutoSignin/icons/ac_plus.png" w="18dp" h="18dp" layout_gravity="center" />
                                </card>
                            </horizontal>
                            <horizontal marginTop="12dp">
                                <card id="btnAcToggle" w="0dp" layout_weight="1" cardCornerRadius="10dp" cardElevation="0dp" cardBackgroundColor="#E6F7F3" h="42dp">
                                    <horizontal gravity="center" w="*" h="*">
                                        <img id="imgAcToggle" src="file:///sdcard/LynkCoAutoSignin/icons/ac_fan_on.png" w="20dp" h="20dp" />
                                        <text id="txtAcToggle" text="开启空调" textSize="13sp" textColor="#0B8F7C" textStyle="bold" marginLeft="6dp" />
                                    </horizontal>
                                </card>
                                <card id="btnAirPurify" w="0dp" layout_weight="1" cardCornerRadius="10dp" cardElevation="0dp" cardBackgroundColor="#EAF3FE" h="42dp" marginLeft="8dp">
                                    <horizontal gravity="center" w="*" h="*">
                                        <img id="imgAirPurify" src="file:///sdcard/LynkCoAutoSignin/icons/ac_air.png" w="20dp" h="20dp" />
                                        <text id="txtAirPurify" text="车内通风" textSize="13sp" textColor="#2F80ED" textStyle="bold" marginLeft="6dp" />
                                    </horizontal>
                                </card>
                            </horizontal>

                            <horizontal marginTop="14dp" gravity="center_vertical">
                                <text text="急速调节" textSize="13sp" textColor="#17202A" textStyle="bold" layout_weight="1" />
                                <text text="组合温控 · 15 分钟" textSize="11sp" textColor="#A0A6B0" />
                            </horizontal>
                            <horizontal marginTop="8dp">
                                <card id="btnRapidCool" w="0dp" layout_weight="1" cardCornerRadius="10dp" cardElevation="0dp" cardBackgroundColor="#EAF3FE" h="42dp">
                                    <horizontal gravity="center" w="*" h="*">
                                        <img id="imgRapidCool" src="file:///sdcard/LynkCoAutoSignin/icons/ac_rapid_cool.png" w="20dp" h="20dp" />
                                        <text id="txtRapidCool" text="急速降温" textSize="13sp" textColor="#2F80ED" textStyle="bold" marginLeft="6dp" />
                                    </horizontal>
                                </card>
                                <card id="btnRapidHeat" w="0dp" layout_weight="1" cardCornerRadius="10dp" cardElevation="0dp" cardBackgroundColor="#FDEFE6" h="42dp" marginLeft="8dp">
                                    <horizontal gravity="center" w="*" h="*">
                                        <img id="imgRapidHeat" src="file:///sdcard/LynkCoAutoSignin/icons/ac_rapid_heat.png" w="20dp" h="20dp" />
                                        <text id="txtRapidHeat" text="急速升温" textSize="13sp" textColor="#E8641A" textStyle="bold" marginLeft="6dp" />
                                    </horizontal>
                                </card>
                            </horizontal>
                        </vertical>
                    </card>

                    <card id="cardComfort" w="*" cardCornerRadius="14dp" cardElevation="0dp" cardBackgroundColor="#FFFFFF" marginTop="12dp">
                        <vertical padding="14dp">
                            <horizontal gravity="center_vertical">
                                <text text="舒适加热 / 通风" textSize="15sp" textColor="#17202A" textStyle="bold" layout_weight="1" />
                                <text text="手动 · 接口直发" textSize="11sp" textColor="#8A8F99" />
                            </horizontal>
                            <horizontal marginTop="10dp" gravity="center_vertical">
                                <img id="imgHeatSeat" src="file:///sdcard/LynkCoAutoSignin/icons/heat_seat.png" w="20dp" h="20dp" />
                                <text id="txtHeatSeat" text="主驾座椅加热" textSize="12sp" textColor="#8A8F99" marginLeft="6dp" layout_weight="1" />
                                <text id="tagHeatSeat" text="已关闭" textSize="11sp" textColor="#A0A6B0" />
                            </horizontal>
                            <horizontal marginTop="4dp">
                                <text id="segS0" text="关" w="0dp" layout_weight="1" gravity="center" paddingTop="6dp" paddingBottom="6dp" textSize="12sp" textColor="#5D6470" bg="#F0F2F5" />
                                <text id="segS1" text="1档" w="0dp" layout_weight="1" gravity="center" paddingTop="6dp" paddingBottom="6dp" textSize="12sp" textColor="#5D6470" bg="#F0F2F5" marginLeft="4dp" />
                                <text id="segS2" text="2档" w="0dp" layout_weight="1" gravity="center" paddingTop="6dp" paddingBottom="6dp" textSize="12sp" textColor="#5D6470" bg="#F0F2F5" marginLeft="4dp" />
                                <text id="segS3" text="3档" w="0dp" layout_weight="1" gravity="center" paddingTop="6dp" paddingBottom="6dp" textSize="12sp" textColor="#5D6470" bg="#F0F2F5" marginLeft="4dp" />
                            </horizontal>
                            <horizontal marginTop="10dp" gravity="center_vertical">
                                <img id="imgHeatPass" src="file:///sdcard/LynkCoAutoSignin/icons/heat_seat.png" w="20dp" h="20dp" />
                                <text id="txtHeatPass" text="副驾座椅加热" textSize="12sp" textColor="#8A8F99" marginLeft="6dp" layout_weight="1" />
                                <text id="tagHeatPass" text="已关闭" textSize="11sp" textColor="#A0A6B0" />
                            </horizontal>
                            <horizontal marginTop="4dp">
                                <text id="segP0" text="关" w="0dp" layout_weight="1" gravity="center" paddingTop="6dp" paddingBottom="6dp" textSize="12sp" textColor="#5D6470" bg="#F0F2F5" />
                                <text id="segP1" text="1档" w="0dp" layout_weight="1" gravity="center" paddingTop="6dp" paddingBottom="6dp" textSize="12sp" textColor="#5D6470" bg="#F0F2F5" marginLeft="4dp" />
                                <text id="segP2" text="2档" w="0dp" layout_weight="1" gravity="center" paddingTop="6dp" paddingBottom="6dp" textSize="12sp" textColor="#5D6470" bg="#F0F2F5" marginLeft="4dp" />
                                <text id="segP3" text="3档" w="0dp" layout_weight="1" gravity="center" paddingTop="6dp" paddingBottom="6dp" textSize="12sp" textColor="#5D6470" bg="#F0F2F5" marginLeft="4dp" />
                            </horizontal>
                            <horizontal marginTop="10dp" gravity="center_vertical">
                                <img id="imgHeatWheel" src="file:///sdcard/LynkCoAutoSignin/icons/heat_wheel.png" w="20dp" h="20dp" />
                                <text id="txtHeatWheel" text="方向盘加热" textSize="12sp" textColor="#8A8F99" marginLeft="6dp" layout_weight="1" />
                                <text id="tagHeatWheel" text="已关闭" textSize="11sp" textColor="#A0A6B0" />
                            </horizontal>
                            <horizontal marginTop="4dp">
                                <text id="segW0" text="关" w="0dp" layout_weight="1" gravity="center" paddingTop="6dp" paddingBottom="6dp" textSize="12sp" textColor="#5D6470" bg="#F0F2F5" />
                                <text id="segW1" text="1档" w="0dp" layout_weight="1" gravity="center" paddingTop="6dp" paddingBottom="6dp" textSize="12sp" textColor="#5D6470" bg="#F0F2F5" marginLeft="4dp" />
                                <text id="segW2" text="2档" w="0dp" layout_weight="1" gravity="center" paddingTop="6dp" paddingBottom="6dp" textSize="12sp" textColor="#5D6470" bg="#F0F2F5" marginLeft="4dp" />
                                <text id="segW3" text="3档" w="0dp" layout_weight="1" gravity="center" paddingTop="6dp" paddingBottom="6dp" textSize="12sp" textColor="#5D6470" bg="#F0F2F5" marginLeft="4dp" />
                            </horizontal>
                            <horizontal marginTop="10dp" gravity="center_vertical">
                                <img id="imgVentSeat" src="file:///sdcard/LynkCoAutoSignin/icons/seat_vent.png" w="20dp" h="20dp" />
                                <text id="txtVentSeat" text="主驾座椅通风" textSize="12sp" textColor="#8A8F99" marginLeft="6dp" layout_weight="1" />
                                <text id="tagVentSeat" text="已关闭" textSize="11sp" textColor="#A0A6B0" />
                            </horizontal>
                            <horizontal marginTop="4dp">
                                <text id="segVS0" text="关" w="0dp" layout_weight="1" gravity="center" paddingTop="6dp" paddingBottom="6dp" textSize="12sp" textColor="#5D6470" bg="#F0F2F5" />
                                <text id="segVS1" text="1档" w="0dp" layout_weight="1" gravity="center" paddingTop="6dp" paddingBottom="6dp" textSize="12sp" textColor="#5D6470" bg="#F0F2F5" marginLeft="4dp" />
                                <text id="segVS2" text="2档" w="0dp" layout_weight="1" gravity="center" paddingTop="6dp" paddingBottom="6dp" textSize="12sp" textColor="#5D6470" bg="#F0F2F5" marginLeft="4dp" />
                                <text id="segVS3" text="3档" w="0dp" layout_weight="1" gravity="center" paddingTop="6dp" paddingBottom="6dp" textSize="12sp" textColor="#5D6470" bg="#F0F2F5" marginLeft="4dp" />
                            </horizontal>
                            <horizontal marginTop="10dp" gravity="center_vertical">
                                <img id="imgVentPass" src="file:///sdcard/LynkCoAutoSignin/icons/seat_vent.png" w="20dp" h="20dp" />
                                <text id="txtVentPass" text="副驾座椅通风" textSize="12sp" textColor="#8A8F99" marginLeft="6dp" layout_weight="1" />
                                <text id="tagVentPass" text="已关闭" textSize="11sp" textColor="#A0A6B0" />
                            </horizontal>
                            <horizontal marginTop="4dp">
                                <text id="segVP0" text="关" w="0dp" layout_weight="1" gravity="center" paddingTop="6dp" paddingBottom="6dp" textSize="12sp" textColor="#5D6470" bg="#F0F2F5" />
                                <text id="segVP1" text="1档" w="0dp" layout_weight="1" gravity="center" paddingTop="6dp" paddingBottom="6dp" textSize="12sp" textColor="#5D6470" bg="#F0F2F5" marginLeft="4dp" />
                                <text id="segVP2" text="2档" w="0dp" layout_weight="1" gravity="center" paddingTop="6dp" paddingBottom="6dp" textSize="12sp" textColor="#5D6470" bg="#F0F2F5" marginLeft="4dp" />
                                <text id="segVP3" text="3档" w="0dp" layout_weight="1" gravity="center" paddingTop="6dp" paddingBottom="6dp" textSize="12sp" textColor="#5D6470" bg="#F0F2F5" marginLeft="4dp" />
                            </horizontal>
                        </vertical>
                    </card>

                    <text text="车控经 USP 接口直发（不亮屏、不需要无障碍）；长按板块可上下调整顺序；遇车辆拒绝或安全验证会停下提示。" textSize="11sp" textColor="#A0A6B0" marginTop="12dp" marginBottom="10dp" w="*" />
                </vertical>
            </scroll>

            <scroll id="pagePlan" w="*" h="0dp" layout_weight="1" visibility="gone">
                <vertical padding="16dp">
                    <horizontal gravity="center_vertical">
                        <vertical layout_weight="1">
                            <text text="计划" textSize="22sp" textColor="#17202A" textStyle="bold" />
                            <text text="到点由常驻脚本 trigger.js（AutoJs6 后台循环）触发；打开本应用不会自动执行" textSize="11sp" textColor="#A0A6B0" marginTop="2dp" />
                        </vertical>
                        <text id="btnPlanSettings" text="体检" textSize="13sp" textColor="#1F6FEB" padding="8dp" />
                    </horizontal>

                    <horizontal gravity="center_vertical" marginTop="14dp" marginBottom="6dp">
                        <text text="空调预约" textSize="15sp" textColor="#17202A" textStyle="bold" layout_weight="1" />
                        <text id="txtPlanAcCount" text="0 / 3 条" textSize="11sp" textColor="#8A8F99" />
                    </horizontal>

                    <card id="schedCard0" w="*" cardCornerRadius="14dp" cardElevation="0dp" cardBackgroundColor="#FFFFFF" visibility="gone">
                        <vertical padding="14dp">
                            <horizontal gravity="center_vertical">
                                <text id="s0Time" text="07:45" textSize="24sp" textColor="#17202A" textStyle="bold" />
                                <vertical layout_weight="1" marginLeft="12dp">
                                    <text id="s0Temp" text="24°C" textSize="13sp" textColor="#17202A" textStyle="bold" />
                                    <text id="s0Meta" text="" textSize="11sp" textColor="#8A8F99" marginTop="2dp" />
                                </vertical>
                                <text id="s0Toggle" text="已启用" textSize="12sp" textColor="#E8641A" padding="6dp" />
                            </horizontal>
                            <horizontal marginTop="8dp">
                                <text id="s0d1" text="一" w="0dp" layout_weight="1" gravity="center" paddingTop="4dp" paddingBottom="4dp" textSize="12sp" textColor="#5D6470" bg="#F0F2F5" />
                                <text id="s0d2" text="二" w="0dp" layout_weight="1" gravity="center" paddingTop="4dp" paddingBottom="4dp" textSize="12sp" textColor="#5D6470" bg="#F0F2F5" marginLeft="3dp" />
                                <text id="s0d3" text="三" w="0dp" layout_weight="1" gravity="center" paddingTop="4dp" paddingBottom="4dp" textSize="12sp" textColor="#5D6470" bg="#F0F2F5" marginLeft="3dp" />
                                <text id="s0d4" text="四" w="0dp" layout_weight="1" gravity="center" paddingTop="4dp" paddingBottom="4dp" textSize="12sp" textColor="#5D6470" bg="#F0F2F5" marginLeft="3dp" />
                                <text id="s0d5" text="五" w="0dp" layout_weight="1" gravity="center" paddingTop="4dp" paddingBottom="4dp" textSize="12sp" textColor="#5D6470" bg="#F0F2F5" marginLeft="3dp" />
                                <text id="s0d6" text="六" w="0dp" layout_weight="1" gravity="center" paddingTop="4dp" paddingBottom="4dp" textSize="12sp" textColor="#5D6470" bg="#F0F2F5" marginLeft="3dp" />
                                <text id="s0d7" text="日" w="0dp" layout_weight="1" gravity="center" paddingTop="4dp" paddingBottom="4dp" textSize="12sp" textColor="#5D6470" bg="#F0F2F5" marginLeft="3dp" />
                            </horizontal>
                            <horizontal marginTop="6dp" gravity="right">
                                <text id="s0Edit" text="编辑" textSize="12sp" textColor="#1F6FEB" padding="6dp" />
                            </horizontal>
                        </vertical>
                    </card>

                    <card id="schedCard1" w="*" cardCornerRadius="14dp" cardElevation="0dp" cardBackgroundColor="#FFFFFF" marginTop="10dp" visibility="gone">
                        <vertical padding="14dp">
                            <horizontal gravity="center_vertical">
                                <text id="s1Time" text="09:00" textSize="24sp" textColor="#17202A" textStyle="bold" />
                                <vertical layout_weight="1" marginLeft="12dp">
                                    <text id="s1Temp" text="23°C" textSize="13sp" textColor="#17202A" textStyle="bold" />
                                    <text id="s1Meta" text="" textSize="11sp" textColor="#8A8F99" marginTop="2dp" />
                                </vertical>
                                <text id="s1Toggle" text="已启用" textSize="12sp" textColor="#E8641A" padding="6dp" />
                            </horizontal>
                            <horizontal marginTop="8dp">
                                <text id="s1d1" text="一" w="0dp" layout_weight="1" gravity="center" paddingTop="4dp" paddingBottom="4dp" textSize="12sp" textColor="#5D6470" bg="#F0F2F5" />
                                <text id="s1d2" text="二" w="0dp" layout_weight="1" gravity="center" paddingTop="4dp" paddingBottom="4dp" textSize="12sp" textColor="#5D6470" bg="#F0F2F5" marginLeft="3dp" />
                                <text id="s1d3" text="三" w="0dp" layout_weight="1" gravity="center" paddingTop="4dp" paddingBottom="4dp" textSize="12sp" textColor="#5D6470" bg="#F0F2F5" marginLeft="3dp" />
                                <text id="s1d4" text="四" w="0dp" layout_weight="1" gravity="center" paddingTop="4dp" paddingBottom="4dp" textSize="12sp" textColor="#5D6470" bg="#F0F2F5" marginLeft="3dp" />
                                <text id="s1d5" text="五" w="0dp" layout_weight="1" gravity="center" paddingTop="4dp" paddingBottom="4dp" textSize="12sp" textColor="#5D6470" bg="#F0F2F5" marginLeft="3dp" />
                                <text id="s1d6" text="六" w="0dp" layout_weight="1" gravity="center" paddingTop="4dp" paddingBottom="4dp" textSize="12sp" textColor="#5D6470" bg="#F0F2F5" marginLeft="3dp" />
                                <text id="s1d7" text="日" w="0dp" layout_weight="1" gravity="center" paddingTop="4dp" paddingBottom="4dp" textSize="12sp" textColor="#5D6470" bg="#F0F2F5" marginLeft="3dp" />
                            </horizontal>
                            <horizontal marginTop="6dp" gravity="right">
                                <text id="s1Edit" text="编辑" textSize="12sp" textColor="#1F6FEB" padding="6dp" />
                            </horizontal>
                        </vertical>
                    </card>

                    <card id="schedCard2" w="*" cardCornerRadius="14dp" cardElevation="0dp" cardBackgroundColor="#FFFFFF" marginTop="10dp" visibility="gone">
                        <vertical padding="14dp">
                            <horizontal gravity="center_vertical">
                                <text id="s2Time" text="20:00" textSize="24sp" textColor="#17202A" textStyle="bold" />
                                <vertical layout_weight="1" marginLeft="12dp">
                                    <text id="s2Temp" text="24°C" textSize="13sp" textColor="#17202A" textStyle="bold" />
                                    <text id="s2Meta" text="" textSize="11sp" textColor="#8A8F99" marginTop="2dp" />
                                </vertical>
                                <text id="s2Toggle" text="已启用" textSize="12sp" textColor="#E8641A" padding="6dp" />
                            </horizontal>
                            <horizontal marginTop="8dp">
                                <text id="s2d1" text="一" w="0dp" layout_weight="1" gravity="center" paddingTop="4dp" paddingBottom="4dp" textSize="12sp" textColor="#5D6470" bg="#F0F2F5" />
                                <text id="s2d2" text="二" w="0dp" layout_weight="1" gravity="center" paddingTop="4dp" paddingBottom="4dp" textSize="12sp" textColor="#5D6470" bg="#F0F2F5" marginLeft="3dp" />
                                <text id="s2d3" text="三" w="0dp" layout_weight="1" gravity="center" paddingTop="4dp" paddingBottom="4dp" textSize="12sp" textColor="#5D6470" bg="#F0F2F5" marginLeft="3dp" />
                                <text id="s2d4" text="四" w="0dp" layout_weight="1" gravity="center" paddingTop="4dp" paddingBottom="4dp" textSize="12sp" textColor="#5D6470" bg="#F0F2F5" marginLeft="3dp" />
                                <text id="s2d5" text="五" w="0dp" layout_weight="1" gravity="center" paddingTop="4dp" paddingBottom="4dp" textSize="12sp" textColor="#5D6470" bg="#F0F2F5" marginLeft="3dp" />
                                <text id="s2d6" text="六" w="0dp" layout_weight="1" gravity="center" paddingTop="4dp" paddingBottom="4dp" textSize="12sp" textColor="#5D6470" bg="#F0F2F5" marginLeft="3dp" />
                                <text id="s2d7" text="日" w="0dp" layout_weight="1" gravity="center" paddingTop="4dp" paddingBottom="4dp" textSize="12sp" textColor="#5D6470" bg="#F0F2F5" marginLeft="3dp" />
                            </horizontal>
                            <horizontal marginTop="6dp" gravity="right">
                                <text id="s2Edit" text="编辑" textSize="12sp" textColor="#1F6FEB" padding="6dp" />
                            </horizontal>
                        </vertical>
                    </card>

                    <button id="btnAddSched" text="＋ 新增预约" w="*" h="40dp" textSize="13sp" marginTop="10dp" />

                    <horizontal gravity="center_vertical" marginTop="14dp" marginBottom="6dp">
                        <text text="每日固定" textSize="15sp" textColor="#17202A" textStyle="bold" layout_weight="1" />
                        <text text="由后台定时触发" textSize="11sp" textColor="#8A8F99" />
                    </horizontal>
                    <card w="*" cardCornerRadius="14dp" cardElevation="0dp" cardBackgroundColor="#FFFFFF">
                        <vertical padding="14dp">
                            <text id="txtPlanSignin" text="" textSize="12sp" textColor="#17202A" />
                            <text id="txtPlanShare" text="" textSize="12sp" textColor="#17202A" marginTop="6dp" />
                            <text text="打开本应用不会执行它们；由常驻脚本 trigger.js 每 15 秒轮询、到点才执行。" textSize="11sp" textColor="#A0A6B0" marginTop="6dp" w="*" />
                        </vertical>
                    </card>

                    <text text="无感运行检查" textSize="13sp" textColor="#8A8F99" marginTop="16dp" marginBottom="6dp" />
                    <card w="*" cardCornerRadius="14dp" cardElevation="0dp" cardBackgroundColor="#FFFFFF">
                        <vertical padding="14dp">
                            <horizontal gravity="center_vertical" marginBottom="6dp">
                                <text text="无障碍服务" textSize="13sp" textColor="#17202A" layout_weight="1" />
                                <text id="txtChkA11y" text="检测中" textSize="12sp" textColor="#8A8F99" />
                                <text id="btnChkA11y" text="去开启" textSize="12sp" textColor="#1F6FEB" paddingLeft="8dp" paddingTop="4dp" paddingBottom="4dp" paddingRight="4dp" />
                            </horizontal>
                            <horizontal gravity="center_vertical" marginBottom="6dp">
                                <text text="悬浮窗权限" textSize="13sp" textColor="#17202A" layout_weight="1" />
                                <text id="txtChkFloat" text="检测中" textSize="12sp" textColor="#8A8F99" />
                                <text id="btnChkFloat" text="去授权" textSize="12sp" textColor="#1F6FEB" paddingLeft="8dp" paddingTop="4dp" paddingBottom="4dp" paddingRight="4dp" />
                            </horizontal>
                            <horizontal gravity="center_vertical" marginBottom="6dp">
                                <text text="后台定时（常驻脚本 trigger.js）" textSize="13sp" textColor="#17202A" layout_weight="1" />
                                <text id="txtChkTick" text="检测中" textSize="12sp" textColor="#8A8F99" />
                            </horizontal>
                            <horizontal gravity="center_vertical" marginBottom="4dp">
                                <vertical layout_weight="1">
                                    <text text="后台与电池" textSize="13sp" textColor="#17202A" />
                                    <text text="无法自动检测：请在系统设置里开自启动、允许后台运行、电池不优化" textSize="11sp" textColor="#8A8F99" w="*" />
                                </vertical>
                                <text id="btnChkBg" text="应用设置" textSize="12sp" textColor="#1F6FEB" paddingLeft="8dp" paddingTop="4dp" paddingBottom="4dp" paddingRight="4dp" />
                            </horizontal>
                            <text text="锁屏提醒：签到 / 分享 / 车控 / 读取车况都走接口层，不亮屏也能跑；仅接口不可用回退界面辅助时才需无障碍 + 解锁。" textSize="11sp" textColor="#8A8F99" marginTop="4dp" w="*" />
                            <text text="接口层状态见「签到」页：已配置凭据时签到 / 分享接口直调，车况 / 车控走 USP 接口直发（不亮屏、不依赖无障碍）。" textSize="11sp" textColor="#8A8F99" marginTop="4dp" w="*" />
                        </vertical>
                    </card>
                    <text text="风险提示：自动签到与分享属于非官方自动化，存在平台规则与风控风险；仅限本人手机与本人账号自用。" textSize="11sp" textColor="#A0A6B0" marginTop="12dp" w="*" />
                    <text text="" marginBottom="10dp" />
                </vertical>
            </scroll>

            <scroll id="pageTrip" w="*" h="0dp" layout_weight="1" visibility="gone">
                <vertical padding="16dp">
                    <horizontal gravity="center_vertical">
                        <vertical layout_weight="1">
                            <text text="行车" textSize="22sp" textColor="#17202A" textStyle="bold" />
                            <text text="领克08 · 行车日志（只读）" textSize="12sp" textColor="#8A8F99" marginTop="2dp" />
                        </vertical>
                        <horizontal id="btnTripRefresh" gravity="center_vertical" padding="8dp">
                            <img src="file:///sdcard/LynkCoAutoSignin/icons/refresh.png" w="16dp" h="16dp" />
                            <text id="txtTripRefresh" text="读取" textSize="13sp" textColor="#1F6FEB" marginLeft="3dp" />
                        </horizontal>
                    </horizontal>
                    <text id="txtTripSummary" text="" textSize="12sp" textColor="#5D6470" marginTop="10dp" w="*" />
                    <vertical id="tripListBox" w="*"></vertical>
                    <text id="txtTripEmpty" text="点右上角「读取」加载最近 30 天行程（只读，不会操作车辆）" textSize="12sp" textColor="#A0A6B0" marginTop="20dp" gravity="center" w="*" />
                    <text id="btnTripMore" text="加载更多" textSize="13sp" textColor="#1F6FEB" gravity="center" padding="12dp" marginTop="4dp" visibility="gone" />
                    <text text="行程数据来自领克 USP 行车日志接口（只读）；只缓存在本机。" textSize="11sp" textColor="#A0A6B0" marginTop="10dp" w="*" />
                    <text text="" marginBottom="10dp" />
                </vertical>
            </scroll>

            <horizontal w="*" bg="#FFFFFF" paddingTop="4dp" paddingBottom="4dp">
                <vertical id="tabBtnCar" w="0dp" layout_weight="1" gravity="center" paddingTop="4dp" paddingBottom="4dp">
                    <text id="tabTxtCar" w="*" gravity="center" text="车控" textSize="11sp" textColor="#8A8F99" />
                    <text id="tabDotCar" w="*" gravity="center" text="" textSize="12sp" textColor="#E8641A" marginTop="1dp" />
                </vertical>
                <vertical id="tabBtnTrip" w="0dp" layout_weight="1" gravity="center" paddingTop="4dp" paddingBottom="4dp">
                    <text id="tabTxtTrip" w="*" gravity="center" text="行车" textSize="11sp" textColor="#8A8F99" />
                    <text id="tabDotTrip" w="*" gravity="center" text="" textSize="12sp" textColor="#E8641A" marginTop="1dp" />
                </vertical>
                <vertical id="tabBtnPlan" w="0dp" layout_weight="1" gravity="center" paddingTop="4dp" paddingBottom="4dp">
                    <text id="tabTxtPlan" w="*" gravity="center" text="计划" textSize="11sp" textColor="#8A8F99" />
                    <text id="tabDotPlan" w="*" gravity="center" text="" textSize="12sp" textColor="#E8641A" marginTop="1dp" />
                </vertical>
                <vertical id="tabBtnToday" w="0dp" layout_weight="1" gravity="center" paddingTop="4dp" paddingBottom="4dp">
                    <text id="tabTxtToday" w="*" gravity="center" text="签到" textSize="11sp" textColor="#E8641A" />
                    <text id="tabDotToday" w="*" gravity="center" text="•" textSize="12sp" textColor="#E8641A" marginTop="1dp" />
                </vertical>
            </horizontal>
        </vertical>

        <scroll id="pageSettings" w="*" h="*" visibility="gone" bg="#F4F5F7">
            <vertical padding="16dp">
                <horizontal gravity="center_vertical">
                    <text id="btnSetBack" text="返回" textSize="14sp" textColor="#1F6FEB" padding="8dp" />
                    <text text="设置" textSize="20sp" textColor="#17202A" textStyle="bold" marginLeft="6dp" />
                </horizontal>

                <card w="*" cardCornerRadius="14dp" cardElevation="0dp" cardBackgroundColor="#FFFFFF" marginTop="10dp">
                    <vertical padding="14dp">
                        <horizontal gravity="center_vertical">
                            <text text="账号登录" textSize="15sp" textColor="#17202A" textStyle="bold" layout_weight="1" />
                            <text id="txtLoginState" text="未登录" textSize="12sp" textColor="#8A8F99" />
                        </horizontal>
                        <text id="txtLoginInfo" text="输入领克 APP 手机号 → 获取验证码 → 完成滑块 → 填短信验证码登录；登录后签到 / 分享 / 积分走接口直调（不亮屏）。" textSize="11sp" textColor="#8A8F99" marginTop="4dp" w="*" />
                        <horizontal gravity="center_vertical" marginTop="10dp">
                            <text text="手机号" textSize="13sp" textColor="#17202A" w="56dp" />
                            <input id="inpLoginMobile" text="" hint="领克 APP 注册手机号" inputType="phone" textSize="14sp" textColor="#17202A" layout_weight="1" />
                        </horizontal>
                        <horizontal gravity="center_vertical" marginTop="6dp">
                            <text text="验证码" textSize="13sp" textColor="#17202A" w="56dp" />
                            <input id="inpLoginCode" text="" hint="短信验证码" inputType="number" textSize="14sp" textColor="#17202A" layout_weight="1" />
                            <card id="btnLoginSend" cardCornerRadius="8dp" cardElevation="0dp" cardBackgroundColor="#EAF3FE" marginLeft="8dp">
                                <text id="txtLoginSend" text="获取验证码" textSize="12sp" textColor="#1F6FEB" paddingLeft="10dp" paddingRight="10dp" paddingTop="8dp" paddingBottom="8dp" textStyle="bold" />
                            </card>
                        </horizontal>
                        <text id="txtLoginMsg" text="" textSize="11sp" textColor="#5D6470" marginTop="6dp" w="*" />
                        <button id="btnLoginSubmit" text="登录" w="*" h="42dp" textSize="14sp" marginTop="10dp" />
                        <horizontal gravity="center_vertical" marginTop="10dp">
                            <text text="车辆" textSize="13sp" textColor="#17202A" w="70dp" />
                            <text id="txtLoginVinInfo" text="登录后自动获取账号绑定车辆" textSize="12sp" textColor="#5D6470" layout_weight="1" />
                            <text id="btnLoginFetchVin" text="重新获取" textSize="12sp" textColor="#1F6FEB" padding="6dp" />
                        </horizontal>
                        <horizontal marginTop="4dp" gravity="center_vertical">
                            <text id="btnLoginLogout" text="退出登录" textSize="12sp" textColor="#D64545" padding="6dp" visibility="gone" />
                        </horizontal>
                        <text text="应用级密钥已随应用内置；你的登录凭证（token / refreshToken / deviceId）只存本机。同一账号单会话：在这里登录会把手机领克 APP 顶下线，之后自动续期不会顶号。" textSize="11sp" textColor="#A0A6B0" marginTop="4dp" w="*" />
                    </vertical>
                </card>

                <card w="*" cardCornerRadius="14dp" cardElevation="0dp" cardBackgroundColor="#FFFFFF" marginTop="10dp">
                    <vertical padding="14dp">
                        <text text="每日固定（由常驻脚本到点触发，打开本应用不会执行）" textSize="15sp" textColor="#17202A" textStyle="bold" />
                        <text text="每日签到" textSize="13sp" textColor="#17202A" marginTop="10dp" />
                        <horizontal gravity="center_vertical" marginTop="4dp">
                            <text text="时间" textSize="13sp" textColor="#17202A" w="44dp" />
                            <input id="inpSetSigninTime" text="08:30" hint="HH:mm" inputType="text" textSize="14sp" textColor="#17202A" layout_weight="1" />
                            <checkbox id="chkSetSigninWeekdays" text="仅工作日" textSize="12sp" textColor="#17202A" />
                        </horizontal>
                        <horizontal gravity="center_vertical" marginTop="2dp">
                            <text text="随机" textSize="13sp" textColor="#17202A" w="44dp" />
                            <text text="0~" textSize="12sp" textColor="#8A8F99" />
                            <input id="inpSetSigninJitter" text="30" hint="分钟" inputType="number" textSize="14sp" textColor="#17202A" w="56dp" />
                            <text text="分内随机 · 预计参考 +" textSize="11sp" textColor="#8A8F99" layout_weight="1" />
                            <input id="inpSetSigninPts" text="2" inputType="number" textSize="14sp" textColor="#17202A" w="48dp" gravity="center" />
                            <text text="分" textSize="11sp" textColor="#8A8F99" />
                        </horizontal>
                        <text text="分享文章" textSize="13sp" textColor="#17202A" marginTop="10dp" />
                        <horizontal gravity="center_vertical" marginTop="4dp">
                            <text text="时间" textSize="13sp" textColor="#17202A" w="44dp" />
                            <input id="inpSetShareTime" text="12:00" hint="HH:mm" inputType="text" textSize="14sp" textColor="#17202A" layout_weight="1" />
                        </horizontal>
                        <horizontal gravity="center_vertical" marginTop="2dp">
                            <text text="随机" textSize="13sp" textColor="#17202A" w="44dp" />
                            <text text="0~" textSize="12sp" textColor="#8A8F99" />
                            <input id="inpSetShareJitter" text="60" hint="分钟" inputType="number" textSize="14sp" textColor="#17202A" w="56dp" />
                            <text text="分内随机 · 预计参考 +" textSize="11sp" textColor="#8A8F99" layout_weight="1" />
                            <input id="inpSetSharePts" text="5" inputType="number" textSize="14sp" textColor="#17202A" w="48dp" gravity="center" />
                            <text text="分" textSize="11sp" textColor="#8A8F99" />
                        </horizontal>
                        <text text="分享渠道（不自动发微信好友）" textSize="11sp" textColor="#8A8F99" marginTop="4dp" />
                        <horizontal marginTop="2dp">
                            <checkbox id="chkShareLink" text="复制链接（推荐）" textSize="12sp" textColor="#17202A" />
                            <checkbox id="chkSharePoster" text="保存海报" textSize="12sp" textColor="#17202A" marginLeft="12dp" />
                        </horizontal>
                        <text text="随机：每天在「基准时间 ~ 基准+随机分钟」内取一个固定时刻（当天不变、次日重算），时段更自然，降低规律性检测风险；填 0 表示不随机。" textSize="11sp" textColor="#8A8F99" marginTop="6dp" w="*" />
                        <text text="积分入账：签到 / 分享完成后会经接口查询真实积分的前后变化，直接更新「我的积分」（不再按固定值记账）；这里的 +2 / +5 仅作签到前的预计参考展示。" textSize="11sp" textColor="#8A8F99" marginTop="4dp" w="*" />
                        <text text="空调预约请在「计划」里编辑（最多 3 条，周一至周日自由选）。" textSize="11sp" textColor="#8A8F99" marginTop="4dp" w="*" />
                    </vertical>
                </card>

                <card w="*" cardCornerRadius="14dp" cardElevation="0dp" cardBackgroundColor="#FFFFFF" marginTop="12dp">
                    <vertical padding="14dp">
                        <text text="体验" textSize="15sp" textColor="#17202A" textStyle="bold" />
                        <checkbox id="chkSetBack" text="完成后回到原来的 App" textSize="13sp" textColor="#17202A" marginTop="4dp" />
                        <checkbox id="chkSetCapsule" text="显示悬浮进度胶囊（需悬浮窗权限）" textSize="13sp" textColor="#17202A" marginTop="2dp" />
                    </vertical>
                </card>

                <card w="*" cardCornerRadius="14dp" cardElevation="0dp" cardBackgroundColor="#FFFFFF" marginTop="12dp">
                    <vertical padding="14dp">
                        <text text="地图（车辆位置 / 行车轨迹）" textSize="15sp" textColor="#17202A" textStyle="bold" />
                        <text text="选填：填腾讯位置服务或高德开放平台的 Web 端 Key 后，车控页「车辆位置」和「行车 → 行程详情」会直接显示内嵌地图与轨迹线；不填也可以点按钮跳转到手机里的地图 App 查看。" textSize="11sp" textColor="#8A8F99" marginTop="6dp" w="*" />
                        <horizontal marginTop="8dp">
                            <text id="segMapNone" text="不填" w="0dp" layout_weight="1" gravity="center" paddingTop="7dp" paddingBottom="7dp" textSize="12sp" textColor="#5D6470" bg="#F0F2F5" />
                            <text id="segMapTencent" text="腾讯地图" w="0dp" layout_weight="1" gravity="center" paddingTop="7dp" paddingBottom="7dp" textSize="12sp" textColor="#5D6470" bg="#F0F2F5" marginLeft="4dp" />
                            <text id="segMapAmap" text="高德地图" w="0dp" layout_weight="1" gravity="center" paddingTop="7dp" paddingBottom="7dp" textSize="12sp" textColor="#5D6470" bg="#F0F2F5" marginLeft="4dp" />
                        </horizontal>
                        <text text="地图 Key（JS API Key）" textSize="12sp" textColor="#17202A" marginTop="10dp" />
                        <input id="inpMapKey" text="" hint="粘贴你自己的 Key（留空则仅跳转地图 App）" inputType="text" textSize="13sp" textColor="#17202A" w="*" />
                        <text text="地图样式 ID（选填，不是样式名称）" textSize="12sp" textColor="#17202A" marginTop="6dp" />
                        <input id="inpMapStyle" text="" hint="腾讯：style1 / DARK；高德：amap://styles/xxx" inputType="text" textSize="13sp" textColor="#17202A" w="*" />
                        <text text="腾讯个性化样式：在 lbs.qq.com 控制台「个性化地图」里编辑并发布样式后，还要到「样式应用/样式绑定」把样式绑定到当前这个 Key，再把样式编号填到这里（如 1 或 style1）；直接填样式名称、或没绑定 Key 都会静默回落成默认地图。不填自定义样式时也可直接填内置主题：DARK（深色）/ LIGHT（极简浅色）/ GAME。高德：填 amap://styles/样式ID（或样式 ID）。" textSize="11sp" textColor="#A0A6B0" marginTop="4dp" w="*" />
                        <text text="高德安全密钥 securityJsCode（选腾讯地图不用填；高德 Web端(JS API) 2.0 需与 Key 一起填）" textSize="12sp" textColor="#17202A" marginTop="6dp" w="*" />
                        <input id="inpMapSecret" text="" hint="高德安全密钥（选填）" inputType="text" textSize="13sp" textColor="#17202A" w="*" />
                        <text text="申请：腾讯位置服务 lbs.qq.com → 控制台 → 应用管理 → 新建应用/Key（启用 Web端 JavaScript API）；高德 lbs.amap.com → 控制台 → 应用管理 → 创建新应用 → 添加 Key（服务平台选「Web端(JS API)」，同页会显示安全密钥）。Key 只存本机 settings.json，仅在加载地图时由本机发出，不写日志。" textSize="11sp" textColor="#A0A6B0" marginTop="6dp" w="*" />
                    </vertical>
                </card>

                <card w="*" cardCornerRadius="14dp" cardElevation="0dp" cardBackgroundColor="#FFFFFF" marginTop="12dp">
                    <vertical padding="14dp">
                        <text text="车控与安全" textSize="15sp" textColor="#17202A" textStyle="bold" />
                        <text text="· 解锁车门、打开车窗等降低安全的操作不在本应用提供自动执行，也不会进入定时任务。" textSize="12sp" textColor="#5D6470" marginTop="6dp" w="*" />
                        <text text="· 不保存、不输入控车密码，不绕过指纹或面容验证；遇到验证立即停下等你。" textSize="12sp" textColor="#5D6470" marginTop="4dp" w="*" />
                        <text text="· 开空调、座椅加热、方向盘加热均需二次确认：只在车辆停放、通风处使用，地下车库等封闭空间不要远程启动引擎。" textSize="12sp" textColor="#5D6470" marginTop="4dp" w="*" />
                    </vertical>
                </card>

                <card w="*" cardCornerRadius="14dp" cardElevation="0dp" cardBackgroundColor="#FFFFFF" marginTop="12dp">
                    <vertical padding="14dp">
                        <horizontal gravity="center_vertical">
                            <text text="接口凭据（无感签到 / 分享）" textSize="15sp" textColor="#17202A" textStyle="bold" layout_weight="1" />
                            <text id="txtApiSetState" text="检查中" textSize="12sp" textColor="#8A8F99" />
                        </horizontal>
                        <text id="txtApiSetToken" text="" textSize="12sp" textColor="#5D6470" marginTop="8dp" w="*" />
                        <text id="txtApiSetRefresh" text="" textSize="12sp" textColor="#5D6470" marginTop="2dp" w="*" />
                        <text id="txtApiSetNote" text="" textSize="11sp" textColor="#A0A6B0" marginTop="6dp" w="*" />
                    </vertical>
                </card>

                <card w="*" cardCornerRadius="14dp" cardElevation="0dp" cardBackgroundColor="#FFFFFF" marginTop="12dp">
                    <vertical padding="14dp">
                        <text text="数据与隐私" textSize="15sp" textColor="#17202A" textStyle="bold" />
                        <text id="txtSetDataDir" text="" textSize="11sp" textColor="#8A8F99" marginTop="6dp" w="*" />
                        <text text="· 任务状态、设置、日志在本机；接口登录凭证（token / refreshToken / deviceId）只存在本机数据目录的 api_creds.json，不保存账号密码与控车密码。" textSize="12sp" textColor="#5D6470" marginTop="4dp" w="*" />
                        <text text="· 签到 / 分享 / 积分：接口直调（与领克 APP 同源的网关签名，不亮屏、不点界面）；车控 / 读取车况：USP 接口直发（不亮屏、不依赖无障碍）。证书/密钥（api_creds.json、usp_keys.json）只存本机，接口不可用时才回退无障碍模拟点击。" textSize="12sp" textColor="#5D6470" marginTop="4dp" w="*" />
                        <text text="· 日志导出时自动打码坐标、deviceId、token、手机号；api_creds.json 请不要发给别人或上传公开仓库。" textSize="12sp" textColor="#5D6470" marginTop="4dp" w="*" />
                    </vertical>
                </card>

                <card w="*" cardCornerRadius="14dp" cardElevation="0dp" cardBackgroundColor="#FFFFFF" marginTop="12dp">
                    <vertical padding="14dp">
                        <horizontal gravity="center_vertical">
                            <text text="执行记录" textSize="15sp" textColor="#17202A" textStyle="bold" layout_weight="1" />
                            <text id="btnExportLog" text="导出" textSize="12sp" textColor="#1F6FEB" padding="6dp" />
                            <text id="btnClearLog" text="清空" textSize="12sp" textColor="#8A8F99" padding="6dp" />
                        </horizontal>
                        <text id="txtLog" text="暂无记录" textSize="12sp" textColor="#5D6470" marginTop="8dp" w="*" />
                        <text text="日志自动打码：坐标、deviceId、token、手机号" textSize="11sp" textColor="#A0A6B0" marginTop="8dp" w="*" />
                    </vertical>
                </card>

                <card w="*" cardCornerRadius="14dp" cardElevation="0dp" cardBackgroundColor="#FFFFFF" marginTop="12dp">
                    <vertical padding="14dp">
                        <text text="关于与风险" textSize="15sp" textColor="#17202A" textStyle="bold" />
                        <text id="txtVersion" text="领克助手 v2.0.0 · 无障碍层" textSize="12sp" textColor="#5D6470" marginTop="6dp" />
                        <text text="自动签到、自动分享属于非官方自动化，可能违反领克 APP 用户协议并有风控、积分不计或回滚的风险；分享是否到账以领克 APP 任务页与积分明细为准。仅限本人手机、本人账号自用，不分发、不上架。" textSize="12sp" textColor="#5D6470" marginTop="4dp" w="*" />
                    </vertical>
                </card>

                <button id="btnSetSave" text="保存设置" w="*" h="44dp" textSize="15sp" marginTop="14dp" />
                <text text="" marginBottom="10dp" />
            </vertical>
        </scroll>

        <scroll id="pageEdit" w="*" h="*" visibility="gone" bg="#F4F5F7">
            <vertical padding="16dp">
                <horizontal gravity="center_vertical">
                    <text id="btnEdBack" text="‹ 返回" textSize="14sp" textColor="#1F6FEB" padding="8dp" />
                    <text id="txtEdTitle" text="编辑预约" textSize="18sp" textColor="#17202A" textStyle="bold" marginLeft="6dp" layout_weight="1" />
                    <text id="btnEdSave" text="保存" textSize="14sp" textColor="#1F6FEB" textStyle="bold" padding="8dp" />
                </horizontal>

                <card w="*" cardCornerRadius="14dp" cardElevation="0dp" cardBackgroundColor="#FFFFFF" marginTop="10dp">
                    <vertical padding="14dp" gravity="center">
                        <text text="时间（点加减调整）" textSize="11sp" textColor="#8A8F99" />
                        <horizontal gravity="center_vertical" marginTop="8dp">
                            <text id="edHourMinus" text="−" textSize="24sp" textColor="#17202A" padding="8dp" />
                            <text id="edHour" text="07" textSize="34sp" textColor="#17202A" textStyle="bold" paddingLeft="4dp" paddingRight="4dp" />
                            <text id="edHourPlus" text="＋" textSize="24sp" textColor="#17202A" padding="8dp" />
                            <text text=":" textSize="30sp" textColor="#17202A" textStyle="bold" />
                            <text id="edMinMinus" text="−" textSize="24sp" textColor="#17202A" padding="8dp" />
                            <text id="edMin" text="45" textSize="34sp" textColor="#17202A" textStyle="bold" paddingLeft="4dp" paddingRight="4dp" />
                            <text id="edMinPlus" text="＋" textSize="24sp" textColor="#17202A" padding="8dp" />
                        </horizontal>
                        <text text="小时 ±1，分钟 ±5" textSize="11sp" textColor="#A0A6B0" />
                    </vertical>
                </card>

                <card w="*" cardCornerRadius="14dp" cardElevation="0dp" cardBackgroundColor="#FFFFFF" marginTop="12dp">
                    <vertical padding="14dp">
                        <horizontal gravity="center_vertical">
                            <text text="温度" textSize="15sp" textColor="#17202A" textStyle="bold" layout_weight="1" />
                            <text text="16 – 30°C" textSize="11sp" textColor="#8A8F99" />
                        </horizontal>
                        <horizontal gravity="center_vertical" marginTop="10dp">
                            <text id="edTempMinus" text="−" textSize="22sp" textColor="#17202A" paddingLeft="16dp" paddingRight="16dp" paddingTop="6dp" paddingBottom="6dp" bg="#F0F2F5" />
                            <text id="edTemp" text="24°C" textSize="28sp" textColor="#17202A" textStyle="bold" layout_weight="1" gravity="center" />
                            <text id="edTempPlus" text="＋" textSize="22sp" textColor="#17202A" paddingLeft="16dp" paddingRight="16dp" paddingTop="6dp" paddingBottom="6dp" bg="#F0F2F5" />
                        </horizontal>
                    </vertical>
                </card>

                <card w="*" cardCornerRadius="14dp" cardElevation="0dp" cardBackgroundColor="#FFFFFF" marginTop="12dp">
                    <vertical padding="14dp">
                        <horizontal gravity="center_vertical">
                            <text text="重复" textSize="15sp" textColor="#17202A" textStyle="bold" layout_weight="1" />
                            <text id="edQuickWork" text="工作日" textSize="12sp" textColor="#1F6FEB" padding="6dp" />
                            <text id="edQuickWeekend" text="周末" textSize="12sp" textColor="#1F6FEB" padding="6dp" />
                            <text id="edQuickAll" text="每天" textSize="12sp" textColor="#1F6FEB" padding="6dp" />
                        </horizontal>
                        <horizontal marginTop="8dp">
                            <text id="edD0" text="一" w="0dp" layout_weight="1" gravity="center" paddingTop="7dp" paddingBottom="7dp" textSize="13sp" textColor="#5D6470" bg="#F0F2F5" />
                            <text id="edD1" text="二" w="0dp" layout_weight="1" gravity="center" paddingTop="7dp" paddingBottom="7dp" textSize="13sp" textColor="#5D6470" bg="#F0F2F5" marginLeft="4dp" />
                            <text id="edD2" text="三" w="0dp" layout_weight="1" gravity="center" paddingTop="7dp" paddingBottom="7dp" textSize="13sp" textColor="#5D6470" bg="#F0F2F5" marginLeft="4dp" />
                            <text id="edD3" text="四" w="0dp" layout_weight="1" gravity="center" paddingTop="7dp" paddingBottom="7dp" textSize="13sp" textColor="#5D6470" bg="#F0F2F5" marginLeft="4dp" />
                            <text id="edD4" text="五" w="0dp" layout_weight="1" gravity="center" paddingTop="7dp" paddingBottom="7dp" textSize="13sp" textColor="#5D6470" bg="#F0F2F5" marginLeft="4dp" />
                            <text id="edD5" text="六" w="0dp" layout_weight="1" gravity="center" paddingTop="7dp" paddingBottom="7dp" textSize="13sp" textColor="#5D6470" bg="#F0F2F5" marginLeft="4dp" />
                            <text id="edD6" text="日" w="0dp" layout_weight="1" gravity="center" paddingTop="7dp" paddingBottom="7dp" textSize="13sp" textColor="#5D6470" bg="#F0F2F5" marginLeft="4dp" />
                        </horizontal>
                    </vertical>
                </card>

                <card w="*" cardCornerRadius="14dp" cardElevation="0dp" cardBackgroundColor="#FFFFFF" marginTop="12dp">
                    <vertical padding="14dp">
                        <horizontal gravity="center_vertical" marginBottom="8dp">
                            <text text="同时开启主驾座椅加热" textSize="13sp" textColor="#17202A" layout_weight="1" />
                            <text id="edSeat" text="关" textSize="12sp" textColor="#8A8F99" padding="6dp" />
                        </horizontal>
                        <horizontal gravity="center_vertical">
                            <text text="同时开启方向盘加热" textSize="13sp" textColor="#17202A" layout_weight="1" />
                            <text id="edWheel" text="关" textSize="12sp" textColor="#8A8F99" padding="6dp" />
                        </horizontal>
                        <text text="加热与空调会随车辆自动在 15–30 分钟后关闭；点击右侧文字切换。" textSize="11sp" textColor="#A0A6B0" marginTop="6dp" w="*" />
                    </vertical>
                </card>

                <text id="btnEdDelete" text="删除这条预约" textSize="12sp" textColor="#D64545" gravity="center" padding="10dp" marginTop="8dp" visibility="gone" />
                <text text="" marginBottom="10dp" />
            </vertical>
        </scroll>

        <scroll id="pageTripDetail" w="*" h="*" visibility="gone" bg="#F4F5F7">
            <vertical padding="16dp">
                <horizontal gravity="center_vertical">
                    <text id="btnTdBack" text="‹ 返回" textSize="14sp" textColor="#1F6FEB" padding="8dp" />
                    <text text="行程详情" textSize="18sp" textColor="#17202A" textStyle="bold" layout_weight="1" />
                    <text id="btnTdRefresh" text="重新读取" textSize="12sp" textColor="#1F6FEB" padding="8dp" />
                </horizontal>
                <text id="txtTdRange" text="—" textSize="13sp" textColor="#17202A" textStyle="bold" marginTop="6dp" w="*" />
                <text id="txtTdStatus" text="" textSize="11sp" textColor="#A0A6B0" marginTop="4dp" w="*" />

                <card w="*" cardCornerRadius="14dp" cardElevation="0dp" cardBackgroundColor="#FFFFFF" marginTop="12dp">
                    <vertical padding="14dp">
                        <horizontal>
                            <vertical w="0dp" layout_weight="1">
                                <text text="里程" textSize="11sp" textColor="#8A8F99" />
                                <text id="txtTdDist" text="—" textSize="17sp" textColor="#17202A" textStyle="bold" marginTop="2dp" />
                            </vertical>
                            <vertical w="0dp" layout_weight="1">
                                <text text="时长" textSize="11sp" textColor="#8A8F99" />
                                <text id="txtTdDur" text="—" textSize="17sp" textColor="#17202A" textStyle="bold" marginTop="2dp" />
                            </vertical>
                            <vertical w="0dp" layout_weight="1">
                                <text text="平均速度" textSize="11sp" textColor="#8A8F99" />
                                <text id="txtTdAvg" text="—" textSize="17sp" textColor="#17202A" textStyle="bold" marginTop="2dp" />
                            </vertical>
                        </horizontal>
                        <horizontal marginTop="12dp">
                            <vertical w="0dp" layout_weight="1">
                                <text text="电耗" textSize="11sp" textColor="#8A8F99" />
                                <text id="txtTdElec" text="—" textSize="14sp" textColor="#17202A" marginTop="2dp" />
                            </vertical>
                            <vertical w="0dp" layout_weight="1">
                                <text text="油耗" textSize="11sp" textColor="#8A8F99" />
                                <text id="txtTdFuel" text="—" textSize="14sp" textColor="#17202A" marginTop="2dp" />
                            </vertical>
                        </horizontal>
                        <horizontal marginTop="12dp" gravity="center_vertical">
                            <text text="里程表" textSize="11sp" textColor="#8A8F99" />
                            <text id="txtTdOdo" text="—" textSize="12sp" textColor="#17202A" marginLeft="8dp" layout_weight="1" />
                        </horizontal>
                    </vertical>
                </card>

                <card w="*" cardCornerRadius="14dp" cardElevation="0dp" cardBackgroundColor="#FFFFFF" marginTop="12dp">
                    <vertical padding="14dp">
                        <text text="行车轨迹" textSize="15sp" textColor="#17202A" textStyle="bold" />
                        <frame id="tdMapBox" w="*" h="240dp" marginTop="10dp" visibility="gone"></frame>
                        <text id="txtTdMapTip" text="" textSize="11sp" textColor="#A0A6B0" marginTop="8dp" w="*" />
                    </vertical>
                </card>
                <text text="" marginBottom="10dp" />
            </vertical>
        </scroll>

        <scroll id="pageHealth" w="*" h="*" visibility="gone" bg="#F4F5F7">
            <vertical padding="16dp">
                <horizontal gravity="center_vertical">
                    <text id="btnHealthBack" text="‹ 返回" textSize="14sp" textColor="#1F6FEB" padding="8dp" />
                    <text text="车辆健康" textSize="18sp" textColor="#17202A" textStyle="bold" layout_weight="1" />
                    <text id="btnHealthRefresh" text="重新读取" textSize="12sp" textColor="#1F6FEB" padding="8dp" />
                </horizontal>
                <text id="txtHealthUpdated" text="未读取" textSize="11sp" textColor="#8A8F99" marginTop="2dp" w="*" />

                <card w="*" cardCornerRadius="14dp" cardElevation="0dp" cardBackgroundColor="#FFFFFF" marginTop="12dp">
                    <vertical padding="14dp">
                        <horizontal gravity="center_vertical">
                            <text text="胎压与胎温" textSize="15sp" textColor="#17202A" textStyle="bold" layout_weight="1" />
                            <text id="txtHealthTyreState" text="" textSize="12sp" textColor="#0B8F7C" />
                        </horizontal>
                        <horizontal marginTop="12dp">
                            <vertical w="0dp" layout_weight="1">
                                <text text="左前" textSize="11sp" textColor="#8A8F99" />
                                <text id="txtTyreFlP" text="—" textSize="19sp" textColor="#17202A" textStyle="bold" marginTop="2dp" />
                                <text id="txtTyreFlT" text="—" textSize="12sp" textColor="#8A8F99" marginTop="2dp" />
                            </vertical>
                            <vertical w="0dp" layout_weight="1">
                                <text text="右前" textSize="11sp" textColor="#8A8F99" />
                                <text id="txtTyreFrP" text="—" textSize="19sp" textColor="#17202A" textStyle="bold" marginTop="2dp" />
                                <text id="txtTyreFrT" text="—" textSize="12sp" textColor="#8A8F99" marginTop="2dp" />
                            </vertical>
                        </horizontal>
                        <horizontal marginTop="12dp">
                            <vertical w="0dp" layout_weight="1">
                                <text text="左后" textSize="11sp" textColor="#8A8F99" />
                                <text id="txtTyreRlP" text="—" textSize="19sp" textColor="#17202A" textStyle="bold" marginTop="2dp" />
                                <text id="txtTyreRlT" text="—" textSize="12sp" textColor="#8A8F99" marginTop="2dp" />
                            </vertical>
                            <vertical w="0dp" layout_weight="1">
                                <text text="右后" textSize="11sp" textColor="#8A8F99" />
                                <text id="txtTyreRrP" text="—" textSize="19sp" textColor="#17202A" textStyle="bold" marginTop="2dp" />
                                <text id="txtTyreRrT" text="—" textSize="12sp" textColor="#8A8F99" marginTop="2dp" />
                            </vertical>
                        </horizontal>
                        <text id="txtHealthTyreTip" text="" textSize="11sp" textColor="#A0A6B0" marginTop="8dp" w="*" />
                    </vertical>
                </card>

                <card w="*" cardCornerRadius="14dp" cardElevation="0dp" cardBackgroundColor="#FFFFFF" marginTop="12dp">
                    <vertical padding="14dp">
                        <text text="保养信息" textSize="15sp" textColor="#17202A" textStyle="bold" />
                        <horizontal marginTop="12dp">
                            <vertical w="0dp" layout_weight="1">
                                <text text="距下次保养" textSize="11sp" textColor="#8A8F99" />
                                <text id="txtMaintDist" text="—" textSize="19sp" textColor="#17202A" textStyle="bold" marginTop="2dp" />
                            </vertical>
                            <vertical w="0dp" layout_weight="1">
                                <text text="预计时间" textSize="11sp" textColor="#8A8F99" />
                                <text id="txtMaintDays" text="—" textSize="19sp" textColor="#17202A" textStyle="bold" marginTop="2dp" />
                            </vertical>
                        </horizontal>
                        <horizontal marginTop="12dp">
                            <vertical w="0dp" layout_weight="1">
                                <text text="发动机养护" textSize="11sp" textColor="#8A8F99" />
                                <text id="txtMaintHrs" text="—" textSize="14sp" textColor="#17202A" marginTop="2dp" />
                            </vertical>
                            <vertical w="0dp" layout_weight="1">
                                <text text="总里程" textSize="11sp" textColor="#8A8F99" />
                                <text id="txtMaintOdo" text="—" textSize="14sp" textColor="#17202A" marginTop="2dp" />
                            </vertical>
                        </horizontal>
                        <horizontal marginTop="12dp" gravity="center_vertical">
                            <text text="保养提醒" textSize="12sp" textColor="#8A8F99" layout_weight="1" />
                            <text id="txtMaintWarn" text="—" textSize="12sp" textColor="#0B8F7C" textStyle="bold" />
                        </horizontal>
                    </vertical>
                </card>

                <card w="*" cardCornerRadius="14dp" cardElevation="0dp" cardBackgroundColor="#FFFFFF" marginTop="12dp">
                    <vertical padding="14dp">
                        <text text="油液液位" textSize="15sp" textColor="#17202A" textStyle="bold" />
                        <horizontal marginTop="12dp" gravity="center_vertical">
                            <text id="dotOil" text="●" textSize="10sp" textColor="#C0C6CF" />
                            <text text="机油液位" textSize="13sp" textColor="#3A4350" layout_weight="1" marginLeft="8dp" />
                            <text id="txtFluidOil" text="—" textSize="13sp" textColor="#5D6470" textStyle="bold" />
                        </horizontal>
                        <horizontal marginTop="12dp" gravity="center_vertical">
                            <text id="dotCoolant" text="●" textSize="10sp" textColor="#C0C6CF" />
                            <text text="冷却液" textSize="13sp" textColor="#3A4350" layout_weight="1" marginLeft="8dp" />
                            <text id="txtFluidCoolant" text="—" textSize="13sp" textColor="#5D6470" textStyle="bold" />
                        </horizontal>
                        <horizontal marginTop="12dp" gravity="center_vertical">
                            <text id="dotBrake" text="●" textSize="10sp" textColor="#C0C6CF" />
                            <text text="制动液" textSize="13sp" textColor="#3A4350" layout_weight="1" marginLeft="8dp" />
                            <text id="txtFluidBrake" text="—" textSize="13sp" textColor="#5D6470" textStyle="bold" />
                        </horizontal>
                        <horizontal marginTop="12dp" gravity="center_vertical">
                            <text id="dotWasher" text="●" textSize="10sp" textColor="#C0C6CF" />
                            <text text="玻璃水" textSize="13sp" textColor="#3A4350" layout_weight="1" marginLeft="8dp" />
                            <text id="txtFluidWasher" text="—" textSize="13sp" textColor="#5D6470" textStyle="bold" />
                        </horizontal>
                    </vertical>
                </card>

                <card w="*" cardCornerRadius="14dp" cardElevation="0dp" cardBackgroundColor="#FFFFFF" marginTop="12dp">
                    <vertical padding="14dp">
                        <text text="车内空气质量" textSize="15sp" textColor="#17202A" textStyle="bold" />
                        <horizontal marginTop="10dp" gravity="center_vertical">
                            <text id="txtPm25" text="—" textSize="28sp" textColor="#17202A" textStyle="bold" />
                            <text text=" μg/m³" textSize="12sp" textColor="#8A8F99" layout_weight="1" />
                            <text id="txtPm25Level" text="" textSize="13sp" textColor="#0B8F7C" textStyle="bold" />
                        </horizontal>
                        <text id="txtPm25Sub" text="车内 PM2.5 · 0~35 优" textSize="11sp" textColor="#A0A6B0" marginTop="4dp" w="*" />
                    </vertical>
                </card>

                <text text="数据来自只读车况接口；油液状态为车端信号，仅作参考，异常请以实车仪表为准。" textSize="11sp" textColor="#A0A6B0" marginTop="12dp" w="*" />
                <text text="" marginBottom="10dp" />
            </vertical>
        </scroll>

        <frame id="gtLayer" w="*" h="*" bg="#99000000" visibility="gone">
            <card w="*" h="*" margin="14dp" cardCornerRadius="16dp" cardElevation="0dp" cardBackgroundColor="#FFFFFF">
                <vertical>
                    <horizontal gravity="center_vertical" paddingLeft="16dp" paddingRight="8dp" paddingTop="10dp">
                        <text text="安全验证" textSize="16sp" textColor="#17202A" textStyle="bold" layout_weight="1" />
                        <text id="btnGtCancel" text="取消" textSize="13sp" textColor="#8A8F99" padding="8dp" />
                    </horizontal>
                    <text id="txtGtHint" text="拖动滑块完成验证，通过后会自动发送短信验证码" textSize="11sp" textColor="#8A8F99" paddingLeft="16dp" paddingRight="16dp" w="*" />
                    <frame id="gtBox" w="*" h="0dp" layout_weight="1" marginTop="6dp" bg="#FFFFFF" />
                </vertical>
            </card>
        </frame>
    </frame>
);

// ============================ UI 引用与工具 ============================
function setTxt(obj, s) { try { obj.setText("" + s); } catch (e) {} }
function setColor(obj, hex) { try { obj.setTextColor(colors.parseColor(hex)); } catch (e) {} }
function setVis(obj, show) { try { obj.setVisibility(show ? 0 : 8); } catch (e) {} }
function toastS(s) { ui.run(function () { try { toast(s); } catch (e) {} }); }

function styleChip(view, on) {
    try {
        view.setBackgroundColor(colors.parseColor(on ? C.orange : C.chip));
        view.setTextColor(colors.parseColor(on ? "#FFFFFF" : C.body));
    } catch (e) {}
}


var S_VIEWS = [
    { card: ui.schedCard0, time: ui.s0Time, temp: ui.s0Temp, meta: ui.s0Meta, toggle: ui.s0Toggle, edit: ui.s0Edit, days: [ui.s0d1, ui.s0d2, ui.s0d3, ui.s0d4, ui.s0d5, ui.s0d6, ui.s0d7] },
    { card: ui.schedCard1, time: ui.s1Time, temp: ui.s1Temp, meta: ui.s1Meta, toggle: ui.s1Toggle, edit: ui.s1Edit, days: [ui.s1d1, ui.s1d2, ui.s1d3, ui.s1d4, ui.s1d5, ui.s1d6, ui.s1d7] },
    { card: ui.schedCard2, time: ui.s2Time, temp: ui.s2Temp, meta: ui.s2Meta, toggle: ui.s2Toggle, edit: ui.s2Edit, days: [ui.s2d1, ui.s2d2, ui.s2d3, ui.s2d4, ui.s2d5, ui.s2d6, ui.s2d7] }
];

var SEG_SEAT = [ui.segS0, ui.segS1, ui.segS2, ui.segS3];
var SEG_PASS = [ui.segP0, ui.segP1, ui.segP2, ui.segP3];
var SEG_WHEEL = [ui.segW0, ui.segW1, ui.segW2, ui.segW3];
var SEG_VSEAT = [ui.segVS0, ui.segVS1, ui.segVS2, ui.segVS3];
var SEG_VPASS = [ui.segVP0, ui.segVP1, ui.segVP2, ui.segVP3];
var ED_DAY_VIEWS = [ui.edD0, ui.edD1, ui.edD2, ui.edD3, ui.edD4, ui.edD5, ui.edD6];

var busy = false;
var settingsOpen = false;
var currentTab = "today";
var editIdx = -1;
var draft = null;

// ============================ 各页刷新 ============================
// 接口层状态展示（今日页「接口层」卡片 + 签到/分享来源文案）。到期时间在这里显眼标注。
function refreshApiUI() {
    var s;
    try { api.reload(); s = api.status(); } catch (e0) { s = { available: false }; }
    if (!s.available) {
        setTxt(ui.pillApi, "未接入"); setColor(ui.pillApi, C.sub);
        setTxt(ui.txtApiLine, "未登录：请到「设置 → 账号登录」用手机号 + 短信验证码登录；登录后签到 / 分享 / 积分走接口直调（不亮屏）。未登录时点「立即签到 / 立即分享」会回退为手机辅助。");
        setTxt(ui.txtSigninSub2, "手机辅助（无障碍）· 打开领克 APP 模拟点击");
        setTxt(ui.txtShareSub2, "渠道：" + (settings.shareChannel === "poster" ? "保存海报" : "复制链接") + " · 来源：手机辅助");
        return s;
    }
    if (s.expired) {
        setTxt(ui.pillApi, "登录已过期"); setColor(ui.pillApi, C.red);
        setTxt(ui.txtApiLine, "接口登录凭证已于 " + (s.refreshExpireStr || "?") + " 到期（连续 30 天未续期）：请到「设置 → 账号登录」重新获取验证码登录；期间自动回退手机辅助。");
    } else if (s.daysLeft !== null && s.daysLeft <= 3) {
        setTxt(ui.pillApi, "即将到期"); setColor(ui.pillApi, C.amber);
        setTxt(ui.txtApiLine, "接口直调（不亮屏）· 访问令牌至 " + (s.tokenExpireStr || "?") + "（自动续期）· 登录凭证至 " + (s.refreshExpireStr || "?") + "（剩 " + s.daysLeft + " 天；续期会自动顺延，连续 30 天不用才需重登）");
    } else {
        setTxt(ui.pillApi, "接口已接通"); setColor(ui.pillApi, C.green);
        setTxt(ui.txtApiLine, "接口直调（不亮屏）· 访问令牌至 " + (s.tokenExpireStr || "?") + "（自动续期）· 登录凭证至 " + (s.refreshExpireStr || "?")
            + (s.daysLeft !== null ? "（剩 " + s.daysLeft + " 天，每次续期自动顺延）" : ""));
    }
    setTxt(ui.txtSigninSub2, "接口直调（不亮屏）· 登录凭证至 " + (s.refreshExpireStr || "?"));
    setTxt(ui.txtShareSub2, "来源：接口直调（不亮屏）· 登录凭证至 " + (s.refreshExpireStr || "?"));
    return s;
}

// 积分卡片：显示最近一次接口核对的真实积分（兼容旧版本遗留的固定值记账）；补拉/启动核对后以真实值为准
function refreshPointsUI() {
    var p = state.points;
    var pend = pendingPoints();
    if (!p.verified) {
        setTxt(ui.txtPointsNow, "—");
        setTxt(ui.txtPointsBreak, "还没有核对过真实积分：点右上「补拉积分」经接口只读核对（不打开领克APP）");
    } else {
        setTxt(ui.txtPointsNow, (p.verified + pend) + (pend > 0 ? "  (待核对)" : ""));
        var parts = [];
        for (var k in p.credits) {
            var it = p.credits[k];
            if (it && it.at > p.verifiedAt) parts.push((k.indexOf("signin") >= 0 ? "签到" : "分享") + " +" + it.v);
        }
        setTxt(ui.txtPointsBreak, "上次核对 " + p.verified + "（" + fmtTsShort(p.verifiedAt) + "）" + (parts.length ? "；之后记账：" + parts.join("、") : "；之后暂无新增记账"));
    }
    setTxt(ui.txtPointsNote, "签到 / 分享完成后按接口查询的真实积分前后核对直接更新（不再用固定值记账）；点「补拉积分」可随时重新核对");
}

function refreshTodayPage() {
    var today = todayStr();
    var d = new Date();
    setTxt(ui.txtDate, (d.getMonth() + 1) + "月" + d.getDate() + "日 · " + DAY_NAMES[d.getDay()]);
    var streakDays = calcStreak(today);
    if (state.signinContinue && state.signinContinue.date === today && (parseInt(state.signinContinue.days, 10) || 0) > streakDays) {
        streakDays = parseInt(state.signinContinue.days, 10) || 0;
    }
    setTxt(ui.txtStreak, "连续 " + streakDays + " 天");
    refreshApiUI();
    refreshPointsUI();

    var sv = signinStatusView(today);
    setTxt(ui.pillSignin, sv.pill); setColor(ui.pillSignin, sv.color);
    setTxt(ui.txtSigninSub, sv.sub);

    var shv = shareStatusView(today);
    setTxt(ui.pillShare, shv.pill); setColor(ui.pillShare, shv.color);
    setTxt(ui.txtShareSub, shv.sub);
}

// 启动 / 回前台时做一次「只读」状态同步：
//   ① 接口能查到今日已签到 → 补记本机签到状态（只查 sign/day/info，绝不签到）
//   ② 接口能读到当前积分 → 更新「我的积分」的真实核对值（清掉被覆盖的固定记账）
// 全程只读：不签到、不分享、不亮屏领克APP、不点界面。
var statusSynced = false;
function syncStatusFromApi() {
    if (statusSynced || busy) return;
    var avail = false;
    try { api.reload(); avail = api.available(); } catch (e0) { avail = false; }
    if (!avail) return;
    statusSynced = true;
    threads.start(function () {
        var today = todayStr();
        try {
            // 只读查询签到状态：今天还没补记签到、或还没拿到接口连续签到天数时查一次（不签到）
            if (state.signinDate !== today || !(state.signinContinue && state.signinContinue.date === today)) {
                var r = api.querySignInfo({ onLog: function (m) { appLog("接口", m); } });
                if (r && r.ok && r.signedToday) {
                    if (state.signinDate !== today) {
                        state.signinDate = today;
                        if (!state.signinAt) state.signinAt = nowHM();
                        if (state.signinPaused === today) state.signinPaused = "";
                        recordSigninDay(today);
                        appLog("接口", "只读状态同步：领克接口显示今日已签到，已补记本机状态（未执行任何签到动作）");
                    }
                    var cd = parseInt(r.continueDays, 10);
                    if (cd > 0 && !(state.signinContinue && state.signinContinue.date === today && state.signinContinue.days === cd)) {
                        state.signinContinue = { date: today, days: cd };
                        appLog("接口", "只读状态同步：接口显示连续签到 " + cd + " 天");
                    }
                    saveState();
                }
            }
            var before = pointsDisplayValue();
            var e = api.getEnergy({ onLog: function (m) { appLog("积分", m); } });
            if (e && e.ok && typeof e.point === "number") {
                setPointsVerified(e.point);
                if (before !== e.point) appLog("积分", "只读核对：当前积分 " + e.point);
            }
        } catch (err) {}
        try { ui.run(function () { refreshTodayPage(); }); } catch (e9) {}
    });
}

function refreshComfortUI() {
    var cur = state.comfort || { seat: 0, passenger: 0, wheel: 0, seatVent: 0, passengerVent: 0 };
    var seatLv = clampInt(cur.seat, 0, 3, 0);
    var passLv = clampInt(cur.passenger, 0, 3, 0);
    var wheelLv = clampInt(cur.wheel, 0, 3, 0);
    var vsLv = clampInt(cur.seatVent, 0, 3, 0);
    var vpLv = clampInt(cur.passengerVent, 0, 3, 0);
    for (var i = 0; i < 4; i++) {
        styleLevelChip(SEG_SEAT[i], i, seatLv, "#E8641A");
        styleLevelChip(SEG_PASS[i], i, passLv, "#E8641A");
        styleLevelChip(SEG_WHEEL[i], i, wheelLv, "#E8641A");
        styleLevelChip(SEG_VSEAT[i], i, vsLv, "#2F80ED");
        styleLevelChip(SEG_VPASS[i], i, vpLv, "#2F80ED");
    }
    setComfortRow(ui.txtHeatSeat, ui.tagHeatSeat, seatLv, "#E8641A");
    setComfortRow(ui.txtHeatPass, ui.tagHeatPass, passLv, "#E8641A");
    setComfortRow(ui.txtHeatWheel, ui.tagHeatWheel, wheelLv, "#E8641A");
    setComfortRow(ui.txtVentSeat, ui.tagVentSeat, vsLv, "#2F80ED");
    setComfortRow(ui.txtVentPass, ui.tagVentPass, vpLv, "#2F80ED");
}

// 舒适档位片段：未选中浅灰；选中「关」用中性灰（不突出）；选中 1~3 档用主题色实心白字，一眼看出已开启
function styleLevelChip(view, lv, selectedLv, accent) {
    try {
        if (lv !== selectedLv) {
            view.setBackgroundColor(colors.parseColor("#F0F2F5"));
            view.setTextColor(colors.parseColor("#5D6470"));
        } else if (lv === 0) {
            view.setBackgroundColor(colors.parseColor("#DCE1E7"));
            view.setTextColor(colors.parseColor("#17202A"));
        } else {
            view.setBackgroundColor(colors.parseColor(accent));
            view.setTextColor(colors.parseColor("#FFFFFF"));
        }
    } catch (e) {}
}

// 舒适行标题 + 右侧状态：开启时标题与标签变主题色并显示档位，关闭时灰色「已关闭」
function setComfortRow(titleView, tagView, lv, accent) {
    try {
        if (lv > 0) {
            setColor(titleView, accent);
            setTxt(tagView, "已开启 · " + lv + " 档");
            setColor(tagView, accent);
        } else {
            setColor(titleView, "#8A8F99");
            setTxt(tagView, "已关闭");
            setColor(tagView, "#A0A6B0");
        }
    } catch (e) {}
}

// 功能按钮激活态：开启时实心主题色底 + 白字 + 白色图标（对照领克 APP 开启态图标变主题色/选中态），关闭时浅底 + 彩色字/图标
function setImgTint(img, hex) {
    try {
        if (!img) return;
        if (!hex) img.clearColorFilter();
        else img.setColorFilter(colors.parseColor(hex), android.graphics.PorterDuff.Mode.SRC_IN);
    } catch (e) {}
}
function styleActionBtn(card, img, txt, active, accent, idleBg) {
    try { card.setCardBackgroundColor(colors.parseColor(active ? accent : idleBg)); } catch (e) {}
    setColor(txt, active ? "#FFFFFF" : accent);
    setImgTint(img, active ? "#FFFFFF" : null);
}

function fmtAcTemp(t) {
    var n = Math.round((parseFloat(t) || 24) * 2) / 2;
    return ("" + n) + "°C";
}

// 当前是否认为空调开着：来自最近一次「读取」或本次开/关成功回写；开启后官方 15 分钟自动关闭，超过 16 分钟不再按开显示
function acIsOnNow() {
    var v = state.vehicle;
    if (!v || v.climateOn !== true) return false;
    var at = parseInt(v.climateOnAt, 10) || 0;
    if (at && (new Date().getTime() - at) > 16 * 60 * 1000) return false;
    return true;
}
function refreshAcManualUI() {
    setTxt(ui.txtAcTemp, fmtAcTemp(state.acTemp));
    var now = new Date().getTime();
    var on = acIsOnNow();
    setTxt(ui.txtAcToggle, on ? "关闭空调" : "开启空调");
    // 空调开启中：按钮变实心青绿 + 白字白图标（一键看出已开启）
    styleActionBtn(ui.btnAcToggle, ui.imgAcToggle, ui.txtAcToggle, on, "#0B8F7C", "#E6F7F3");

    // 车内通风：成功开启后 60 秒内显示激活态并倒计时（与车端约 1 分钟自动关闭一致）
    var airRemain = Math.max(0, (parseInt(state.airUntil, 10) || 0) - now);
    var airOn = airRemain > 0;
    if (airOn) setTxt(ui.txtAirPurify, "通风中 " + Math.ceil(airRemain / 1000) + "s");
    else setTxt(ui.txtAirPurify, "车内通风");
    styleActionBtn(ui.btnAirPurify, ui.imgAirPurify, ui.txtAirPurify, airOn, "#2F80ED", "#EAF3FE");

    // 急速降温 / 急速升温：成功提交后 15 分钟内保持激活态（与车端 15 分钟自动关闭一致）
    var coolOn = state.rapidMode === "cool" && (parseInt(state.rapidUntil, 10) || 0) > now;
    var heatOn = state.rapidMode === "heat" && (parseInt(state.rapidUntil, 10) || 0) > now;
    setTxt(ui.txtRapidCool, coolOn ? "降温中" : "急速降温");
    styleActionBtn(ui.btnRapidCool, ui.imgRapidCool, ui.txtRapidCool, coolOn, "#2F80ED", "#EAF3FE");
    setTxt(ui.txtRapidHeat, heatOn ? "升温中" : "急速升温");
    styleActionBtn(ui.btnRapidHeat, ui.imgRapidHeat, ui.txtRapidHeat, heatOn, "#E8641A", "#FDEFE6");

    // 标题右侧只显示空调开关状态（车内/车外温度、湿度等小字已按需求移除）
    var hasV = !!(state.vehicleTs && state.vehicle);
    if (!hasV) { setTxt(ui.txtAcState, "未读取"); setColor(ui.txtAcState, "#A0A6B0"); }
    else if (on) { setTxt(ui.txtAcState, "空调开启中"); setColor(ui.txtAcState, "#0B8F7C"); }
    else { setTxt(ui.txtAcState, "空调已关闭"); setColor(ui.txtAcState, "#8A8F99"); }
}

// 右上角更新时间：1 小时内显示「刚刚 / N 分钟前」，超过 1 小时显示具体时间（当天 HH:mm，跨天 MM-DD HH:mm）
function fmtVehicleUpdated(ts) {
    if (!ts) return "未读取";
    var now = new Date();
    var d = new Date(parseInt(ts, 10));
    var mins = Math.floor((now.getTime() - d.getTime()) / 60000);
    if (mins < 1) return "更新于 刚刚";
    if (mins < 60) return "更新于 " + mins + " 分钟前";
    var hm = pad2(d.getHours()) + ":" + pad2(d.getMinutes());
    if (fmtDate(d) === fmtDate(now)) return "更新于 " + hm;
    return "更新于 " + pad2(d.getMonth() + 1) + "-" + pad2(d.getDate()) + " " + hm;
}

// 车况数值显示：续航取整 km；温度保留 1 位小数；无数据/非数值显示「—」
function fmtKm(v) {
    if (v === null || v === undefined || v === "") return "—";
    var n = parseFloat(v);
    if (!isFinite(n)) return "—";
    return Math.round(n) + " km";
}
function fmtTempVal(v) {
    if (v === null || v === undefined || v === "") return "—";
    var n = parseFloat(v);
    if (!isFinite(n)) return "—";
    return (Math.round(n * 10) / 10) + "°C";
}

// 车控页顶部自定义标题 / 副标题（点击 ✎ 修改，存 settings.json）
function refreshCarTitle() {
    try {
        setTxt(ui.txtCarTitle, normCarText(settings.carTitle, 12, DEFAULT_SETTINGS.carTitle));
        setTxt(ui.txtCarSub, normCarText(settings.carSubTitle, 24, DEFAULT_SETTINGS.carSubTitle));
    } catch (e0) {}
}
var carTitleEditOpen = false;
function editCarTitle(which) {
    if (carTitleEditOpen) return;
    var isTitle = (which === "title");
    var cur = isTitle ? normCarText(settings.carTitle, 12, DEFAULT_SETTINGS.carTitle)
        : normCarText(settings.carSubTitle, 24, DEFAULT_SETTINGS.carSubTitle);
    var handled = false;
    function apply(text) {
        if (handled) return;
        handled = true;
        carTitleEditOpen = false;
        if (text === null || text === undefined) return;   // 取消
        var v = ("" + text).replace(/^\s+|\s+$/g, "");
        if (isTitle) settings.carTitle = normCarText(v, 12, DEFAULT_SETTINGS.carTitle);
        else settings.carSubTitle = normCarText(v, 24, DEFAULT_SETTINGS.carSubTitle);
        saveSettings();
        refreshCarTitle();
        try { toast("已保存"); } catch (eT) {}
    }
    try {
        carTitleEditOpen = true;
        var ret = dialogs.rawInput(isTitle ? "修改标题（留空恢复默认）" : "修改副标题（留空恢复默认）", cur, function (text) { apply(text); });
        if (typeof ret === "string") apply(ret);
        else if (ret && typeof ret.then === "function") ret.then(function (text) { apply(text); }, function () { handled = true; carTitleEditOpen = false; });
    } catch (e) {
        carTitleEditOpen = false;
        try { toast("无法弹出输入框"); } catch (e2) {}
    }
}
function refreshCarPage() {
    refreshCarTitle();
    var upd = "未读取", col = C.gray;
    if (state.vehicleTs) {
        var mins = Math.floor((new Date().getTime() - (parseInt(state.vehicleTs, 10) || 0)) / 60000);
        upd = fmtVehicleUpdated(state.vehicleTs);
        col = mins > 30 ? C.amber : C.gray;
    }
    setTxt(ui.txtCarUpdated, upd);
    setColor(ui.txtCarUpdated, col);

    // 车辆状态只展示四项：电量续航 / 油量续航 / 车内温度 / 车外温度
    var v = state.vehicle || {};
    setTxt(ui.txtVehElec, fmtKm(v.elecRange));
    setTxt(ui.txtVehFuel, fmtKm(v.fuelRange));
    setTxt(ui.txtVehTempIn, fmtTempVal(v.interiorTemp));
    setTxt(ui.txtVehTempOut, fmtTempVal(v.exteriorTemp));

    refreshAcManualUI();
    refreshComfortUI();
    refreshLocUI();
    if (currentTab === "car") { try { ensureCar3D(); syncCar3DModel(false); } catch (e3d) {} }
    else { refreshCar3DUI(); }
}

// ============================ 车辆健康页（只读） ============================
// 数据全部来自 queryVehicleState 的 health 摘要（胎压/胎温/保养/油液/PM2.5），本页只展示、不发任何指令。
function fmtTyrePressure(v) {
    if (v === null || v === undefined || v === "") return "—";
    var n = parseFloat(v);
    if (!isFinite(n)) return "—";
    return Math.round(n) + " kPa";
}
function fmtTyreTemp(v) {
    if (v === null || v === undefined || v === "") return "—";
    var n = parseFloat(v);
    if (!isFinite(n)) return "—";
    return Math.round(n) + "°C";
}
// 与领克 APP 4.2.8 的 isTyreStatusNormal 一致：预警告警值非 0/7，或胎温 >85°C / <-50°C 视为异常
function tyreWarn(t) {
    if (!t) return false;
    var ws = (t.w === null || t.w === undefined) ? "" : ("" + t.w);
    if (ws !== "" && ws !== "0" && ws !== "7") return true;
    var temp = parseFloat(t.t);
    if (isFinite(temp) && (temp > 85 || temp < -50)) return true;
    return false;
}
// 油液液位状态码：0 正常、1 偏低、2 过低、3/4 偏高、7 未知（与官方枚举 EngineOilLevelStatus / BrakeFluidLevelStatus /
// EngineCoolantLevelStatus 一致；冷却液/制动液在 08(DX11) 上官方仅对 1/2 告警，3 视作正常）
function fluidView(kind, v) {
    if (v === null || v === undefined || v === "") return { t: "—", col: C.gray };
    var n = parseInt(v, 10);
    if (isNaN(n)) return { t: "—", col: C.gray };
    if (kind === "oil") {
        if (n === 0) return { t: "正常", col: C.green };
        if (n === 1) return { t: "偏低", col: C.amber };
        if (n === 2) return { t: "过低", col: C.red };
        if (n === 3 || n === 4) return { t: "偏高", col: C.amber };
        return { t: "未知", col: C.gray };
    }
    if (kind === "washer") {
        if (n === 0) return { t: "正常", col: C.green };
        if (n === 1) return { t: "偏低", col: C.amber };
        if (n === 2) return { t: "过低", col: C.red };
        return { t: "—", col: C.gray };
    }
    if (n === 0 || n === 3 || n === 4) return { t: "正常", col: C.green };
    if (n === 1) return { t: "偏低", col: C.amber };
    if (n === 2) return { t: "过低", col: C.red };
    return { t: "未知", col: C.gray };
}
// PM2.5 等级与官方 UspEnvironmentalControlActivity.setTvPm25Level 一致
function pm25View(v) {
    if (v === null || v === undefined || v === "") return { lv: "", col: C.gray };
    var n = parseFloat(v);
    if (!isFinite(n)) return { lv: "", col: C.gray };
    if (n <= 35) return { lv: "优", col: C.green };
    if (n <= 75) return { lv: "良", col: C.amber };
    if (n <= 115) return { lv: "轻度污染", col: C.orange };
    if (n <= 150) return { lv: "中度污染", col: C.orange };
    if (n <= 250) return { lv: "重度污染", col: C.red };
    return { lv: "严重污染", col: C.red };
}
function applyFluidUI(dot, txt, view) {
    setColor(dot, view.col);
    setTxt(txt, view.t);
    setColor(txt, view.t === "正常" ? C.body : view.col);
}
function refreshHealthPage() {
    var v = state.vehicle || {};
    var h = v.health || null;
    var upd = "尚未读取 · 点右上角「重新读取」";
    if (state.vehicleTs) {
        var mins = Math.floor((new Date().getTime() - (parseInt(state.vehicleTs, 10) || 0)) / 60000);
        upd = fmtVehicleUpdated(state.vehicleTs) + (mins > 30 ? " · 数据可能已过期，可点右上角重新读取" : "");
    }
    setTxt(ui.txtHealthUpdated, upd);

    if (!h) {
        setTxt(ui.txtHealthTyreState, "");
        setTxt(ui.txtHealthTyreTip, "");
        setTxt(ui.txtTyreFlP, "—"); setTxt(ui.txtTyreFlT, "—");
        setTxt(ui.txtTyreFrP, "—"); setTxt(ui.txtTyreFrT, "—");
        setTxt(ui.txtTyreRlP, "—"); setTxt(ui.txtTyreRlT, "—");
        setTxt(ui.txtTyreRrP, "—"); setTxt(ui.txtTyreRrT, "—");
        setTxt(ui.txtMaintDist, "—"); setTxt(ui.txtMaintDays, "—");
        setTxt(ui.txtMaintHrs, "—"); setTxt(ui.txtMaintOdo, "—");
        setTxt(ui.txtMaintWarn, "—"); setColor(ui.txtMaintWarn, C.gray);
        applyFluidUI(ui.dotOil, ui.txtFluidOil, { t: "—", col: C.gray });
        applyFluidUI(ui.dotCoolant, ui.txtFluidCoolant, { t: "—", col: C.gray });
        applyFluidUI(ui.dotBrake, ui.txtFluidBrake, { t: "—", col: C.gray });
        applyFluidUI(ui.dotWasher, ui.txtFluidWasher, { t: "—", col: C.gray });
        setTxt(ui.txtPm25, "—"); setTxt(ui.txtPm25Level, ""); setColor(ui.txtPm25Level, C.gray);
        setTxt(ui.txtPm25Sub, "车内 PM2.5 · 等级按国标：≤35 优、≤75 良、≤115 轻度污染、≤150 中度污染、≤250 重度污染");
        return;
    }

    // 胎压 / 胎温
    var ty = h.tyre || {};
    var wheels = [
        { k: "fl", p: ui.txtTyreFlP, t: ui.txtTyreFlT },
        { k: "fr", p: ui.txtTyreFrP, t: ui.txtTyreFrT },
        { k: "rl", p: ui.txtTyreRlP, t: ui.txtTyreRlT },
        { k: "rr", p: ui.txtTyreRrP, t: ui.txtTyreRrT }
    ];
    var warnCount = 0, knownCount = 0;
    for (var i = 0; i < wheels.length; i++) {
        var w = ty[wheels[i].k] || {};
        var bad = tyreWarn(w);
        if (bad) warnCount++;
        if (w.p !== null && w.p !== undefined && w.p !== "" && isFinite(parseFloat(w.p))) knownCount++;
        setTxt(wheels[i].p, fmtTyrePressure(w.p));
        setColor(wheels[i].p, bad ? C.red : C.txt);
        setTxt(wheels[i].t, "胎温 " + fmtTyreTemp(w.t));
    }
    if (knownCount === 0) {
        setTxt(ui.txtHealthTyreState, "");
        setTxt(ui.txtHealthTyreTip, "车端未返回胎压数据（车辆可能未配备胎压监测或尚未上报）");
    } else if (warnCount > 0) {
        setTxt(ui.txtHealthTyreState, "⚠ " + warnCount + " 个轮胎异常");
        setColor(ui.txtHealthTyreState, C.red);
        setTxt(ui.txtHealthTyreTip, "红色项为异常：胎压预警或胎温 > 85°C / < -50°C；请检查轮胎并及时处理。");
    } else {
        setTxt(ui.txtHealthTyreState, "胎压正常");
        setColor(ui.txtHealthTyreState, C.green);
        setTxt(ui.txtHealthTyreTip, "胎压单位 kPa；胎温为车端上报值；判定标准与领克 APP 一致（预警告警或胎温 > 85°C / < -50°C 视为异常）。");
    }

    // 保养
    var mt = h.maint || {};
    var dist = parseFloat(mt.distanceToService);
    var days = parseFloat(mt.daysToService);
    var hrs = parseFloat(mt.engineHrsToService);
    var odo = parseFloat(mt.odometer);
    setTxt(ui.txtMaintDist, isFinite(dist) ? (Math.round(dist) + " km") : "—");
    setColor(ui.txtMaintDist, (isFinite(dist) && dist <= 500) ? C.amber : C.txt);
    setTxt(ui.txtMaintDays, isFinite(days) ? (Math.round(days) + " 天") : "—");
    setColor(ui.txtMaintDays, (isFinite(days) && days <= 30) ? C.amber : C.txt);
    setTxt(ui.txtMaintHrs, isFinite(hrs) ? ("还剩 " + Math.round(hrs) + " 小时") : "—");
    setTxt(ui.txtMaintOdo, isFinite(odo) ? (Math.round(odo) + " km") : "—");
    var sw = (mt.serviceWarningStatus === null || mt.serviceWarningStatus === undefined || mt.serviceWarningStatus === "") ? NaN : parseInt(mt.serviceWarningStatus, 10);
    if (isNaN(sw)) { setTxt(ui.txtMaintWarn, "—"); setColor(ui.txtMaintWarn, C.gray); }
    else if (sw === 0) { setTxt(ui.txtMaintWarn, "无提醒"); setColor(ui.txtMaintWarn, C.green); }
    else { setTxt(ui.txtMaintWarn, "有保养提醒，请尽快到店"); setColor(ui.txtMaintWarn, C.amber); }

    // 油液液位
    var fl = h.fluids || {};
    applyFluidUI(ui.dotOil, ui.txtFluidOil, fluidView("oil", fl.oil));
    applyFluidUI(ui.dotCoolant, ui.txtFluidCoolant, fluidView("coolant", fl.coolant));
    applyFluidUI(ui.dotBrake, ui.txtFluidBrake, fluidView("brake", fl.brake));
    applyFluidUI(ui.dotWasher, ui.txtFluidWasher, fluidView("washer", fl.washer));

    // PM2.5
    var pm = h.pm25 || {};
    var pv = pm25View(pm.interior);
    var p25 = parseFloat(pm.interior);
    setTxt(ui.txtPm25, isFinite(p25) ? ("" + Math.round(p25)) : "—");
    setTxt(ui.txtPm25Level, pv.lv);
    setColor(ui.txtPm25Level, pv.col);
    setTxt(ui.txtPm25Sub, "车内 PM2.5 · 等级按国标：≤35 优、≤75 良、≤115 轻度污染、≤150 中度污染、≤250 重度污染");
}
function openHealthPage() {
    refreshHealthPage();
    setVis(ui.mainRoot, false);
    setVis(ui.pageHealth, true);
    scheduleAutoVehicleRefresh("进入车辆健康页", 300);
}
function closeHealthPage() {
    setVis(ui.pageHealth, false);
    setVis(ui.mainRoot, true);
    refreshAll();
}

function refreshPlanPage() {
    var today = todayStr();
    setTxt(ui.txtPlanAcCount, settings.schedules.length + " / 3 条");
    for (var i = 0; i < S_VIEWS.length; i++) {
        var v = S_VIEWS[i], s = settings.schedules[i];
        if (!s) { setVis(v.card, false); continue; }
        setVis(v.card, true);
        setTxt(v.time, s.time);
        setTxt(v.temp, s.temp + "°C");
        setTxt(v.meta, schedMeta(s));
        setTxt(v.toggle, s.enabled ? "已启用" : "已停用");
        setColor(v.toggle, s.enabled ? C.orange : C.gray);
        for (var d = 0; d < 7; d++) styleChip(v.days[d], s.days.indexOf(DAY_ORDER[d]) >= 0);
    }
    var left = CFG.maxSchedules - settings.schedules.length;
    setVis(ui.btnAddSched, left > 0);
    setTxt(ui.btnAddSched, "＋ 新增预约（还可加 " + left + " 条）");

    var sv = signinStatusView(today);
    setTxt(ui.txtPlanSignin, "签到 " + settings.signinTime + (settings.signinJitter > 0 ? " 起随机 0~" + settings.signinJitter + " 分（今日 " + fmtMinutes(targetMinutes(settings.signinTime, today, "signin", settings.signinJitter)) + "）" : "") + (settings.signinWeekdaysOnly ? "（仅工作日）" : "（每天）") + " · " + sv.pill);
    var shv = shareStatusView(today);
    setTxt(ui.txtPlanShare, "分享 " + settings.shareTime + (settings.shareJitter > 0 ? " 起随机 0~" + settings.shareJitter + " 分（今日 " + fmtMinutes(targetMinutes(settings.shareTime, today, "share", settings.shareJitter)) + "）" : "") + "（" + (settings.shareChannel === "poster" ? "保存海报" : "复制链接") + "） · " + shv.pill);
}

function isA11yOn() {
    try { return !!auto.service; } catch (e) { return false; }
}
function isFloatOn() {
    try { return !!floaty.checkPermission(); } catch (e) { return false; }
}

function refreshChecks() {
    var a = isA11yOn();
    setTxt(ui.txtChkA11y, a ? "已开启" : "未开启");
    setColor(ui.txtChkA11y, a ? C.green : C.red);
    setTxt(ui.btnChkA11y, a ? "" : "去开启");
    var f = isFloatOn();
    setTxt(ui.txtChkFloat, f ? "已授权" : "未授权");
    setColor(ui.txtChkFloat, f ? C.green : C.amber);
    setTxt(ui.btnChkFloat, f ? "" : "去授权");
    // 后台定时：读 trigger.js 每次运行写的心跳文件（trigger_heartbeat.txt）
    try {
        var hb = "" + files.read(DATA_DIR + "/trigger_heartbeat.txt");
        var mT = /(\d{4}-\d{2}-\d{2})[ T](\d{1,2}):(\d{2})(?::(\d{2}))?/.exec(hb);
        if (!mT) { setTxt(ui.txtChkTick, "未检测到"); setColor(ui.txtChkTick, C.amber); }
        else {
            var pd = mT[1].split("-");
            var hbAt = new Date(parseInt(pd[0], 10), parseInt(pd[1], 10) - 1, parseInt(pd[2], 10), parseInt(mT[2], 10), parseInt(mT[3], 10), parseInt(mT[4] || "0", 10)).getTime();
            var ago = Math.floor((new Date().getTime() - hbAt) / 60000);
            if (ago < 0) ago = 0;
            if (ago <= 5) { setTxt(ui.txtChkTick, "运行中 · 最近 " + pad2(parseInt(mT[2], 10)) + ":" + mT[3]); setColor(ui.txtChkTick, C.green); }
            else if (ago < 60) { setTxt(ui.txtChkTick, "已停 " + ago + " 分钟（" + pad2(parseInt(mT[2], 10)) + ":" + mT[3] + " 后没再刷新）"); setColor(ui.txtChkTick, C.amber); }
            else { setTxt(ui.txtChkTick, "未运行（最近 " + mT[1] + " " + mT[2] + ":" + mT[3] + "）"); setColor(ui.txtChkTick, C.red); }
        }
    } catch (eHB) { setTxt(ui.txtChkTick, "未检测到"); setColor(ui.txtChkTick, C.amber); }
}

function refreshSettingsLog() {
    if (!ui.txtLog) return;
    setTxt(ui.txtLog, buildLogText());
}

// ============================ 坐标系（WGS84 → GCJ-02，供高德/腾讯地图使用） ============================
// 车辆定位（marsCoordinates=false 时）与行程轨迹点（官方 App 按 GPS 处理）都按 WGS84/GPS 坐标转成 GCJ-02；
// 已经是火星坐标（marsCoordinates=true）的直接使用。只在本机内存里换算，不改变原始数据。
function outOfChina(lat, lng) {
    return !(lng > 73.66 && lng < 135.05 && lat > 3.86 && lat < 53.55);
}
function _tLat(x, y) {
    var r = -100 + 2 * x + 3 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * Math.sqrt(Math.abs(x));
    r += (20 * Math.sin(6 * x * Math.PI) + 20 * Math.sin(2 * x * Math.PI)) * 2 / 3;
    r += (20 * Math.sin(y * Math.PI) + 40 * Math.sin(y / 3 * Math.PI)) * 2 / 3;
    r += (160 * Math.sin(y / 12 * Math.PI) + 320 * Math.sin(y * Math.PI / 30)) * 2 / 3;
    return r;
}
function _tLng(x, y) {
    var r = 300 + x + 2 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * Math.sqrt(Math.abs(x));
    r += (20 * Math.sin(6 * x * Math.PI) + 20 * Math.sin(2 * x * Math.PI)) * 2 / 3;
    r += (20 * Math.sin(x * Math.PI) + 40 * Math.sin(x / 3 * Math.PI)) * 2 / 3;
    r += (150 * Math.sin(x / 12 * Math.PI) + 300 * Math.sin(x / 30 * Math.PI)) * 2 / 3;
    return r;
}
function wgs84ToGcj02(lat, lng) {
    if (outOfChina(lat, lng)) return [lat, lng];
    var dLat = _tLat(lng - 105, lat - 35);
    var dLng = _tLng(lng - 105, lat - 35);
    var radLat = lat / 180 * Math.PI;
    var magic = Math.sin(radLat);
    magic = 1 - 0.00669342162296594323 * magic * magic;
    var sqrtMagic = Math.sqrt(magic);
    dLat = (dLat * 180) / ((6335552.717000426 / (magic * sqrtMagic)) * Math.PI);
    dLng = (dLng * 180) / ((6378245.0 / sqrtMagic) * Math.cos(radLat) * Math.PI);
    return [lat + dLat, lng + dLng];
}
function toGcj(lat, lng, isMars) {
    if (isMars) return [lat, lng];
    return wgs84ToGcj02(lat, lng);
}
function fmtNum(v, digits, def) {
    var n = parseFloat(v);
    if (!isFinite(n)) return def === undefined ? "—" : def;
    return n.toFixed(digits);
}

// ============================ 地图（内嵌 WebView + 跳转手机地图 App） ============================
var mapProviderSel = "none";
var carMapWv = null, carMapSig = "";
var tdMapWv = null, tdMapSig = "";
// 3D 车模（官方 APP 同款 PlayCanvas H5 包，离线放本机；WebView 加载并桥接状态）
var CAR3D_ROOT = "/sdcard/LynkCoAutoSignin/3DModel/DX11/playcanvas_pack_v0.9i";
var CAR3D_DIR = "A26E966A-2BF2-D9EB-CA43-F7C43D99B4FE_car";
var CAR3D_SCENE = "0026004E-E300-B4F6-90C8-A0034AEE998D_scene";
// 3D 页面底部四个快捷车控图标（复刻领克 APP：直接浮在车模画面上，无底色、白色大图标、横向均匀铺满）
// 图标文件由 shouldInterceptRequest 从 数据目录/icons/qc_*_w.png 提供（https://car3d.local/qcicons/...）
var CAR3D_QC_SNIPPET = [
    '<style>',
    '#ncQcBar{position:fixed;left:0;right:0;bottom:0;height:78px;display:flex;align-items:flex-end;justify-content:space-between;padding:0 10px 12px 10px;box-sizing:border-box;z-index:99999;pointer-events:none;}',
    '#ncQcBar .ncQcBtn{pointer-events:auto;flex:1 1 0;height:64px;display:flex;align-items:center;justify-content:center;-webkit-tap-highlight-color:transparent;cursor:pointer;}',
    '#ncQcBar .ncQcBtn img{width:36px;height:36px;display:block;filter:drop-shadow(0 1px 3px rgba(0,0,0,.65));pointer-events:none;user-select:none;-webkit-user-drag:none;}',
    '#ncQcBar .ncQcBtn:active{opacity:.45;}',
    '</style>',
    '<div id="ncQcBar">',
    '<div class="ncQcBtn" id="ncQc_lock"><img src="https://car3d.local/qcicons/qc_lock_w.png"></div>',
    '<div class="ncQcBtn" id="ncQc_window"><img src="https://car3d.local/qcicons/qc_window_w.png"></div>',
    '<div class="ncQcBtn" id="ncQc_trunk"><img src="https://car3d.local/qcicons/qc_trunk_w.png"></div>',
    '<div class="ncQcBtn" id="ncQc_find"><img src="https://car3d.local/qcicons/qc_find_w.png"></div>',
    '</div>',
    '<script>(function(){',
    'var bar=document.getElementById("ncQcBar");',
    'function stop(e){e.stopPropagation();}',
    '["touchstart","touchmove","touchend","touchcancel"].forEach(function(t){bar.addEventListener(t,stop,true);});',
    '["lock","window","trunk","find"].forEach(function(k){',
    'var el=document.getElementById("ncQc_"+k);',
    'el.addEventListener("click",function(e){e.stopPropagation();try{console.log("[qcbtn] "+k);}catch(err){}});',
    '});',
    '})();<\/script>'
].join("");
var car3dWv = null, car3dReady = false, car3dLoading = false, car3dLastSig = "";

function mapConfig() {
    var p = settings.mapProvider;
    var key = ("" + (settings.mapKey || "")).replace(/^\s+|\s+$/g, "");
    var sec = ("" + (settings.mapSecret || "")).replace(/^\s+|\s+$/g, "");
    var styleId = ("" + (settings.mapStyleId || "")).replace(/^\s+|\s+$/g, "");
    if ((p !== "tencent" && p !== "amap") || !key) return { provider: "none", key: "", secret: "", styleId: "" };
    return { provider: p, key: key, secret: sec, styleId: styleId };
}
// 地图样式 ID 规范化 / 校验：只接受样式 ID，不接受样式名称（腾讯控制台的「我的自定义样式 1」是名称，填了不会生效）
// 腾讯：数字 → styleN；styleN；内置主题 DEFAULT/DARK/LIGHT/GAME；其他纯 ASCII 字符串放行但提示核对
// 高德：amap://styles/xxx 或纯 ASCII 样式 ID；含中文/空白/全角字符的一律拦下
function normalizeMapStyle(provider, raw) {
    var s = ("" + (raw === null || raw === undefined ? "" : raw)).replace(/^\s+|\s+$/g, "");
    if (!s) return { ok: true, value: "", warn: "" };
    if (provider === "tencent") {
        var up = s.toUpperCase();
        if (up === "DEFAULT" || up === "DARK" || up === "LIGHT" || up === "GAME") return { ok: true, value: up, warn: "" };
        if (/^\d+$/.test(s)) return { ok: true, value: "style" + s, warn: "" };
        if (/^style\d+$/i.test(s)) return { ok: true, value: "style" + s.replace(/^style/i, ""), warn: "" };
        if (/[^\x21-\x7e]/.test(s)) {
            return { ok: false, msg: "这里要填样式 ID（如 style1），不是样式名称。请到腾讯位置服务控制台「个性化地图 → 样式应用」查看样式编号，并确认已绑定当前 Key" };
        }
        return { ok: true, value: s, warn: "样式 ID 格式不常见（腾讯自定义样式通常为 style1 这种），如地图没变化请核对控制台是否已绑定当前 Key" };
    }
    // 高德
    var m = /^amap:\/\/styles\/(.+)$/i.exec(s);
    var sid = m ? m[1].replace(/\/+$/, "") : s;
    if (!sid || /[^\x21-\x7e]/.test(sid)) {
        return { ok: false, msg: "高德样式 ID 格式应为 amap://styles/样式ID（不是样式名称），可留空用默认样式" };
    }
    return { ok: true, value: "amap://styles/" + sid, warn: "" };
}
function uiCtx() {
    try { if (typeof activity !== "undefined" && activity) return activity; } catch (e0) {}
    try { if (typeof ui !== "undefined" && ui.activity) return ui.activity; } catch (e1) {}
    return context;
}
function dp2px(dp) {
    try { return Math.round(dp * uiCtx().getResources().getDisplayMetrics().density); } catch (e) { return Math.round(dp * 3); }
}
function jsLit(s) { return JSON.stringify("" + s); }

// 领克 APP 地图图标（从领克 APP 4.2.8 资源提取：起点「始」/ 终点「终」/ 车辆位置标签），内嵌为 data URL，仅本机使用
var MAP_ICON_DATA = {"start":{"src":"data:image/png;base64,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","w":30,"h":36,"sw":87,"sh":105},"end":{"src":"data:image/png;base64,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","w":30,"h":36,"sw":87,"sh":105},"car":{"src":"data:image/png;base64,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","w":30,"h":31}};
// 生成内嵌地图 HTML（腾讯 GL JS / 高德 JS API）。markers: [{lat,lng,title}]（GCJ-02）；path: [[lat,lng],...]（GCJ-02）
function buildMapHtml(mp, markers, path) {
    // 样式 ID 预检并写执行记录（WebView 控制台消息在 AutoJs6 里可能回调不到，靠这行和页面底部提示排查）
    try {
        if (mp && mp.styleId) {
            var styleOk = mp.provider === "tencent"
                ? (/^(DEFAULT|DARK|LIGHT|GAME)$/i.test(mp.styleId) || /^\d+$/.test(mp.styleId) || /^style\d+$/i.test(mp.styleId) || /^[\x21-\x7e]+$/.test(mp.styleId))
                : /^[\x21-\x7e]+$/.test(mp.styleId);
            appLog("地图", styleOk
                ? ("内嵌地图样式：" + (mp.provider === "tencent" && /^\d+$/.test(mp.styleId) ? ("style" + mp.styleId) : mp.styleId))
                : "样式 ID 无效（像是样式名称，不是 style1 这种编号），已回落默认样式");
        }
    } catch (eSt) {}
    var pathJson = JSON.stringify(path || []);
    var mkJson = JSON.stringify(markers || []);
    var keyEnc = encodeURIComponent(mp.key || "");
    // 只把本次用到的领克图标带进 HTML（没人用就不塞，保持页面轻量）
    var icons = {};
    try {
        for (var im = 0; im < (markers || []).length; im++) {
            var ik = markers[im] && markers[im].icon;
            if (ik && MAP_ICON_DATA[ik]) icons[ik] = MAP_ICON_DATA[ik];
        }
    } catch (eIc) {}
    var iconsJson = JSON.stringify(icons);
    var L = [];
    L.push('<!DOCTYPE html><html><head><meta charset="utf-8">');
    L.push('<meta name="viewport" content="width=device-width,initial-scale=1.0,maximum-scale=1.5,user-scalable=no">');
    // 隐藏底图水印/LOGO（腾讯地图 logo + 审图号；高德 logo + 版权），并保证页面可点击（点击地图弹出地图 App 选择）
    L.push('<style>html,body,#map{margin:0;padding:0;width:100%;height:100%;background:#F0F2F5;overflow:hidden}');
    L.push('#map a[href*="map.qq.com"],#map .logo-text,#map .amap-logo,#map .amap-copyright{display:none!important}');
    L.push('#st{position:absolute;left:0;right:0;bottom:0;padding:5px 8px;font:12px/1.4 sans-serif;color:#5D6470;background:rgba(255,255,255,.9);display:block;word-break:break-all}</style></head><body><div id="map"></div><div id="st">地图加载中…</div>');
    // 把地图 SDK 的样式/绑定类报错转到 [map] 日志（执行记录可见），Key 白名单/样式未绑定等问题不再被吞掉
    L.push('<script>(function(){try{var raw=console.log;function wrap(){return function(){var a=Array.prototype.slice.call(arguments).join(" ");if(/style|样式|mapStyleId|绑定|whitelist|白名单/i.test(a)){try{raw.call(console,"[map] sdk: "+a);}catch(e1){}}};}console.error=wrap();console.warn=wrap();}catch(e0){}})();</script>');
    if (mp.provider === "amap") {
        if (mp.secret) L.push("<script>window._AMapSecurityConfig={securityJsCode:" + jsLit(mp.secret) + "};</script>");
        L.push('<script src="https://webapi.amap.com/maps?v=' + (mp.secret ? "2.0" : "1.4.15") + '&key=' + keyEnc + '"></script>');
        L.push("<script>");
        L.push("var PATH=" + pathJson + ",MKS=" + mkJson + ",STYLE=" + jsLit(mp.styleId || "") + ";");
        L.push('function log(s){try{console.log("[map] "+s);}catch(e){}}');
        L.push('var __ok=false;function setSt(s){try{var e=document.getElementById("st");if(!s){e.style.display="none";return;}e.style.display="block";e.textContent=s;}catch(x){}}');
        L.push('window.onerror=function(m){log("js error "+m);setSt("地图脚本出错："+m);};');
        L.push('setTimeout(function(){if(!__ok){var e=document.getElementById("st");if(e&&e.textContent==="地图加载中…")setSt("地图加载超时：请检查网络，或 Key 是否为 Web端(JS API) 且允许当前来源");}},15000);');
        L.push("function __init(){var el=document.getElementById(\"map\");if(!el||el.clientWidth<10||el.clientHeight<10){setTimeout(__init,120);return;}");
        L.push("try{");
        L.push(' if(typeof AMap==="undefined"){log("高德 JS API 未加载");setSt("高德 JS API 未加载：请检查 Key 是否为 Web端(JS API) Key、是否与安全密钥配套");}else{');
        L.push('  var STYLE_OK="";if(STYLE){if(/^[\\x21-\\x7e]+$/.test(STYLE)){STYLE_OK=STYLE.indexOf("amap://styles/")===0?STYLE:("amap://styles/"+STYLE);}else{log("style id invalid -> default");}}');
        L.push("  var c=MKS.length?[MKS[0].lng,MKS[0].lat]:[109.4,24.2];");
    L.push('  var map=new AMap.Map("map",{zoom:15,resizeEnable:true,center:c});');
    L.push('  try{var lg=document.querySelectorAll(".amap-logo,.amap-copyright");for(var li=0;li<lg.length;li++){lg[li].style.display="none";}}catch(eL){}');
    L.push('  if(STYLE_OK){try{map.setMapStyle(STYLE_OK);}catch(es){log("style error "+es);}}');
        L.push("  if(PATH.length>1){var ap=PATH.map(function(p){return [p[1],p[0]];});");
        L.push('   new AMap.Polyline({path:ap,strokeColor:"#1EF1C6",strokeWeight:3,strokeOpacity:0.95,isOutline:true,outlineColor:"#FFFFFF",borderWeight:1,map:map});}');
        L.push("  var ICONS=" + iconsJson + ";");
        L.push("  for(var i=0;i<MKS.length;i++){var mk=MKS[i],ic=(mk.icon&&ICONS[mk.icon])||null,opt={map:map,position:[mk.lng,mk.lat],title:mk.title||\"\"};if(ic){opt.icon=new AMap.Icon({image:ic.src,size:new AMap.Size(ic.w,ic.h),imageSize:new AMap.Size(ic.sw||ic.w,ic.sh||ic.h)});opt.offset=new AMap.Pixel(-ic.w/2,-ic.h);}new AMap.Marker(opt);}");
        L.push("  map.setFitView();");
        L.push('  __ok=true;if(STYLE&&!STYLE_OK){setSt("样式 ID 无效，已用默认地图样式");}else{setSt("");}log("ready amap points="+PATH.length+" style="+(STYLE_OK||"default"));');
        L.push(" }");
        L.push('}catch(e){log("amap error "+e);setSt("高德地图出错："+e);}');
        L.push("}");
        L.push("setTimeout(__init,60);");
        L.push("</script></body></html>");
        return L.join("\n");
    }
    // 腾讯位置服务 GL JS
    L.push('<script src="https://map.qq.com/api/gljs?v=1.exp&key=' + keyEnc + '"></script>');
    L.push("<script>");
    L.push("var PATH=" + pathJson + ",MKS=" + mkJson + ",STYLE=" + jsLit(mp.styleId || "") + ";");
    L.push('function log(s){try{console.log("[map] "+s);}catch(e){}}');
    L.push('var STYLE_OK="";if(STYLE){var SUp=STYLE.toUpperCase();if(SUp==="DEFAULT"||SUp==="DARK"||SUp==="LIGHT"||SUp==="GAME"){STYLE_OK=SUp;}else if(/^\\d+$/.test(STYLE)){STYLE_OK="style"+STYLE;}else if(/^style\\d+$/i.test(STYLE)){STYLE_OK="style"+STYLE.slice(5);}else if(/^[\\x21-\\x7e]+$/.test(STYLE)){STYLE_OK=STYLE;}else{log("style id invalid -> default");}}');
    L.push('var __ok=false;function setSt(s){try{var e=document.getElementById("st");if(!s){e.style.display="none";return;}e.style.display="block";e.textContent=s;}catch(x){}}');
    L.push('window.onerror=function(m){log("js error "+m);setSt("地图脚本出错："+m);};');
    L.push('setTimeout(function(){if(!__ok){var e=document.getElementById("st");if(e&&e.textContent==="地图加载中…")setSt("地图加载超时：请检查网络，或 Key 是否为 Web端(JS API) 且允许当前来源");}},15000);');
    L.push("function __init(){var el=document.getElementById(\"map\");if(!el||el.clientWidth<10||el.clientHeight<10){setTimeout(__init,120);return;}");
    L.push("try{");
    L.push(' if(typeof TMap==="undefined"){log("腾讯 GL JS 未加载");setSt("腾讯地图 GL JS 未加载：请检查 Key 是否为 Web端(JavaScript API) Key、域名白名单是否允许");}else{');
    L.push("  var c=MKS.length?MKS[0]:{lat:24.2,lng:109.4};");
    L.push('  var mo={center:new TMap.LatLng(c.lat,c.lng),zoom:15,viewMode:"2D",showControl:false};if(STYLE_OK){mo.mapStyleId=STYLE_OK;}');
    L.push('  var map=new TMap.Map("map",mo);');
    L.push('  try{map.setMapApprovalNumberVisible(false);}catch(eL0){}');
    L.push('  try{var hideLogo=function(){var as=document.querySelectorAll("#map a[href*=\\"map.qq.com\\"],#map .logo-text");for(var li=0;li<as.length;li++){as[li].style.display="none";}};hideLogo();setTimeout(hideLogo,300);setTimeout(hideLogo,1200);}catch(eL1){}');
    L.push("  if(PATH.length>1){");
    L.push("   var tp=PATH.map(function(p){return new TMap.LatLng(p[0],p[1]);});");
    L.push('   new TMap.MultiPolyline({map:map,styles:{line:new TMap.PolylineStyle({color:"#1EF1C6",width:3,borderWidth:1,borderColor:"#FFFFFF",lineCap:"round"})},geometries:[{id:"track",styleId:"line",paths:tp}]});');
    L.push("  }");
    L.push("  if(MKS.length){");
    L.push("   var geos=[],sty={},ICONS=" + iconsJson + ";");
    L.push("   for(var i=0;i<MKS.length;i++){var mk=MKS[i],sid=\"m\"+i,ic=(mk.icon&&ICONS[mk.icon])||null;");
    L.push("    sty[sid]=ic?new TMap.MarkerStyle({width:ic.w,height:ic.h,anchor:{x:ic.w/2,y:ic.h},src:ic.src}):new TMap.MarkerStyle({width:25,height:34,anchor:{x:16,y:32},src:'https://mapapi.qq.com/web/lbs/javascriptGL/demo/img/markerDefault.png'});");
    L.push("    geos.push({id:sid,styleId:sid,position:new TMap.LatLng(mk.lat,mk.lng),properties:{title:mk.title||\"\"}});}");
    L.push("   new TMap.MultiMarker({map:map,styles:sty,geometries:geos});");
    L.push("  }");
    L.push("  var all=PATH.length?PATH:MKS.map(function(m){return [m.lat,m.lng];});");
    L.push("  if(all.length>1){");
    L.push("   var minLat=90,maxLat=-90,minLng=180,maxLng=-180;");
    L.push("   for(var k=0;k<all.length;k++){var la=all[k][0],ln=all[k][1];if(la<minLat)minLat=la;if(la>maxLat)maxLat=la;if(ln<minLng)minLng=ln;if(ln>maxLng)maxLng=ln;}");
    L.push("   try{map.fitBounds(new TMap.LatLngBounds(new TMap.LatLng(minLat,minLng),new TMap.LatLng(maxLat,maxLng)),{padding:36});}catch(e2){map.setCenter(new TMap.LatLng(all[0][0],all[0][1]));}");
    L.push("  }");
    L.push('  __ok=true;if(STYLE&&!STYLE_OK){setSt("样式 ID 无效，已用默认地图样式");}else{setSt("");}log("ready tencent points="+PATH.length+" style="+(STYLE_OK||"default"));');
    L.push(" }");
    L.push('}catch(e){log("tencent error "+e);setSt("腾讯地图出错："+e);}');
    L.push("}");
    L.push("setTimeout(__init,60);");
    L.push("</script></body></html>");
    return L.join("\n");
}

function mountMapWebView(box, html, provider, onTap) {
    var wv = null;
    try { box.removeAllViews(); } catch (e0) {}
    try {
        var ctx = uiCtx();
        wv = new android.webkit.WebView(ctx);
        var st = wv.getSettings();
        st.setJavaScriptEnabled(true);
        st.setDomStorageEnabled(true);
        try { wv.setBackgroundColor(colors.parseColor("#F0F2F5")); } catch (eBg) {}
        try {
            wv.setWebViewClient(new android.webkit.WebViewClient({
                onPageFinished: function (view, url) {
                    try { appLog("地图", "内嵌地图页面已加载，等待地图脚本…"); } catch (eF) {}
                },
                onReceivedError: function (view, codeOrReq, desc, url) {
                    try {
                        var d = (typeof codeOrReq === "number") ? ("" + desc) : ("" + (codeOrReq && codeOrReq.getUrl ? codeOrReq.getUrl() : ""));
                        appLog("地图", "内嵌地图页面加载出错：" + d);
                    } catch (eE) {}
                }
            }));
        } catch (eWc) {
            try { wv.setWebViewClient(new android.webkit.WebViewClient()); } catch (eWc2) {}
        }
        try {
            // 只把带 [map] 前缀的 console 写进执行记录，便于排查 Key / 加载问题
            wv.setWebChromeClient(new android.webkit.WebChromeClient({
                onConsoleMessage: function (cm) {
                    try {
                        var m = "" + cm.message();
                        if (m.indexOf("[map]") >= 0) appLog("地图", m);
                    } catch (eC) {}
                    return true;
                }
            }));
        } catch (eCc) {}
        box.addView(wv, new android.view.ViewGroup.LayoutParams(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT));
        if (typeof onTap === "function") {
            // 透明点击层盖在内嵌地图上：地图只作预览，点哪里都弹出地图 App 选择（高德/百度）
            var layer = new android.view.View(ctx);
            layer.setBackgroundColor(android.graphics.Color.TRANSPARENT);
            layer.setClickable(true);
            bindClick(layer, function () { try { onTap(); } catch (eTap) {} });
            box.addView(layer, new android.view.ViewGroup.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT));
        }
        var base = provider === "amap" ? "https://webapi.amap.com/" : "https://map.qq.com/";
        wv.loadDataWithBaseURL(base, html, "text/html", "UTF-8", null);
    } catch (e) {
        appLog("地图", "内嵌地图初始化失败：" + e);
        if (wv) { try { wv.destroy(); } catch (eD) {} }
        return null;
    }
    return wv;
}

// ============================ 3D 车模（状态联动 + 快捷车控） ============================
function car3dMime(p) {
    var s = ("" + p).toLowerCase();
    if (/\.html?$/.test(s)) return "text/html";
    if (/\.js$/.test(s)) return "application/javascript";
    if (/\.css$/.test(s)) return "text/css";
    if (/\.json$/.test(s)) return "application/json";
    if (/\.png$/.test(s)) return "image/png";
    if (/\.jpe?g$/.test(s)) return "image/jpeg";
    if (/\.glb$/.test(s)) return "model/gltf-binary";
    if (/\.ktx$/.test(s)) return "image/ktx";
    if (/\.dds$/.test(s)) return "image/vnd-ms.dds";
    if (/\.wasm$/.test(s)) return "application/wasm";
    if (/\.svg$/.test(s)) return "image/svg+xml";
    return "application/octet-stream";
}
function ensureCar3D() {
    if (car3dWv) return true;
    if (car3dLoading) return false;
    var carDir = CAR3D_ROOT + "/" + CAR3D_DIR;
    if (!files.exists(carDir + "/index.html") || !files.exists(carDir + "/car3d-shim.js")) {
        try { setTxt(ui.txt3dLoading, "未找到 3D 车模资源（LynkCoAutoSignin/3DModel/DX11）"); setColor(ui.txt3dLoading, "#A0A6B0"); } catch (e0) {}
        return false;
    }
    car3dLoading = true;
    try {
        var ctx = uiCtx();
        var wv = new android.webkit.WebView(ctx);
        var st = wv.getSettings();
        st.setJavaScriptEnabled(true);
        st.setDomStorageEnabled(true);
        st.setDatabaseEnabled(true);
        st.setAllowFileAccess(true);
        st.setAllowContentAccess(true);
        try { st.setAllowFileAccessFromFileURLs(true); } catch (e1) {}
        try { st.setAllowUniversalAccessFromFileURLs(true); } catch (e2) {}
        try { st.setMediaPlaybackRequiresUserGesture(false); } catch (e3) {}
        try { wv.setBackgroundColor(colors.parseColor("#10151C")); } catch (eBg) {}
        var indexHtml = "" + files.read(carDir + "/index.html");
        var shim = "" + files.read(carDir + "/car3d-shim.js");
        indexHtml = indexHtml.replace('<script src="./jsBridge.js"></script>', '<script>' + shim + '</script>\n    <script src="./jsBridge.js"></script>');
        indexHtml = indexHtml.replace('</body>', CAR3D_QC_SNIPPET + '\n</body>');
        var rootDir = CAR3D_ROOT;
        wv.setWebViewClient(new JavaAdapter(android.webkit.WebViewClient, {
            shouldInterceptRequest: function (view, req) {
                try {
                    var url = "" + req.getUrl();
                    if (url.indexOf("https://car3d.local/") !== 0) return null;
                    var path = url.substring("https://car3d.local/".length);
                    var qi = path.indexOf("?");
                    if (qi >= 0) path = path.substring(0, qi);
                    try { path = decodeURIComponent(path); } catch (eD) {}
                    var mime = car3dMime(path);
                    if (path === "playcanvas_pack_v0.9i/" + CAR3D_DIR + "/index.html") {
                        var bytes = new java.lang.String(indexHtml).getBytes("UTF-8");
                        return new android.webkit.WebResourceResponse(mime, "UTF-8", 200, "OK", new java.util.HashMap(), new java.io.ByteArrayInputStream(bytes));
                    }
                    if (path.indexOf("qcicons/") === 0) {
                        var iconName = path.substring(8);
                        if (!/^qc_[a-z]+_w\.png$/.test(iconName)) return null;
                        var fi = new java.io.File(DATA_DIR, "icons/" + iconName);
                        if (!fi.exists()) return null;
                        return new android.webkit.WebResourceResponse(mime, "", 200, "OK", new java.util.HashMap(), new java.io.FileInputStream(fi));
                    }
                    var rel = path.replace(/^playcanvas_pack_v0\.9i\//, "");
                    var f = new java.io.File(rootDir, rel);
                    if (!f.exists() || f.isDirectory()) return null;
                    var resp = new android.webkit.WebResourceResponse(mime, "", 200, "OK", new java.util.HashMap(), new java.io.FileInputStream(f));
                    try { var h = new java.util.HashMap(); h.put("Access-Control-Allow-Origin", "*"); resp.setResponseHeaders(h); } catch (eH) {}
                    return resp;
                } catch (eR) { return null; }
            },
            onReceivedError: function (view, reqOrCode, desc) {
                try {
                    var d = (typeof reqOrCode === "number") ? ("" + desc) : ("" + (reqOrCode && reqOrCode.getUrl ? reqOrCode.getUrl() : ""));
                    if (d.indexOf("favicon.ico") >= 0) return;
                    appLog("3D车模", "页面加载出错：" + d);
                } catch (eE) {}
            }
        }));
        wv.setWebChromeClient(new JavaAdapter(android.webkit.WebChromeClient, {
            onConsoleMessage: function (cm) {
                try {
                    var m = "" + cm.message();
                    if (m.indexOf("[car3d] READY") >= 0) {
                        car3dReady = true; car3dLoading = false; car3dLastSig = "";
                        ui.run(function () {
                            try { setVis(ui.txt3dLoading, false); } catch (e1) {}
                            refreshCar3DUI();
                            syncCar3DModel(true);
                        });
                    } else if (m.indexOf("[qcbtn] ") >= 0) {
                        var qk = m.substring(m.indexOf("[qcbtn] ") + 8).replace(/^\s+|\s+$/g, "");
                        ui.run(function () {
                            try {
                                if (qk === "lock") qcLockClick();
                                else if (qk === "window") qcWindowClick();
                                else if (qk === "trunk") qcTrunkClick();
                                else if (qk === "find") qcFindClick();
                            } catch (eQc) {}
                        });
                    } else if (m.indexOf("[car3d] ERR") >= 0 || m.indexOf("[car3d] dispatch error") >= 0) {
                        appLog("3D车模", m);
                        if (m.indexOf("[car3d] ERR") >= 0) {
                            ui.run(function () {
                                try { setTxt(ui.txt3dLoading, "3D 车模加载失败"); setColor(ui.txt3dLoading, "#E8641A"); setVis(ui.txt3dLoading, true); } catch (e2) {}
                            });
                        }
                    }
                } catch (eC) {}
                return true;
            }
        }));
        ui.car3dBox.addView(wv, new android.view.ViewGroup.LayoutParams(-1, -1));
        try { bindLongPress(wv, function () { carCardLongPress("model"); }); } catch (eLP) {}
        try {
            // 车模区域内的拖动全部交给 WebView 处理（含上下俯仰），不允许外层 ScrollView 拦截
            wv.setOnTouchListener(function (v, ev) {
                try {
                    var act = ev.getActionMasked();
                    if (act === 0 || act === 2) { v.getParent().requestDisallowInterceptTouchEvent(true); }
                    else if (act === 1 || act === 3) { v.getParent().requestDisallowInterceptTouchEvent(false); }
                } catch (eT) {}
                return false;
            });
        } catch (eTL) { try { appLog("3D车模", "触摸监听绑定失败：" + eTL); } catch (eTL2) {} }
        car3dWv = wv;
        var url = "https://car3d.local/playcanvas_pack_v0.9i/" + CAR3D_DIR + "/index.html?scene=" + CAR3D_SCENE + "&car_external_id=black";
        wv.loadUrl(url);
        return true;
    } catch (e) {
        car3dLoading = false;
        appLog("3D车模", "初始化失败：" + e);
        try { setTxt(ui.txt3dLoading, "3D 车模初始化失败"); setColor(ui.txt3dLoading, "#E8641A"); } catch (e2) {}
        return false;
    }
}
function car3dDispatch(name, payload) {
    if (!car3dReady || !car3dWv) return false;
    try {
        var js = "window.__carNative && window.__carNative.dispatch(" + JSON.stringify("" + name) + "," + JSON.stringify(JSON.stringify(payload || {})) + ")";
        car3dWv.evaluateJavascript(js, null);
        return true;
    } catch (e) { return false; }
}
function setCar3DRendering(on) {
    if (!car3dReady) return;
    // 官方 H5 的 rendering 处理里读的是 isStopDrawing，这里两个字段一起发
    car3dDispatch("carmethod.rendering", { isStopRendering: !on, isStopDrawing: !on });
}
function car3dWindowPct(p) {
    var n = parseFloat(p);
    if (!isFinite(n) || n < 5) return 0;
    if (n <= 18) return 0.12;
    if (n <= 42) return 0.3;
    if (n <= 58) return 0.5;
    if (n <= 78) return 0.68;
    if (n <= 94) return 0.86;
    return 1;
}
function car3dLockInfo() {
    var v = state.vehicle;
    var lk = (v && v.health && v.health.locks) ? v.health.locks : null;
    if (!lk) return null;
    var pcts = {
        lf: car3dWindowPct(lk.winPosDriver),
        rf: car3dWindowPct(lk.winPosPassenger),
        lb: car3dWindowPct(lk.winPosDriverRear),
        rb: car3dWindowPct(lk.winPosPassengerRear)
    };
    var openWin = (pcts.lf > 0 ? 1 : 0) + (pcts.rf > 0 ? 1 : 0) + (pcts.lb > 0 ? 1 : 0) + (pcts.rb > 0 ? 1 : 0);
    return {
        locked: ("" + lk.centralLockingStatus) === "1",
        windows: pcts,
        openWin: openWin,
        trunk: ("" + lk.trunkOpenStatus) === "1" || lk.trunkOpenStatus === true,
        sunroof: (parseFloat(lk.sunroofPos) || 0) > 0,
        doors: {
            lf: ("" + lk.doorOpenDriver) === "1",
            rf: ("" + lk.doorOpenPassenger) === "1",
            lb: ("" + lk.doorOpenDriverRear) === "1",
            rb: ("" + lk.doorOpenPassengerRear) === "1"
        }
    };
}
function parseKmNum(v) {
    if (v === null || v === undefined || v === "") return null;
    var n = parseFloat(v);
    return isFinite(n) ? n : null;
}
// 3D 车模左上角：总续航（电量 + 油量）+ 小字电/油续航（图标代替文字）
function refreshCar3DUI() {
    try {
        var v = state.vehicle || {};
        var e = parseKmNum(v.elecRange), f = parseKmNum(v.fuelRange);
        var has = (e !== null || f !== null);
        var total = has ? Math.round((e || 0) + (f || 0)) : null;
        setTxt(ui.txt3dTotalRange, total === null ? "—" : ("" + total));
        setVis(ui.txt3dTotalUnit, total !== null);
        setTxt(ui.txt3dElecRange, e === null ? "—" : (Math.round(e) + " km"));
        setTxt(ui.txt3dFuelRange, f === null ? "—" : (Math.round(f) + " km"));
    } catch (e0) {}
}
// 3D 车模显示区域按屏幕高度动态设为约 2/3 屏，再缩短 20%（= 屏幕高度的 8/15）
function applyCar3DSize() {
    try {
        var dh = device.height, dd = device.density || 3;
        if (!(dh > 0)) return;
        var hDp = Math.round((dh / dd) * (2 / 3) * 0.8);
        var px = Math.round(hDp * dd);
        var lp = ui.car3dFrame.getLayoutParams();
        lp.width = -1;
        lp.height = px;
        ui.car3dFrame.setLayoutParams(lp);
        try { ui.car3dFrame.requestLayout(); } catch (e1) {}
    } catch (eR) {}
}
function syncCar3DModel(force) {
    refreshCar3DUI();
    if (!car3dReady || !car3dWv) return;
    var info = car3dLockInfo();
    if (!info) return;
    var sig = [info.locked, info.windows.lf, info.windows.rf, info.windows.lb, info.windows.rb,
        info.trunk, info.sunroof, info.doors.lf, info.doors.rf, info.doors.lb, info.doors.rb].join("|");
    if (!force && sig === car3dLastSig) return;
    car3dLastSig = sig;
    car3dDispatch("carmethod.chesuo", { isLock: info.locked });
    car3dDispatch("carmethod.chechuang", { indexLF: info.windows.lf, indexRF: info.windows.rf, indexLB: info.windows.lb, indexRB: info.windows.rb });
    car3dDispatch("carmethod.chemen", { indexLF: info.doors.lf ? 1 : 0, indexRF: info.doors.rf ? 1 : 0, indexLB: info.doors.lb ? 1 : 0, indexRB: info.doors.rb ? 1 : 0 });
    car3dDispatch("carmethod.hobeixiang", { isTrunk: info.trunk });
    car3dDispatch("carmethod.tianchuang", { isSkylight: info.sunroof });
}

function destroyCarMap() {
    try { if (carMapWv) { carMapWv.destroy(); } } catch (e0) {}
    try { ui.carMapBox.removeAllViews(); } catch (e1) {}
    carMapWv = null;
    carMapSig = "";
}
function destroyTdMap() {
    try { if (tdMapWv) { tdMapWv.destroy(); } } catch (e0) {}
    try { ui.tdMapBox.removeAllViews(); } catch (e1) {}
    tdMapWv = null;
    tdMapSig = "";
}

function pkgInstalled(pkg) {
    try { uiCtx().getPackageManager().getPackageInfo(pkg, 0); return true; } catch (e) { return false; }
}
function openUri(uri) {
    try { app.startActivity({ action: "android.intent.action.VIEW", data: uri }); return true; } catch (e) { return false; }
}
// 高德/百度 URI 坐标为 GCJ-02：高德 dev=1；百度 coord_type=gcj02
function openInAmap(lat, lng, name) {
    if (!pkgInstalled("com.autonavi.minimap")) { toastS("未安装高德地图"); return; }
    var uri = "amapuri://viewMap?sourceApplication=lynkcoHelper&poiname=" + encodeURIComponent(name || "位置")
        + "&lat=" + lat + "&lon=" + lng + "&dev=1&style=2";
    if (!openUri(uri)) toastS("打开高德地图失败");
}
function openInBaidu(lat, lng, name) {
    if (!pkgInstalled("com.baidu.BaiduMap")) { toastS("未安装百度地图"); return; }
    var uri = "baidumap://map/marker?location=" + lat + "," + lng + "&title=" + encodeURIComponent(name || "位置")
        + "&content=" + encodeURIComponent(name || "位置") + "&coord_type=gcj02&src=andr.lynkco.helper";
    if (!openUri(uri)) toastS("打开百度地图失败");
}
function openRouteInAmap(a, b) {
    if (!pkgInstalled("com.autonavi.minimap")) { toastS("未安装高德地图"); return; }
    var uri = "amapuri://route/plan/?sourceApplication=lynkcoHelper&slat=" + a.lat + "&slon=" + a.lng
        + "&sname=" + encodeURIComponent("起点") + "&dlat=" + b.lat + "&dlon=" + b.lng
        + "&dname=" + encodeURIComponent("终点") + "&dev=1&t=0";
    if (!openUri(uri)) toastS("打开高德地图失败");
}
function openRouteInBaidu(a, b) {
    if (!pkgInstalled("com.baidu.BaiduMap")) { toastS("未安装百度地图"); return; }
    var uri = "baidumap://map/direction?origin=latlng:" + a.lat + "," + a.lng + "%7Cname:" + encodeURIComponent("起点")
        + "&destination=latlng:" + b.lat + "," + b.lng + "%7Cname:" + encodeURIComponent("终点")
        + "&mode=driving&coord_type=gcj02&src=andr.lynkco.helper";
    if (!openUri(uri)) toastS("打开百度地图失败");
}

// 点击地图 / 未配置内嵌地图时点击提示文字 → 弹窗选择手机地图 App（只列出已安装的）
function chooseMapApp(title, opts) {
    var labels = [], fns = [];
    for (var i = 0; i < opts.length; i++) {
        if (pkgInstalled(opts[i].pkg)) { labels.push(opts[i].label); fns.push(opts[i].fn); }
    }
    if (!labels.length) { toastS("未安装高德地图或百度地图"); return; }
    function run(idx) {
        var k = parseInt(idx, 10);
        if (k >= 0 && k < fns.length) { try { fns[k](); } catch (e) {} }
    }
    try {
        var ret = dialogs.select(labels.length === 1 ? ("用" + labels[0] + "查看？") : (title || "选择地图 App"), labels, function (idx) { run(idx); });
        if (typeof ret === "number") run(ret);
        else if (ret && typeof ret.then === "function") ret.then(function (idx) { run(idx); });
    } catch (e2) {
        try { toast("无法弹出选择框"); } catch (e3) {}
    }
}
function chooseMapForPoint(g, name) {
    if (!g) { toastS("还没有车辆位置，请先点右上角「读取」"); return; }
    chooseMapApp("选择地图 App 查看车辆位置", [
        { pkg: "com.autonavi.minimap", label: "高德地图", fn: function () { openInAmap(g[0], g[1], name || "车辆位置"); } },
        { pkg: "com.baidu.BaiduMap", label: "百度地图", fn: function () { openInBaidu(g[0], g[1], name || "车辆位置"); } }
    ]);
}
function chooseMapForRoute(pts) {
    if (!pts || !pts.length) { toastS("还没有轨迹点"); return; }
    var a = pts[0], b = pts[pts.length - 1];
    chooseMapApp("选择地图 App 查看起终点路线", [
        { pkg: "com.autonavi.minimap", label: "高德地图", fn: function () { openRouteInAmap(a, b); } },
        { pkg: "com.baidu.BaiduMap", label: "百度地图", fn: function () { openRouteInBaidu(a, b); } }
    ]);
}

// 车控页「车辆位置」：坐标 + 状态 +（填了 Key 时）内嵌地图；只刷新显示，不发请求
function fmtAgo(ts) {
    if (!ts) return "";
    var now = new Date(), d = new Date(parseInt(ts, 10));
    var mins = Math.floor((now.getTime() - d.getTime()) / 60000);
    if (mins < 1) return "刚刚";
    if (mins < 60) return mins + " 分钟前";
    var hm = pad2(d.getHours()) + ":" + pad2(d.getMinutes());
    if (fmtDate(d) === fmtDate(now)) return "今天 " + hm;
    return pad2(d.getMonth() + 1) + "-" + pad2(d.getDate()) + " " + hm;
}
function currentCarGcj() {
    var v = state.vehicle || {};
    var lat = parseFloat(v.latitude), lng = parseFloat(v.longitude);
    if (!isFinite(lat) || !isFinite(lng) || (lat === 0 && lng === 0)) return null;
    var isMars = (v.marsCoordinates === true || v.marsCoordinates === "true");
    return toGcj(lat, lng, isMars);
}
function refreshLocUI() {
    var v = state.vehicle || {};
    var g = currentCarGcj();
    if (!g) {
        setTxt(ui.txtLocCoord, "—");
        setTxt(ui.txtLocState, "未读取");
        setColor(ui.txtLocState, C.gray);
        var hasCred = false;
        try { hasCred = uspApi.available(); } catch (e0) {}
        setTxt(ui.txtLocMeta, hasCred ? "点右上角「读取」，经 USP 接口只读获取车辆位置" : "USP 凭据不可用，无法获取车辆位置");
        setTxt(ui.txtLocTip, "");
        setVis(ui.txtLocTip, false);
        destroyCarMap();
        setVis(ui.carMapBox, false);
        return;
    }
    setTxt(ui.txtLocCoord, g[0].toFixed(6) + ", " + g[1].toFixed(6) + "（纬度, 经度）");
    var lt = parseInt(v.locationTime, 10) || 0;
    if (lt) {
        setTxt(ui.txtLocState, fmtAgo(lt));
        setColor(ui.txtLocState, ((new Date().getTime() - lt) / 60000) > 30 ? C.amber : C.gray);
    } else {
        setTxt(ui.txtLocState, "已读取");
        setColor(ui.txtLocState, C.gray);
    }
    var meta = [];
    if (v.carLocatorStatUploadEn === false) meta.push("车辆定位上传已关闭：位置可能不是最新（可在车机/领克 APP 开启位置上传）");
    if (v.posCanBeTrusted === false) meta.push("本次定位被标记为不可信，仅供参考");
    if (meta.length === 0) meta.push("定位有效 · 已转为高德/腾讯通用坐标（GCJ-02）");
    var alt = parseFloat(v.altitude);
    if (isFinite(alt)) meta.push("海拔约 " + Math.round(alt) + " m");
    setTxt(ui.txtLocMeta, meta.join(" · "));

    var mp = mapConfig();
    if (mp.provider === "none") {
        destroyCarMap();
        setVis(ui.carMapBox, false);
        setTxt(ui.txtLocTip, "未填地图 Key：点击此处选择高德 / 百度地图查看车辆位置");
        setColor(ui.txtLocTip, "#2F80ED");
        setVis(ui.txtLocTip, true);
        return;
    }
    var sig = "car|" + mp.provider + "|" + mp.key + "|" + mp.secret + "|" + (mp.styleId || "") + "|" + g[0].toFixed(6) + "|" + g[1].toFixed(6);
    if (sig !== carMapSig) {
        destroyCarMap();
        carMapSig = sig;
        setVis(ui.carMapBox, true);
        carMapWv = mountMapWebView(ui.carMapBox, buildMapHtml(mp, [{ lat: g[0], lng: g[1], title: "车辆位置", icon: "car" }], []), mp.provider, function () {
            chooseMapForPoint(currentCarGcj(), "车辆位置");
        });
        if (!carMapWv) {
            carMapSig = "";
            setVis(ui.carMapBox, false);
            setTxt(ui.txtLocTip, "内嵌地图初始化失败：点击此处选择高德 / 百度地图查看车辆位置");
            setColor(ui.txtLocTip, "#2F80ED");
            setVis(ui.txtLocTip, true);
            return;
        }
    } else {
        setVis(ui.carMapBox, true);
    }
    setTxt(ui.txtLocTip, "");
    setVis(ui.txtLocTip, false);
}

// ============================ 行车日志（只读） ============================
var tripBusy = false;
var tripDetailCache = {};       // tripId → { stats, points, path }（仅内存，不落盘）
var tripDetailCur = null;       // { trip, data }
var tripDetailReq = 0;

function _num(v, def) {
    var n = parseFloat(v);
    return isFinite(n) ? n : (def === undefined ? 0 : def);
}
function fmtHM(ts) { var d = new Date(ts); return pad2(d.getHours()) + ":" + pad2(d.getMinutes()); }
function fmtTripDate(ts) {
    var d = new Date(parseInt(ts, 10) || 0);
    return pad2(d.getMonth() + 1) + "-" + pad2(d.getDate()) + " " + DAY_SHORT[d.getDay()];
}
function fmtTripEnd(ts, startTs) {
    var d = new Date(parseInt(ts, 10) || 0), s = new Date(parseInt(startTs, 10) || 0);
    if (fmtDate(d) === fmtDate(s)) return fmtHM(ts);
    return pad2(d.getMonth() + 1) + "-" + pad2(d.getDate()) + " " + fmtHM(ts);
}
function fmtDur(ms) {
    var m = Math.round((parseInt(ms, 10) || 0) / 60000);
    if (m < 1) return "<1 分钟";
    if (m < 60) return m + " 分钟";
    return Math.floor(m / 60) + " 小时 " + (m % 60) + " 分";
}
function fmtKm1(v) {
    var n = parseFloat(v);
    if (!isFinite(n)) return "—";
    return (Math.round(n * 10) / 10).toFixed(1) + " km";
}
function normTrip(it) {
    it = it || {};
    return {
        tripId: "" + (it.tripId || it.id || ""),
        startTime: _num(it.startTime, 0), endTime: _num(it.endTime, 0),
        traveledDistance: _num(it.traveledDistance, 0),
        avgSpeed: _num(it.avgSpeed, 0),
        electricConsumption: _num(it.electricConsumption, 0),
        fuelConsumption: _num(it.fuelConsumption, 0),
        electricRegeneration: _num(it.electricRegeneration, 0),
        startOdometer: _num(it.startOdometer, 0), endOdometer: _num(it.endOdometer, 0)
    };
}
// 详情：完整轨迹点来自 data.pointPosition；按官方 App 做法一律按 GPS(WGS84) → GCJ-02 转换后用于地图绘制
function normTripDetail(d) {
    d = d || {};
    var base = normTrip(d);
    var raw = (d.pointPosition && typeof d.pointPosition.length === "number") ? d.pointPosition : [];
    var pts = [], path = [];
    function pushPt(la, ln, ts, speed, trusted) {
        if (!isFinite(la) || !isFinite(ln)) return;
        if (Math.abs(la) < 0.0001 && Math.abs(ln) < 0.0001) return;
        var g = wgs84ToGcj02(la, ln);
        pts.push({ lat: g[0], lng: g[1], ts: ts, speed: speed, trusted: trusted });
        path.push([g[0], g[1]]);
    }
    for (var i = 0; i < raw.length; i++) {
        var p = raw[i] || {};
        pushPt(parseFloat(p.latitude), parseFloat(p.longitude), _num(p.updateTime, 0), _num(p.speed, 0), p.posCanBeTrusted !== false);
    }
    if (pts.length === 0 && d.trackpoints && typeof d.trackpoints.length === "number") {
        for (var j = 0; j < d.trackpoints.length; j++) {
            var q = d.trackpoints[j] || {};
            var pos = q.position || q;
            pushPt(parseFloat(pos.latitude), parseFloat(pos.longitude), _num(q.systemTime || pos.updateTime, 0), _num(q.speed, 0), true);
        }
    }
    return { stats: base, points: pts, path: path };
}

function mkTv(txt, sizeSp, colorHex, bold) {
    var tv = new android.widget.TextView(uiCtx());
    tv.setText("" + txt);
    try { tv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, sizeSp); } catch (eS) {}
    try { tv.setTextColor(colors.parseColor(colorHex)); } catch (eC) {}
    if (bold) { try { tv.setTypeface(android.graphics.Typeface.DEFAULT_BOLD); } catch (eT) {} }
    return tv;
}
function mkRowLp() {
    return new android.widget.LinearLayout.LayoutParams(
        android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT);
}
function bindClick(view, fn) {
    var ok = false;
    try {
        view.setOnClickListener(new android.view.View.OnClickListener({ onClick: function (v) { try { fn(v); } catch (e) {} } }));
        ok = true;
    } catch (e0) { ok = false; }
    if (!ok) {
        try { view.setOnClickListener(function (v) { try { fn(v); } catch (e1) {} }); ok = true; } catch (e2) {}
    }
    return ok;
}
function buildTripCard(t) {
    var card = new android.widget.LinearLayout(uiCtx());
    card.setOrientation(android.widget.LinearLayout.VERTICAL);
    try {
        var bg = new android.graphics.drawable.GradientDrawable();
        bg.setCornerRadius(dp2px(14));
        bg.setColor(colors.parseColor("#FFFFFF"));
        card.setBackground(bg);
    } catch (eBg) {}
    card.setPadding(dp2px(14), dp2px(12), dp2px(14), dp2px(12));
    var lp = mkRowLp();
    lp.topMargin = dp2px(10);
    card.setLayoutParams(lp);
    card.setClickable(true);

    // 第一行：日期（周几） + 里程
    var row1 = new android.widget.LinearLayout(uiCtx());
    row1.setOrientation(android.widget.LinearLayout.HORIZONTAL);
    row1.setGravity(android.view.Gravity.CENTER_VERTICAL);
    var tvDate = mkTv(fmtTripDate(t.startTime), 15, C.txt, true);
    row1.addView(tvDate, new android.widget.LinearLayout.LayoutParams(0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1));
    var tvDist = mkTv(fmtKm1(t.traveledDistance), 16, C.orange, true);
    row1.addView(tvDist);
    card.addView(row1);

    // 第二行：起止时间 · 时长 · 均速
    var durTxt = fmtDur(t.endTime - t.startTime);
    var tvTime = mkTv(fmtHM(t.startTime) + " → " + fmtTripEnd(t.endTime, t.startTime) + " · " + durTxt + " · 均速 " + (Math.round(t.avgSpeed * 10) / 10) + " km/h", 12, C.body, false);
    var lp2 = mkRowLp();
    lp2.topMargin = dp2px(5);
    card.addView(tvTime, lp2);

    // 第三行：电耗 / 油耗
    var tvCost = mkTv("电耗 " + (Math.round(t.electricConsumption * 10) / 10) + " kWh/100km · 油耗 " + (Math.round(t.fuelConsumption * 10) / 10) + " L/100km", 11, C.sub, false);
    var lp3 = mkRowLp();
    lp3.topMargin = dp2px(3);
    card.addView(tvCost, lp3);

    bindClick(card, function () { openTripDetail(t); });
    return card;
}

function refreshTripPage() {
    var tr = state.trips || { list: [], total: 0 };
    var list = tr.list || [];
    try { ui.tripListBox.removeAllViews(); } catch (e0) {}
    if (list.length === 0) {
        setTxt(ui.txtTripSummary, "");
        var hasCred = false;
        try { hasCred = uspApi.available(); } catch (e1) {}
        setTxt(ui.txtTripEmpty, hasCred
            ? (tr.at ? "没有查到行程记录（也可能车辆未开启行车日志）" : "点右上角「读取」加载最近 30 天行程（只读，不会操作车辆）")
            : "USP 凭据不可用，无法读取行车日志");
        setVis(ui.txtTripEmpty, true);
        setVis(ui.btnTripMore, false);
        return;
    }
    setVis(ui.txtTripEmpty, false);
    var distSum = 0;
    for (var i = 0; i < list.length; i++) distSum += _num(list[i].traveledDistance, 0);
    setTxt(ui.txtTripSummary, "近 30 天 · 已加载 " + list.length + " / " + (tr.total || list.length) + " 条 · 里程合计 " + distSum.toFixed(1) + " km");
    for (var j = 0; j < list.length; j++) {
        try { ui.tripListBox.addView(buildTripCard(list[j])); } catch (eCard) {}
    }
    var more = (tr.total || 0) > list.length;
    setVis(ui.btnTripMore, more);
    if (more) setTxt(ui.btnTripMore, "加载更多（还有 " + ((tr.total || 0) - list.length) + " 条）");
}

function runTripList(reset) {
    if (tripBusy) { try { toast("正在读取行程，请稍候"); } catch (e) {} return; }
    var hasCred = false;
    try { hasCred = uspApi.available(); } catch (e1) {}
    if (!hasCred) { try { toast("USP 凭据不可用，无法读取行车日志"); } catch (e2) {} return; }
    tripBusy = true;
    try { ui.txtTripRefresh.setText("读取中…"); } catch (e3) {}
    threads.start(function () {
        try {
            var tr = state.trips || {};
            var pageIndex = reset ? 1 : ((tr.pageIndex || 0) + 1);
            var o = { pageIndex: pageIndex, pageSize: 10, onLog: function (m) { appLog("行程", m); } };
            if (!reset && tr.startTime && tr.endTime) { o.startTime = tr.startTime; o.endTime = tr.endTime; }
            appLog("行程", "读取行车日志" + (reset ? "（近 30 天，第 1 页）" : ("（第 " + pageIndex + " 页）")) + "…");
            var r = uspApi.queryLogList(o);
            if (r && r.ok) {
                var rawList = r.list || [];
                var items = [];
                for (var i = 0; i < rawList.length; i++) {
                    var nt = normTrip(rawList[i]);
                    if (nt.tripId) items.push(nt);
                }
                if (reset) {
                    state.trips = {
                        at: new Date().getTime(), startTime: r.startTime, endTime: r.endTime,
                        pageIndex: pageIndex, total: parseInt(r.total, 10) || items.length, list: items
                    };
                } else {
                    var cur = state.trips;
                    for (var j = 0; j < items.length; j++) {
                        var dup = false;
                        for (var k2 = 0; k2 < cur.list.length; k2++) {
                            if (cur.list[k2].tripId === items[j].tripId) { dup = true; break; }
                        }
                        if (!dup) cur.list.push(items[j]);
                    }
                    cur.pageIndex = pageIndex;
                    cur.total = parseInt(r.total, 10) || cur.total;
                    cur.at = new Date().getTime();
                }
                saveState();
                appLog("行程", "读取成功：本页 " + items.length + " 条，已加载 " + state.trips.list.length + " / " + state.trips.total + " 条");
            } else {
                appLog("行程", "读取失败：" + ((r && r.msg) || "未知原因"));
                toastS("行程读取失败，请看执行记录");
            }
        } catch (err) {
            appLog("行程", "读取异常：" + err);
        } finally {
            tripBusy = false;
            ui.run(function () {
                try { ui.txtTripRefresh.setText("读取"); } catch (e4) {}
                try { refreshTripPage(); } catch (e5) {}
            });
        }
    });
}

// ---- 行程详情（覆盖层）：统计 + 轨迹地图 / 地图 App 查看起终点路线 ----
function openTripDetail(t) {
    if (!t || !t.tripId) return;
    var cached = tripDetailCache[t.tripId] || null;
    tripDetailCur = { trip: t, data: cached };
    tripDetailReq++;
    setVis(ui.mainRoot, false);
    setVis(ui.pageTripDetail, true);
    setTxt(ui.txtTdStatus, "");
    fillTripDetailUI(t, cached);
    if (!cached) {
        setTxt(ui.txtTdStatus, "正在读取完整轨迹…");
        loadTripDetail(t, false);
    }
}
function closeTripDetail() {
    tripDetailReq++;
    destroyTdMap();
    tripDetailCur = null;
    setVis(ui.pageTripDetail, false);
    setVis(ui.mainRoot, true);
    refreshAll();
}
function loadTripDetail(t, force) {
    if (!force && tripDetailCache[t.tripId]) {
        var c = tripDetailCache[t.tripId];
        if (tripDetailCur && tripDetailCur.trip && tripDetailCur.trip.tripId === t.tripId) {
            tripDetailCur.data = c;
            fillTripDetailUI(t, c);
        }
        return;
    }
    var hasCred = false;
    try { hasCred = uspApi.available(); } catch (e0) {}
    if (!hasCred) { setTxt(ui.txtTdStatus, "USP 凭据不可用，无法读取完整轨迹"); return; }
    var myReq = ++tripDetailReq;
    try { ui.btnTdRefresh.setEnabled(false); } catch (e1) {}
    setTxt(ui.txtTdStatus, "正在读取完整轨迹…");
    threads.start(function () {
        var r = null;
        try {
            appLog("行程", "读取行程详情（完整轨迹）…");
            r = uspApi.queryLogDetail(t.tripId, function (m) { appLog("行程", m); });
        } catch (e) { r = { ok: false, msg: "" + e }; }
        ui.run(function () {
            try { ui.btnTdRefresh.setEnabled(true); } catch (e2) {}
            if (myReq !== tripDetailReq) return;                         // 已关闭或切到别的行程
            if (!tripDetailCur || !tripDetailCur.trip || tripDetailCur.trip.tripId !== t.tripId) return;
            if (r && r.ok) {
                var d = normTripDetail(r.data);
                tripDetailCache[t.tripId] = d;
                tripDetailCur.data = d;
                setTxt(ui.txtTdStatus, "");
                fillTripDetailUI(t, d);
                appLog("行程", "行程详情已读取：轨迹点 " + d.points.length + " 个");
            } else {
                setTxt(ui.txtTdStatus, "轨迹读取失败：" + ((r && r.msg) || "未知原因"));
                appLog("行程", "行程详情读取失败：" + ((r && r.msg) || "未知原因"));
                toastS("轨迹读取失败，请看执行记录");
            }
        });
    });
}
function fillTripDetailUI(meta, detail) {
    var s = (detail && detail.stats) ? detail.stats : meta;
    var durTxt = fmtDur(s.endTime - s.startTime);
    setTxt(ui.txtTdRange, fmtTripDate(s.startTime) + " " + fmtHM(s.startTime) + " → " + fmtTripEnd(s.endTime, s.startTime) + " · " + durTxt);
    setTxt(ui.txtTdDist, fmtKm1(s.traveledDistance));
    setTxt(ui.txtTdDur, durTxt);
    setTxt(ui.txtTdAvg, (Math.round(s.avgSpeed * 10) / 10) + " km/h");
    setTxt(ui.txtTdElec, (Math.round(s.electricConsumption * 10) / 10) + " kWh/100km");
    setTxt(ui.txtTdFuel, (Math.round(s.fuelConsumption * 10) / 10) + " L/100km");
    setTxt(ui.txtTdOdo, Math.round(s.startOdometer) + " → " + Math.round(s.endOdometer) + " km");

    var pts = detail ? detail.points : null;
    if (!pts || pts.length === 0) {
        destroyTdMap();
        setVis(ui.tdMapBox, false);
        setTxt(ui.txtTdMapTip, "");
        setVis(ui.txtTdMapTip, false);
        if (detail) setTxt(ui.txtTdStatus, "该行程没有轨迹点（车辆可能未上传轨迹）");
        return;
    }
    var p0 = pts[0], p1 = pts[pts.length - 1];

    var mp = mapConfig();
    if (mp.provider === "none") {
        destroyTdMap();
        setVis(ui.tdMapBox, false);
        setTxt(ui.txtTdMapTip, "未填地图 Key：点击此处选择高德 / 百度地图查看起终点路线");
        setColor(ui.txtTdMapTip, "#2F80ED");
        setVis(ui.txtTdMapTip, true);
        return;
    }
    var sig = "td|" + meta.tripId + "|" + mp.provider + "|" + mp.key + "|" + mp.secret + "|" + (mp.styleId || "") + "|" + pts.length;
    if (sig !== tdMapSig) {
        destroyTdMap();
        tdMapSig = sig;
        setVis(ui.tdMapBox, true);
        tdMapWv = mountMapWebView(ui.tdMapBox, buildMapHtml(mp, [
            { lat: p0.lat, lng: p0.lng, title: "起点", icon: "start" },
            { lat: p1.lat, lng: p1.lng, title: "终点", icon: "end" }
        ], detail.path), mp.provider, function () {
            if (tripDetailCur && tripDetailCur.data && tripDetailCur.data.points && tripDetailCur.data.points.length) chooseMapForRoute(tripDetailCur.data.points);
        });
        if (!tdMapWv) {
            tdMapSig = "";
            setVis(ui.tdMapBox, false);
            setTxt(ui.txtTdMapTip, "内嵌地图初始化失败：点击此处选择高德 / 百度地图查看起终点路线");
            setColor(ui.txtTdMapTip, "#2F80ED");
            setVis(ui.txtTdMapTip, true);
            return;
        }
    } else {
        setVis(ui.tdMapBox, true);
    }
    // 地图下方不再显示技术说明小字（无 Key / 初始化失败时的可点击提示仍保留）
    setTxt(ui.txtTdMapTip, "");
    setVis(ui.txtTdMapTip, false);
    setColor(ui.txtTdMapTip, "#A0A6B0");
}

function refreshMapSelUI() {
    styleChip(ui.segMapNone, mapProviderSel === "none");
    styleChip(ui.segMapTencent, mapProviderSel === "tencent");
    styleChip(ui.segMapAmap, mapProviderSel === "amap");
}

function refreshAll() {
    refreshTodayPage();
    refreshCarPage();
    refreshHealthPage();
    refreshTripPage();
    refreshPlanPage();
    refreshChecks();
    refreshSettingsLog();
}

// ============================ 页面切换 ============================
function showTab(name) {
    currentTab = name;
    setVis(ui.pageToday, name === "today");
    setVis(ui.pageCar, name === "car");
    setVis(ui.pageTrip, name === "trip");
    setVis(ui.pagePlan, name === "plan");
    setColor(ui.tabTxtToday, name === "today" ? C.orange : C.sub);
    setColor(ui.tabTxtCar, name === "car" ? C.orange : C.sub);
    setColor(ui.tabTxtTrip, name === "trip" ? C.orange : C.sub);
    setColor(ui.tabTxtPlan, name === "plan" ? C.orange : C.sub);
    setTxt(ui.tabDotToday, name === "today" ? "•" : "");
    setTxt(ui.tabDotCar, name === "car" ? "•" : "");
    setTxt(ui.tabDotTrip, name === "trip" ? "•" : "");
    setTxt(ui.tabDotPlan, name === "plan" ? "•" : "");
    if (name !== "car") { try { setCar3DRendering(false); } catch (e3d) {} }
    if (name === "car") {
        refreshCarPage();
        try { ensureCar3D(); syncCar3DModel(false); setCar3DRendering(true); } catch (e3d2) {}
        scheduleAutoVehicleRefresh("进入车控页", 250);
    }
    if (name === "trip") {
        refreshTripPage();
        // 点了「行车」页签才读（只读）：首次进入或缓存超过 10 分钟时加载最近 30 天第 1 页
        var tr = state.trips || {};
        var stale = !tr.at || (new Date().getTime() - tr.at > 10 * 60000);
        if (stale && !tripBusy) runTripList(true);
    }
    if (name === "plan") { refreshPlanPage(); refreshChecks(); }
    if (name === "today") refreshTodayPage();
}

function fillSettingsFields() {
    try {
        ui.inpSetSigninTime.setText(settings.signinTime);
        ui.chkSetSigninWeekdays.setChecked(!!settings.signinWeekdaysOnly);
        ui.inpSetSigninJitter.setText("" + settings.signinJitter);
        ui.inpSetSigninPts.setText("" + settings.signinPoints);
        ui.inpSetShareTime.setText(settings.shareTime);
        ui.inpSetShareJitter.setText("" + settings.shareJitter);
        ui.inpSetSharePts.setText("" + settings.sharePoints);
        ui.chkShareLink.setChecked(settings.shareChannel !== "poster");
        ui.chkSharePoster.setChecked(settings.shareChannel === "poster");
        ui.chkSetBack.setChecked(!!settings.backToPrevApp);
        ui.chkSetCapsule.setChecked(!!settings.showCapsule);
        mapProviderSel = (settings.mapProvider === "tencent" || settings.mapProvider === "amap") ? settings.mapProvider : "none";
        ui.inpMapKey.setText("" + (settings.mapKey || ""));
        ui.inpMapSecret.setText("" + (settings.mapSecret || ""));
        ui.inpMapStyle.setText("" + (settings.mapStyleId || ""));
        refreshMapSelUI();
        ui.txtSetDataDir.setText("数据目录：" + DATA_DIR);
        ui.txtVersion.setText("领克助手 v" + APP_VERSION + " · 接口直发");
        refreshLoginSettings();
        refreshApiSettings();
    } catch (e) {}
}

// 设置页「接口凭据」卡片：把两个到期时间写清楚（访问令牌 / 登录凭证）
function refreshApiSettings() {
    try {
        var s;
        try { api.reload(); s = api.status(); } catch (e0) { s = { available: false }; }
        if (!s.available) {
            setTxt(ui.txtApiSetState, "未配置"); setColor(ui.txtApiSetState, C.red);
            setTxt(ui.txtApiSetToken, "访问令牌：—");
            setTxt(ui.txtApiSetRefresh, "登录凭证：—（请在上方「账号登录」用手机号 + 短信验证码登录一次）");
            setTxt(ui.txtApiSetNote, "凭据文件：" + (DATA_DIR + "/api_creds.json") + "\n· 应用级密钥已随应用内置；没有登录凭证时，签到 / 分享自动回退为无障碍模拟点击。");
            return;
        }
        var soon = (s.daysLeft !== null && s.daysLeft <= 3);
        if (s.expired) { setTxt(ui.txtApiSetState, "已过期 · 需重新登录"); setColor(ui.txtApiSetState, C.red); }
        else if (soon) { setTxt(ui.txtApiSetState, "即将到期" + (s.daysLeft !== null ? " · 剩 " + s.daysLeft + " 天" : "")); setColor(ui.txtApiSetState, C.amber); }
        else { setTxt(ui.txtApiSetState, "有效" + (s.daysLeft !== null ? " · 剩 " + s.daysLeft + " 天" : "")); setColor(ui.txtApiSetState, C.green); }
        setTxt(ui.txtApiSetToken, "访问令牌（约 30 分钟）：至 " + (s.tokenExpireStr || "?") + "；到期用 refreshToken 自动续期，不弹滑块、不发短信、不顶号。");
        setTxt(ui.txtApiSetRefresh, "登录凭证 refreshToken：至 " + (s.refreshExpireStr || "?")
            + (s.expired ? "（已过期：连续 30 天未续期，请在本页「账号登录」重新获取验证码登录）" : "\n· 名义有效期约 30 天，实测每次自动续期会把到期时间再顺延 ≈30 天；只要 30 天内续期过（每天签到即会续期）就一直有效，无需重新登录。"));
        setTxt(ui.txtApiSetNote, "凭据文件：" + s.filePath + "\n· 续期不顶号；但在手机领克 APP 上重新登录可能把这份凭证顶失效（单会话），届时需重新登录一次。\n· 只在本机保存，不要发给别人。");
    } catch (e) {}
}

// ============================ 账号登录（设置页「账号登录」卡片） ============================
var loginBusy = false;
var loginPending = null;   // { mobile, deviceId, smsSent }
var gtWv = null;
var vinFetchBusy = false;
var autoVinTried = false;

// 登录后自动从账号获取绑定车辆并保存 VIN（无需手动填写）；只读查询，不打印 VIN 原文
function autoFetchVin(fromUser) {
    if (vinFetchBusy) return;
    if (!api.available()) {
        if (fromUser) { try { toast("请先登录账号"); } catch (e0) {} }
        return;
    }
    vinFetchBusy = true;
    if (fromUser) { try { setTxt(ui.txtLoginVinInfo, "正在从账号获取车辆…"); } catch (e1) {} }
    threads.start(function () {
        var r = null;
        try { r = api.fetchVehicles({ onLog: function (m) { try { appLog("登录", m); } catch (eL) {} } }); }
        catch (e) { r = { ok: false, msg: "" + e }; }
        if (!r || !r.ok) {
            var msg = (r && r.msg) || "获取车辆失败";
            try { appLog("登录", "自动获取车辆失败：" + msg); } catch (eL2) {}
            ui.run(function () {
                vinFetchBusy = false;
                refreshLoginSettings();
                if (fromUser) {
                    setTxt(ui.txtLoginMsg, "获取车辆失败：" + msg);
                    try { toast("获取车辆失败：" + msg); } catch (eT) {}
                }
            });
            return;
        }
        var list = r.vehicles || [];
        var cur = "";
        try { cur = uspApi.getVin(); } catch (e2) {}
        var pick = null;
        for (var i = 0; i < list.length; i++) { if (cur && list[i].vin === cur) { pick = list[i]; break; } }
        if (!pick) for (var j = 0; j < list.length; j++) { if (list[j].defaultCarFlag) { pick = list[j]; break; } }
        if (!pick) pick = list[0];
        if (!pick || !pick.vin) {
            vinFetchBusy = false;
            try { appLog("登录", "自动获取车辆失败：返回列表为空"); } catch (eL3) {}
            ui.run(function () { refreshLoginSettings(); });
            return;
        }
        var vr = null;
        try { vr = uspApi.saveVin(pick.vin); } catch (e3) { vr = { ok: false, msg: "" + e3 }; }
        var tail = pick.vin.slice(-4);
        var label = (pick.modelName || pick.modelCode || "车辆");
        var note = (vr && vr.ok)
            ? ("已自动获取车辆：" + label + "（尾号 " + tail + (list.length > 1 ? "，账号共 " + list.length + " 辆" : "") + "）")
            : ("VIN 保存失败：" + ((vr && vr.msg) || ""));
        try { appLog("登录", "账号绑定车辆：" + label + " 尾号 " + tail + "，共 " + list.length + " 辆" + (vr && vr.ok ? "，VIN 已保存" : "")); } catch (eL4) {}
        ui.run(function () {
            vinFetchBusy = false;
            refreshLoginSettings();
            try { setTxt(ui.txtLoginMsg, note); } catch (eS) {}
            if (fromUser) { try { toast(note); } catch (eT2) {} }
            try { refreshCarPage(); } catch (eC) {}
            try { refreshApiUI(); } catch (eA) {}
        });
    });
}

function maskPhoneStr(p) {
    var m = "" + p;
    return m.length >= 7 ? (m.substring(0, 3) + "****" + m.substring(m.length - 4)) : m;
}

function refreshLoginSettings() {
    try {
        var st;
        try { api.reload(); st = api.status(); } catch (e0) { st = { available: false }; }
        var logged = !!(st && st.available && !st.expired);
        if (!st || !st.available) {
            setTxt(ui.txtLoginState, "未登录"); setColor(ui.txtLoginState, C.gray);
            setTxt(ui.txtLoginInfo, "输入领克 APP 手机号 → 获取验证码 → 完成滑块 → 填短信验证码登录；登录后签到 / 分享 / 积分走接口直调（不亮屏）。");
        } else if (st.expired) {
            setTxt(ui.txtLoginState, "登录已过期"); setColor(ui.txtLoginState, C.red);
            setTxt(ui.txtLoginInfo, "登录凭证已于 " + (st.refreshExpireStr || "?") + " 到期，请重新获取验证码登录。");
        } else {
            setTxt(ui.txtLoginState, "已登录" + (st.daysLeft !== null && st.daysLeft !== undefined ? " · 剩 " + st.daysLeft + " 天" : ""));
            setColor(ui.txtLoginState, C.green);
            setTxt(ui.txtLoginInfo, (st.mobileMask ? ("账号 " + st.mobileMask + " · ") : "")
                + "登录凭证至 " + (st.refreshExpireStr || "?") + "；到期自动续期，无需重复登录。");
        }
        setVis(ui.btnLoginLogout, !!(st && st.available));
        var vin = "";
        try { vin = uspApi.getVin(); } catch (e1) { vin = ""; }
        if (vin) setTxt(ui.txtLoginVinInfo, "尾号 " + vin.slice(-4) + " · 已随账号自动获取");
        else if (logged) setTxt(ui.txtLoginVinInfo, "尚未获取到车辆，点右侧「重新获取」");
        else setTxt(ui.txtLoginVinInfo, "登录后自动获取账号绑定车辆，无需手动填写");
        if (logged && !vin && !vinFetchBusy && !autoVinTried) { autoVinTried = true; autoFetchVin(false); }
        if (logged) setTxt(ui.txtLoginMsg, "");
    } catch (e) {}
}

function buildGeetestHtml(captchaId, apiServer) {
    var base = ("" + apiServer).replace(/\/+$/, "");
    if (!/^https?:\/\//.test(base)) base = "https://" + base;
    var host = base.replace(/^https?:\/\//, "");
    var sdk = base + "/www/gt4.js";
    var cfg = JSON.stringify({ captchaId: "" + captchaId, apiServers: [host], protocol: "https://" });
    var parts = [];
    parts.push('<!DOCTYPE html><html lang="zh-CN"><head><meta charset="utf-8" />');
    parts.push('<meta name="viewport" content="width=device-width,initial-scale=1.0,maximum-scale=1.0,user-scalable=no" />');
    parts.push('<style>html,body{margin:0;padding:0;background:#fff;font-family:-apple-system,"PingFang SC",sans-serif;}#tip{padding:10px 14px 4px;color:#5D6470;font-size:13px;}#captcha-box{padding:10px 12px 14px;min-height:180px;}#err{display:none;padding:12px 14px;color:#D64545;font-size:13px;}#reopen{display:none;padding:14px;}#reopen button{padding:10px 18px;border:0;border-radius:8px;background:#1F6FEB;color:#fff;font-size:14px;}</style>');
    parts.push('<script src="' + sdk + '"><\/script></head><body>');
    parts.push('<div id="tip">请拖动滑块完成安全验证</div>');
    parts.push('<div id="captcha-box"></div>');
    parts.push('<div id="reopen"><button onclick="try{window.__gtCaptcha.showBox();this.parentNode.style.display=\'none\';}catch(e){}">重新打开滑块验证</button></div>');
    parts.push('<div id="err"></div>');
    parts.push('<script>');
    parts.push('var geetestConfig = ' + cfg + '; console.log("[gt] CFG "+JSON.stringify(geetestConfig));');
    parts.push('function gtErr(m){ try{ var e=document.getElementById("err"); e.style.display="block"; e.textContent=m; console.log("[gt] ERR "+m); }catch(x){} }');
    parts.push('window.onerror=function(m,src,line,col){ gtErr("页面脚本错误："+m+" @"+(src||"").split("/").pop()+":"+line+":"+col); };');
    parts.push('function onGtReady(captchaObj){');
    parts.push('  captchaObj.onSuccess(function(){ try{ var r=captchaObj.getValidate(); var payload={lotNumber:r.lot_number,captchaOutput:r.captcha_output,passToken:r.pass_token,genTime:r.gen_time,scene:"mobileLoginSendsms"}; console.log("[gt] OK "+JSON.stringify(payload)); }catch(e){ gtErr("读取验证结果失败："+e); } });');
    parts.push('  captchaObj.onError(function(){ gtErr("滑块加载或验证出错，请取消后重试"); });');
    parts.push('  captchaObj.onClose(function(){ try{ document.getElementById("reopen").style.display="block"; }catch(e){} });');
    parts.push('  window.__gtCaptcha=captchaObj;');
    parts.push('  captchaObj.appendTo("#captcha-box");');
    parts.push('  captchaObj.showBox();');
    parts.push('}');
    parts.push('if(typeof initGeetest==="function"){ try{ initGeetest(geetestConfig,onGtReady); }catch(e){ gtErr("初始化滑块失败："+e); } } else { gtErr("滑块 SDK 加载失败，请检查网络后重试"); }');
    parts.push('<\/script></body></html>');
    return parts.join("");
}

function hideLoginKeyboard() {
    try {
        var imm = context.getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
        imm.hideSoftInputFromWindow(ui.inpLoginMobile.getWindowToken(), 0);
        try { ui.inpLoginMobile.clearFocus(); } catch (e1) {}
        try { ui.inpLoginCode.clearFocus(); } catch (e2) {}
    } catch (e0) {}
}

function hideGtOverlay() {
    try { setVis(ui.gtLayer, false); } catch (e0) {}
    try { if (gtWv) { gtWv.stopLoading(); try { gtWv.loadUrl("about:blank"); } catch (e1) {} } } catch (e2) {}
    try { ui.gtBox.removeAllViews(); } catch (e3) {}
    gtWv = null;
}

// 滑块验证浮层：WebView 加载极验 H5，成功后 console.log("[gt] OK {...}") 回传原生
function showGtOverlay(r) {
    try {
        hideGtOverlay();
        var ctx = uiCtx();
        var wv = new android.webkit.WebView(ctx);
        var st = wv.getSettings();
        st.setJavaScriptEnabled(true);
        st.setDomStorageEnabled(true);
        try { wv.setBackgroundColor(colors.parseColor("#FFFFFF")); } catch (e2) {}
        wv.setWebChromeClient(new JavaAdapter(android.webkit.WebChromeClient, {
            onConsoleMessage: function (cm) {
                try {
                    var m = "" + cm.message();
                    if (m.indexOf("[gt] OK ") === 0) {
                        var js = m.substring(8);
                        ui.run(function () { handleGtSuccess(js); });
                    } else if (m.indexOf("[gt] ERR ") === 0) {
                        var err = m.substring(9);
                        try { appLog("登录", "滑块页面提示：" + err); } catch (eL) {}
                        ui.run(function () { setTxt(ui.txtGtHint, "滑块出错：" + err + "（点右上角取消后重试）"); });
                    } else if (m.indexOf("[gt]") === 0) {
                        try { appLog("登录", "滑块控制台：" + m.substring(0, 160)); } catch (eL2) {}
                    }
                } catch (eC) {}
                return true;
            }
        }));
        wv.setWebViewClient(new JavaAdapter(android.webkit.WebViewClient, {
            onReceivedError: function (view, reqOrCode, desc) {
                try {
                    var d = (typeof reqOrCode === "number") ? ("" + desc) : ("" + (reqOrCode && reqOrCode.getUrl ? reqOrCode.getUrl() : ""));
                    if (d.indexOf("favicon.ico") >= 0) return;
                    appLog("登录", "滑块页面加载出错：" + d);
                } catch (eE) {}
            }
        }));
        ui.gtBox.addView(wv, new android.view.ViewGroup.LayoutParams(-1, -1));
        gtWv = wv;
        hideLoginKeyboard();
        setTxt(ui.txtGtHint, "拖动滑块完成验证，通过后会自动发送短信验证码");
        setVis(ui.gtLayer, true);
        var base = ("" + (r.apiServer || "https://captcha4.geely.com")).replace(/\/+$/, "");
        if (!/^https?:\/\//.test(base)) base = "https://" + base;
        wv.loadDataWithBaseURL(base + "/", buildGeetestHtml(r.captchaId, r.apiServer), "text/html", "utf-8", null);
    } catch (e) {
        try { appLog("登录", "打开滑块失败：" + e); } catch (eL) {}
        hideGtOverlay();
        toastS("无法打开滑块验证：" + e);
    }
}

function handleGtSuccess(js) {
    if (!loginPending || !loginPending.deviceId) { hideGtOverlay(); return; }
    var gt;
    try { gt = JSON.parse(js); } catch (e) {
        setTxt(ui.txtGtHint, "验证结果解析失败，请取消后重试");
        return;
    }
    var pend = { mobile: loginPending.mobile, deviceId: loginPending.deviceId };
    hideGtOverlay();
    loginBusy = true;
    setTxt(ui.txtLoginSend, "发送中…");
    setTxt(ui.txtLoginMsg, "滑块验证通过，正在校验并发送短信验证码…");
    try { appLog("登录", "滑块验证通过，正在校验…"); } catch (eL) {}
    threads.start(function () {
        var failMsg = "";
        try {
            var r1 = api.loginValidateGeetest(pend.deviceId, gt);
            if (!r1 || !r1.ok) {
                failMsg = (r1 && r1.msg) || "滑块校验失败";
            } else {
                var r2 = api.loginSendSms(pend.deviceId, pend.mobile, r1.certifyId);
                if (!r2 || !r2.ok) {
                    failMsg = (r2 && r2.msg) || "发送短信失败";
                } else {
                    loginPending = { mobile: pend.mobile, deviceId: pend.deviceId, smsSent: true };
                    try { appLog("登录", "短信验证码已发送到 " + maskPhoneStr(pend.mobile)); } catch (eLog) {}
                    ui.run(function () {
                        loginBusy = false;
                        setTxt(ui.txtLoginSend, "重新获取");
                        setTxt(ui.txtLoginMsg, "验证码已发送到 " + maskPhoneStr(pend.mobile) + "，请输入短信验证码后点「登录」");
                        try { toast("验证码已发送"); } catch (eT) {}
                        try { ui.inpLoginCode.requestFocus(); } catch (eF) {}
                    });
                    return;
                }
            }
        } catch (e) { failMsg = "" + e; }
        try { appLog("登录", "获取验证码失败：" + failMsg); } catch (eLog2) {}
        ui.run(function () {
            loginBusy = false;
            setTxt(ui.txtLoginSend, "获取验证码");
            setTxt(ui.txtLoginMsg, "获取验证码失败：" + failMsg);
            try { toast("获取验证码失败"); } catch (eT) {}
        });
    });
}

ui.btnGtCancel.on("click", function () {
    if (loginBusy) { try { toast("正在发送验证码，请稍候"); } catch (e) {} return; }
    hideGtOverlay();
    loginPending = null;
    setTxt(ui.txtLoginSend, "获取验证码");
    setTxt(ui.txtLoginMsg, "已取消安全验证");
});

ui.btnLoginSend.on("click", function () {
    if (loginBusy) { try { toast("正在处理中，请稍候"); } catch (e) {} return; }
    var mobile = ("" + ui.inpLoginMobile.text()).replace(/\s+/g, "");
    if (!/^1\d{10}$/.test(mobile)) { try { toast("请输入 11 位手机号"); } catch (eM) {} return; }
    loginBusy = true;
    loginPending = null;
    setTxt(ui.txtLoginSend, "获取中…");
    setTxt(ui.txtLoginMsg, "正在获取滑块验证配置…");
    try { appLog("登录", "请求滑块验证配置…"); } catch (eL) {}
    threads.start(function () {
        var r = null;
        try {
            var dev = api.newDeviceId();
            r = api.loginSecurityConfig(dev);
            if (r && r.ok) {
                loginPending = { mobile: mobile, deviceId: dev };
                ui.run(function () {
                    loginBusy = false;
                    setTxt(ui.txtLoginSend, "获取验证码");
                    showGtOverlay(r);
                });
                return;
            }
        } catch (e) { r = { ok: false, msg: "" + e }; }
        var msg = (r && r.msg) || "未知错误";
        try { appLog("登录", "获取滑块配置失败：" + msg); } catch (eL2) {}
        ui.run(function () {
            loginBusy = false;
            setTxt(ui.txtLoginSend, "获取验证码");
            setTxt(ui.txtLoginMsg, "获取滑块配置失败：" + msg);
            try { toast("获取验证码失败"); } catch (eT) {}
        });
    });
});

ui.btnLoginSubmit.on("click", function () {
    if (loginBusy) { try { toast("正在处理中，请稍候"); } catch (e) {} return; }
    var mobile = ("" + ui.inpLoginMobile.text()).replace(/\s+/g, "");
    var code = ("" + ui.inpLoginCode.text()).replace(/\s+/g, "");
    if (!/^1\d{10}$/.test(mobile)) { try { toast("请输入 11 位手机号"); } catch (eM) {} return; }
    if (!/^\d{4,8}$/.test(code)) { try { toast("请输入短信验证码"); } catch (eC) {} return; }
    if (!loginPending || !loginPending.smsSent || loginPending.mobile !== mobile) {
        try { toast("请先点「获取验证码」并完成滑块验证"); } catch (eP) {}
        return;
    }
    var dev = loginPending.deviceId;
    loginBusy = true;
    setTxt(ui.txtLoginMsg, "正在登录…");
    threads.start(function () {
        var r;
        try { r = api.loginByMobileCode(dev, mobile, code); } catch (e) { r = { ok: false, msg: "" + e }; }
        if (!r || !r.ok) {
            var msg = (r && r.msg) || "登录失败";
            try { appLog("登录", "登录失败：" + msg); } catch (eL) {}
            ui.run(function () {
                loginBusy = false;
                setTxt(ui.txtLoginMsg, "登录失败：" + msg);
                try { toast("登录失败，请检查验证码"); } catch (eT) {}
            });
            return;
        }
        try { appLog("登录", "登录成功：登录凭证至 " + (r.refreshExpireStr || "?")); } catch (eLog) {}
        var doneMsg = "登录成功 · 登录凭证至 " + (r.refreshExpireStr || "?") + "，正在自动获取车辆…";
        ui.run(function () {
            loginBusy = false;
            loginPending = null;
            autoVinTried = true;
            try { ui.inpLoginCode.setText(""); } catch (eC) {}
            setTxt(ui.txtLoginSend, "获取验证码");
            try { toast("登录成功"); } catch (eT) {}
            refreshLoginSettings();
            setTxt(ui.txtLoginMsg, doneMsg);
            refreshApiSettings();
            refreshApiUI();
            autoFetchVin(true);
        });
    });
});

ui.btnLoginFetchVin.on("click", function () {
    if (vinFetchBusy) { try { toast("正在获取车辆，请稍候"); } catch (e0) {} return; }
    autoFetchVin(true);
});

ui.btnLoginLogout.on("click", function () {
    confirmWrite("确认退出登录？", "将清除本机保存的登录凭证（token / refreshToken / deviceId）和自动获取的车辆 VIN，不会影响领克 APP 账号；退出后需重新用手机号 + 短信验证码登录。", function () {
        try { api.logout(); } catch (e0) {}
        try { uspApi.clearVin(); } catch (eV) {}
        loginPending = null;
        autoVinTried = false;
        try { appLog("登录", "已退出登录，已清除本机个人凭证与 VIN"); } catch (eL) {}
        try { toast("已退出登录"); } catch (eT) {}
        refreshLoginSettings();
        setTxt(ui.txtLoginMsg, "已退出登录，本机凭证已清除");
        refreshApiSettings();
        refreshApiUI();
        refreshTodayPage();
        refreshCarPage();
    });
});

function showSettingsPage(open) {
    settingsOpen = !!open;
    setVis(ui.mainRoot, !open);
    setVis(ui.pageSettings, open);
    if (open) { fillSettingsFields(); refreshSettingsLog(); }
    try { setCar3DRendering(!open && currentTab === "car"); } catch (e3d) {}
}

// ============================ 编辑预约页 ============================
function openEditor(idx) {
    editIdx = idx;
    if (idx >= 0 && settings.schedules[idx]) {
        var s = settings.schedules[idx];
        draft = { time: s.time, temp: s.temp, days: s.days.slice(), seat: s.seat, wheel: !!s.wheel, enabled: s.enabled };
    } else {
        draft = { time: "07:45", temp: 24, days: [1, 2, 3, 4, 5], seat: 0, wheel: false, enabled: true };
    }
    setVis(ui.mainRoot, false);
    setVis(ui.pageEdit, true);
    renderEditor();
}

function closeEditor() {
    setVis(ui.pageEdit, false);
    setVis(ui.mainRoot, true);
    refreshAll();
}

function renderEditor() {
    var p = parseTime(draft.time) || { h: 7, m: 45 };
    setTxt(ui.edHour, pad2(p.h));
    setTxt(ui.edMin, pad2(p.m));
    setTxt(ui.edTemp, draft.temp + "°C");
    for (var i = 0; i < 7; i++) styleChip(ED_DAY_VIEWS[i], draft.days.indexOf(DAY_ORDER[i]) >= 0);
    setTxt(ui.edSeat, draft.seat > 0 ? "开（15分钟后自动关）" : "关");
    setColor(ui.edSeat, draft.seat > 0 ? C.orange : C.sub);
    setTxt(ui.edWheel, draft.wheel ? "开" : "关");
    setColor(ui.edWheel, draft.wheel ? C.orange : C.sub);
    setTxt(ui.txtEdTitle, editIdx < 0 ? "新增预约" : "编辑预约");
    setVis(ui.btnEdDelete, editIdx >= 0);
}

function draftAdjustTime(dh, dm) {
    var p = parseTime(draft.time) || { h: 7, m: 45 };
    var total = (p.h * 60 + p.m + dh * 60 + dm + 1440 * 2) % 1440;
    draft.time = pad2(Math.floor(total / 60)) + ":" + pad2(total % 60);
    renderEditor();
}

function draftToggleDay(idx) {
    var day = DAY_ORDER[idx];
    var at = draft.days.indexOf(day);
    if (at >= 0) draft.days.splice(at, 1);
    else draft.days.push(day);
    renderEditor();
}

function saveDraft() {
    if (draft.days.length === 0) { toast("至少选择一天"); return; }
    if (editIdx < 0) {
        if (settings.schedules.length >= CFG.maxSchedules) { toast("最多 3 条预约"); return; }
        settings.schedules.push({
            id: "s" + new Date().getTime(),
            enabled: draft.enabled,
            time: draft.time, temp: draft.temp, days: draft.days.slice(),
            seat: draft.seat, wheel: !!draft.wheel
        });
    } else if (settings.schedules[editIdx]) {
        var s = settings.schedules[editIdx];
        s.time = draft.time; s.temp = draft.temp; s.days = draft.days.slice();
        s.seat = draft.seat; s.wheel = !!draft.wheel;
    }
    saveSettings();
    closeEditor();
    toast("已保存");
}

// ============================ 悬浮进度胶囊 ============================
var capsuleWin = null;

function isPackagedHost() {
    try { return ("" + context.getPackageName()).indexOf("autojs") < 0; } catch (e) { return false; }
}

function showCapsule(text) {
    if (!settings.showCapsule) return;
    // 打包版（独立 APK）里 floaty.rawWindow 会卡住主线程导致 ANR，改用 toast 提示
    if (isPackagedHost()) {
        ui.run(function () { try { toast("" + text); } catch (e) {} });
        return;
    }
    ui.run(function () {
        try {
            if (!capsuleWin) {
                capsuleWin = floaty.rawWindow(
                    <frame w="auto" h="auto">
                        <card cardCornerRadius="18dp" cardElevation="0dp" cardBackgroundColor="#17202A">
                            <text id="capTxt" text="" textSize="12sp" textColor="#FFFFFF" paddingLeft="14dp" paddingRight="14dp" paddingTop="7dp" paddingBottom="7dp" />
                        </card>
                    </frame>
                );
                capsuleWin.setTouchable(false);
                var x = Math.floor((device.width - 220) / 2);
                if (x < 30) x = 30;
                capsuleWin.setPosition(x, Math.floor(device.height * 0.12));
            }
            capsuleWin.capTxt.setText("" + text);
        } catch (e) {}
    });
}

function hideCapsule() {
    ui.run(function () {
        try {
            if (capsuleWin) {
                capsuleWin.close();
                capsuleWin = null;
            }
        } catch (e) {}
    });
}

// ============================ 按钮忙碌状态 ============================
function setBusyUI(b) {
    try {
        ui.btnSignin.setEnabled(!b);
        ui.btnShare.setEnabled(!b);
        ui.btnCarRefresh.setEnabled(!b);
        ui.btnAcToggle.setEnabled(!b);
        ui.btnAirPurify.setEnabled(!b);
        ui.btnAcTempMinus.setEnabled(!b);
        ui.btnAcTempPlus.setEnabled(!b);
        ui.btnRapidCool.setEnabled(!b);
        ui.btnRapidHeat.setEnabled(!b);
        ui.btnAcToggle.setAlpha(b ? 0.45 : 1);
        ui.btnAirPurify.setAlpha(b ? 0.45 : 1);
        ui.btnAcTempMinus.setAlpha(b ? 0.45 : 1);
        ui.btnAcTempPlus.setAlpha(b ? 0.45 : 1);
        ui.btnRapidCool.setAlpha(b ? 0.45 : 1);
        ui.btnRapidHeat.setAlpha(b ? 0.45 : 1);
        ui.btnSignin.setText(b ? "执行中…" : "立即签到");
        ui.btnShare.setText(b ? "执行中…" : "立即分享");
        ui.txtCarRefresh.setText(b ? "读取中…" : "读取");
        ui.btnHealthRefresh.setEnabled(!b);
        ui.btnHealthBack.setEnabled(!b);
        ui.btnHealthRefresh.setText(b ? "读取中…" : "重新读取");
    } catch (e) {}
}

// ============================ 任务执行（全部手动触发） ============================
function runSigninTask() {
    appLog("签到", "开始签到任务（手动触发）");
    var r = null;
    var ast = null;
    try { api.reload(); ast = api.status(); } catch (e0) { ast = { available: false }; }
    if (ast.available) {
        appLog("签到", "先走接口直调（不亮屏）…");
        r = api.runCheckin({ onLog: function (m) { appLog("签到", m); } });
        if (!r || !r.ok) {
            appLog("签到", "接口未成功：" + ((r && r.msg) || "未知原因") + "，改用界面模拟");
            auto.waitFor();
            r = tasks.runCheckin({ onLog: function (m) { appLog("签到", m); } });
        }
    } else {
        auto.waitFor();
        r = tasks.runCheckin({ onLog: function (m) { appLog("签到", m); } });
    }
    var today = todayStr();
    if (r && r.ok) {
        state.signinDate = today;
        state.signinAt = nowHM();
        if (state.signinPaused === today) state.signinPaused = "";
        recordSigninDay(today);
        var gain = 0;
        if (!r.already) {
            // 不做固定值记账：接口签到前后各查一次真实积分，以真实差值/接口奖励记录今日收益并更新真实积分
            if (typeof r.energyAfter === "number") {
                var diff = (typeof r.diff === "number") ? r.diff : 0;
                setPointsVerified(r.energyAfter);
                if (diff > 0) {
                    gain = diff;
                    appLog("积分", "签到完成，真实积分 +" + diff + "（" + r.energyBefore + "→" + r.energyAfter + "，接口前后核对）");
                } else if (typeof r.reward === "number" && r.reward > 0) {
                    gain = r.reward;
                    appLog("积分", "签到成功，接口返回奖励 +" + r.reward + "；积分暂未变化（" + r.energyBefore + "→" + r.energyAfter + "，可能延迟到账，稍后补拉核对）");
                } else {
                    appLog("积分", "签到成功，积分暂未变化（" + (r.energyBefore === null ? "?" : r.energyBefore) + "→" + r.energyAfter + "，可能延迟到账，稍后补拉核对）");
                }
            } else if (typeof r.reward === "number" && r.reward > 0) {
                gain = r.reward;
                appLog("积分", "签到成功，接口返回奖励 +" + r.reward + "（真实积分查询未成功，稍后补拉核对）");
            } else {
                appLog("积分", "签到成功；本次未取到积分变化（界面辅助或积分查询失败），可点「补拉积分」核对真实积分");
            }
            state.signinGain = { date: today, value: gain };
        }
        saveState();
        appLog("签到", "成功：" + (r.msg || "签到成功"));
        if (r.already) toastS("今日已签到（接口查询）");
        else toastS("签到完成" + (gain > 0 ? ("（积分 +" + gain + "）") : ""));
    } else if (r && r.status === "need_confirm") {
        state.signinPaused = today;
        saveState();
        appLog("签到", "需要你在领克APP里完成验证，验证页面已保留");
        toastS("请在领克APP里完成验证");
    } else {
        appLog("签到", "未确认成功：" + ((r && r.msg) || "未知原因"));
        toastS("签到未确认成功，请看执行记录");
    }
    return r || { ok: false, status: "failed", msg: "未知原因" };
}

function runShareTask() {
    var ch = settings.shareChannel === "poster" ? "保存海报" : "复制链接";
    appLog("分享", "开始分享任务（手动触发，渠道：" + ch + "）");
    var r = null;
    var ast = null;
    try { api.reload(); ast = api.status(); } catch (e0) { ast = { available: false }; }
    if (ast.available) {
        appLog("分享", "先走接口直调（不亮屏）…");
        r = api.runShare({ onLog: function (m) { appLog("分享", m); } });
        if (!r || !r.ok) {
            appLog("分享", "接口未成功：" + ((r && r.msg) || "未知原因") + "，改用界面模拟");
            auto.waitFor();
            r = tasks.runShare({ channel: settings.shareChannel, onLog: function (m) { appLog("分享", m); } });
        }
    } else {
        auto.waitFor();
        r = tasks.runShare({ channel: settings.shareChannel, onLog: function (m) { appLog("分享", m); } });
    }
    var today = todayStr();
    state.shareDate = today;
    state.shareAt = nowHM();
    if (r && r.ok && r.status === "confirmed") {
        state.shareStatus = "confirmed";
        state.shareMsg = r.msg || "已分享并核对通过";
        saveState();
        appLog("分享", "成功：" + state.shareMsg);
        toastS("分享已核对通过");
    } else if (r && r.ok) {
        state.shareStatus = "unverified";
        state.shareMsg = (r && r.msg) || "已分享，任务页未显示完成";
        saveState();
        appLog("分享", "已上报，积分暂未变化（记为待关注）");
        toastS("已上报，积分暂未变化");
    } else {
        state.shareStatus = "failed";
        state.shareMsg = (r && r.msg) || "分享未完成";
        saveState();
        appLog("分享", "未完成：" + state.shareMsg);
        toastS("分享未完成，请看执行记录");
    }
    if (r && r.ok) {
        // 不做固定值记账：分享接口已前后对比真实积分，有真实值就直接更新「我的积分」
        if (typeof r.energyAfter === "number") {
            setPointsVerified(r.energyAfter);
            if (r.diff > 0) appLog("积分", "分享完成，真实积分 +" + r.diff + "（" + r.energyBefore + "→" + r.energyAfter + "，接口前后核对）");
            else appLog("积分", "分享已上报，积分暂未变化（" + (r.energyBefore === null ? "?" : r.energyBefore) + "→" + r.energyAfter + "）；显示以接口核对为准");
        } else {
            appLog("积分", "分享已上报；本次未取到积分变化，可点「补拉积分」核对真实积分");
        }
    }
    return r || { ok: false, status: "failed", msg: "未知原因" };
}

function runAcTask(sched) {
    var temp = (sched && sched.temp) || 24;
    var seat = (sched && sched.seat) || 0;
    var wheel = !!(sched && sched.wheel);
    var sid = (sched && sched.id) || "";
    appLog("空调", "开始空调任务（手动触发）：目标 " + temp + "°C" + (seat > 0 ? " · 主驾座椅加热" : "") + (wheel ? " · 方向盘加热" : ""));
    var r = null;
    var viaApi = false;
    try {
        if (uspApi.available()) {
            appLog("空调", "先走接口直发（USP，不亮屏、不需要无障碍）…");
            r = uspApi.runAircon({ temp: temp, seat: seat, wheel: wheel, onLog: function (m) { appLog("空调", m); } });
            viaApi = !!(r && r.source === "usp");
            if (r && !r.ok) {
                appLog("空调", "接口未成功：" + (r.msg || "未知原因")
                    + (r.status === "blocked_in_use" ? "（车辆使用中，接口/界面都无法远控）" : "，改用界面模拟"));
            }
        }
    } catch (eAc) {
        appLog("空调", "接口异常：" + eAc + "，改用界面模拟");
        r = null;
    }
    if (!r || !r.ok) {
        if (viaApi && r && r.status === "blocked_in_use") {
            // 车辆使用中：界面模拟同样会被拒，不再空跑
        } else {
            auto.waitFor();
            r = tasks.runAircon({ temp: temp, seat: seat, wheel: wheel, onLog: function (m) { appLog("空调", m); } });
        }
    }
    var today = todayStr();
    if (r && r.ok) {
        if (sid) markRun(today, sid, "ok");
        appLog("空调", "成功：" + (r.msg || "已执行"));
        toastS("空调指令已提交");
    } else if (r && r.status === "need_confirm") {
        if (sid) markRun(today, sid, "need_confirm");
        appLog("空调", "需要你在领克APP里完成控车验证，验证页面已保留");
        toastS("请在领克APP里完成安全验证");
    } else {
        if (sid) markRun(today, sid, "failed");
        appLog("空调", "未成功：" + ((r && r.msg) || "未知原因"));
        toastS("空调未执行成功，请看执行记录");
    }
    return r || { ok: false, status: "failed", msg: "未知原因" };
}

// 手动空调开 / 关（车控页「空调」单按钮切换：按最近读取到的状态/上次成功指令决定开或关）
function runAcManualTask(on) {
    on = !!on;
    var temp = state.acTemp;
    appLog("空调", "开始手动" + (on ? ("开启空调 " + fmtAcTemp(temp)) : "关闭空调") + "（手动触发）");
    var r = null;
    try {
        if (uspApi.available()) {
            appLog("空调", "走接口直发（USP，不亮屏、不需要无障碍）…");
            r = uspApi.runAcSwitch(on, temp, function (m) { appLog("空调", m); });
        } else if (on) {
            appLog("空调", "USP 凭据不可用，回退为界面模拟");
            auto.waitFor();
            r = tasks.runAircon({ temp: temp, seat: 0, wheel: false, onLog: function (m) { appLog("空调", m); } });
        } else {
            r = { ok: false, status: "unavailable", msg: "USP 凭据不可用，无法发送关闭指令" };
        }
    } catch (e) {
        appLog("空调", "接口异常：" + e);
        r = { ok: false, status: "failed", msg: "接口异常：" + e };
    }
    if (r && r.ok) {
        // 成功后回写本地空调状态，单按钮文案立即切换（关闭时顺手清掉自动关闭计时）
        if (!state.vehicle || typeof state.vehicle !== "object") state.vehicle = {};
        state.vehicle.climateOn = on;
        state.vehicle.climateOnAt = on ? new Date().getTime() : 0;
        saveState();
        appLog("空调", "成功：" + (r.msg || "已执行"));
        toastS(on ? "空调开启指令已提交" : "空调关闭指令已提交");
    } else {
        appLog("空调", "未成功：" + ((r && r.msg) || "未知原因"));
        toastS("空调未执行成功，请看执行记录");
    }
    return r || { ok: false, status: "failed", msg: "未知原因" };
}

// 车内通风（官方 APP 的座舱通风/车内通风，airBlowerOperate：climateControl ventilations:[99]、2 档、60 秒后自动关闭；只走接口）
function runAirPurifyTask(off) {
    if (off) {
        appLog("车内通风", "开始关闭车内通风（手动触发）");
        var rOff = null;
        try {
            if (uspApi.available()) {
                appLog("车内通风", "走接口直发关闭（USP，不亮屏、不需要无障碍）…");
                rOff = uspApi.runAirBlower(false, function (m) { appLog("车内通风", m); });
            } else {
                rOff = { ok: false, status: "unavailable", msg: "USP 凭据不可用，无法关闭车内通风" };
            }
        } catch (eOff) {
            appLog("车内通风", "接口异常：" + eOff);
            rOff = { ok: false, status: "failed", msg: "接口异常：" + eOff };
        }
        if (rOff && rOff.ok) {
            appLog("车内通风", "成功：" + (rOff.msg || "已执行"));
            state.airUntil = 0;
            saveState();
            toastS("车内通风已关闭");
        } else {
            appLog("车内通风", "关闭未成功：" + ((rOff && rOff.msg) || "未知原因"));
            toastS("车内通风关闭未成功：" + ("" + ((rOff && rOff.msg) || "未知原因")).replace(/^[×xX]\s*/, "").replace(/^座舱通风关闭：/, "").substring(0, 36));
        }
        return rOff || { ok: false, status: "failed", msg: "未知原因" };
    }
    appLog("车内通风", "开始开启车内通风（官方座舱通风 airBlowerOperate，手动触发）");
    var r = null;
    try {
        if (uspApi.available()) {
            appLog("车内通风", "走接口直发（USP，不亮屏、不需要无障碍）…");
            r = uspApi.runAirBlower(true, function (m) { appLog("车内通风", m); });
        } else {
            r = { ok: false, status: "unavailable", msg: "USP 凭据不可用，无法开启车内通风" };
        }
    } catch (e) {
        appLog("车内通风", "接口异常：" + e);
        r = { ok: false, status: "failed", msg: "接口异常：" + e };
    }
    if (r && r.ok) {
        appLog("车内通风", "成功：" + (r.msg || "已执行"));
        state.airUntil = new Date().getTime() + 60000;   // 与车端约 1 分钟后自动关闭对应，供按钮激活态倒计时
        saveState();
        toastS("车内通风已开启，约 1 分钟后自动关闭");
    } else if (r && r.status === "blocked_in_use") {
        appLog("车内通风", "车端拒绝（2422 车辆正在使用中）：" + ((r && r.msg) || ""));
        toastS("车辆使用中，车端不允许远程车内通风；请锁车熄火后再试");
    } else {
        appLog("车内通风", "未成功：" + ((r && r.msg) || "未知原因"));
        toastS("车内通风未成功：" + ("" + ((r && r.msg) || "未知原因")).replace(/^[×xX]\s*/, "").replace(/^座舱通风开启：/, "").substring(0, 36));
    }
    return r || { ok: false, status: "failed", msg: "未知原因" };
}

// 急速降温 / 急速升温（组合温控接口 temperature/intelligent；只走接口，无界面回退）
function runRapidTask(mode) {
    var cooling = mode === "cool";
    var label = cooling ? "急速降温" : "急速升温";
    appLog("空调", "开始" + label + "（手动触发，组合温控接口）");
    var r = null;
    try {
        if (!uspApi.available()) {
            r = { ok: false, status: "unavailable", msg: "USP 凭据不可用，无法发送" + label };
        } else {
            appLog("空调", "走接口直发（USP temperature/intelligent，不亮屏、不需要无障碍）…");
            r = uspApi.runRapid(mode, function (m) { appLog("空调", m); });
        }
    } catch (eR) {
        appLog("空调", label + "接口异常：" + eR);
        r = { ok: false, status: "failed", msg: "接口异常：" + eR };
    }
    if (r && r.ok) {
        appLog("空调", "成功：" + (r.msg || "已执行"));
        state.rapidMode = cooling ? "cool" : "heat";
        state.rapidUntil = new Date().getTime() + 15 * 60 * 1000;   // 与车端 15 分钟自动关闭对应，供按钮激活态
        if (!state.vehicle || typeof state.vehicle !== "object") state.vehicle = {};
        state.vehicle.climateOn = true;
        state.vehicle.climateOnAt = new Date().getTime();
        saveState();
        toastS(label + "指令已提交");
    } else if (r && r.status === "need_confirm") {
        appLog("空调", "需要你在领克APP里完成控车验证");
        toastS("请在领克APP里完成安全验证");
    } else {
        appLog("空调", label + "未成功：" + ((r && r.msg) || "未知原因"));
        toastS(label + "未执行成功，请看执行记录");
    }
    return r || { ok: false, status: "failed", msg: "未知原因" };
}

// 关闭急速降温 / 急速升温：发送关闭空调（空调是组合温控的核心；座椅通风/加热等随车端 15 分钟定时自动结束）
function runRapidOffTask(mode) {
    var cooling = mode === "cool";
    var label = cooling ? "急速降温" : "急速升温";
    appLog("空调", "开始关闭" + label + "（手动触发，发送关闭空调）");
    var r = null;
    try {
        if (!uspApi.available()) {
            r = { ok: false, status: "unavailable", msg: "USP 凭据不可用，无法关闭" + label };
        } else {
            r = uspApi.runAcSwitch(false, parseFloat(state.acTemp) || 24, function (m) { appLog("空调", m); });
            r = r || { ok: false, status: "failed", msg: "未知原因" };
            r.source = "usp";
        }
    } catch (eR) {
        appLog("空调", "关闭" + label + "接口异常：" + eR);
        r = { ok: false, status: "failed", msg: "接口异常：" + eR };
    }
    if (r && r.ok) {
        state.rapidMode = "";
        state.rapidUntil = 0;
        if (!state.vehicle || typeof state.vehicle !== "object") state.vehicle = {};
        state.vehicle.climateOn = false;
        state.vehicle.climateOnAt = 0;
        saveState();
        appLog("空调", label + "已关闭（已关空调；座椅通风/加热等随车端定时自动结束）");
        toastS(label + "已关闭");
    } else {
        appLog("空调", "关闭" + label + "未成功：" + ((r && r.msg) || "未知原因"));
        toastS("关闭" + label + "未成功，请看执行记录");
    }
    return r || { ok: false, status: "failed", msg: "未知原因" };
}

function runComfortTask(extra) {
    var field = extra.field, value = extra.value;
    var label = "";
    var isVent = (field === "seatVent" || field === "passengerVent");
    var lg = isVent ? "通风" : "加热";
    if (field === "seat") label = value > 0 ? ("开启主驾座椅加热 " + value + " 档") : "关闭主驾座椅加热";
    else if (field === "passenger") label = value > 0 ? ("开启副驾座椅加热 " + value + " 档") : "关闭副驾座椅加热";
    else if (field === "wheel") label = value > 0 ? ("开启方向盘加热 " + value + " 档") : "关闭方向盘加热";
    else if (field === "seatVent") label = value > 0 ? ("开启主驾座椅通风 " + value + " 档") : "关闭主驾座椅通风";
    else if (field === "passengerVent") label = value > 0 ? ("开启副驾座椅通风 " + value + " 档") : "关闭副驾座椅通风";
    appLog(lg, "开始：" + label);
    var o = { onLog: function (m) { appLog(lg, m); } };
    if (field === "seat") o.seat = value;
    if (field === "passenger") o.passenger = value;
    if (field === "wheel") o.wheel = value;
    if (field === "seatVent") o.seatVent = value;
    if (field === "passengerVent") o.passengerVent = value;
    var r = null;
    var viaApi = false;
    try {
        if (uspApi.available()) {
            appLog(lg, "先走接口直发（USP，不亮屏、不需要无障碍）…");
            r = uspApi.runComfort(o);
            viaApi = !!(r && r.source === "usp");
            if (r && !r.ok) appLog(lg, "接口未成功：" + (r.msg || "未知原因"));
        }
    } catch (eC) {
        appLog(lg, "接口异常：" + eC);
        r = null;
    }
    if (!r || !r.ok) {
        if (viaApi && r && r.status === "blocked_in_use") {
            // 车辆使用中：界面模拟同样会被拒，不再空跑
        } else if (isVent) {
            // 座椅通风只有接口支持，不做界面回退
            r = { ok: false, status: "manual", msg: "座椅通风仅支持接口直发（" + ((r && r.msg) || "接口不可用") + "）" };
        } else if (value === 0 || value === false) {
            // 关闭动作：界面模拟只能开启、不能关闭，只有接口支持
            r = { ok: false, status: "manual", msg: "接口未成功（" + ((r && r.msg) || "凭据不可用") + "）；领克 APP 里加热只能开启、不能手动关闭" };
        } else {
            auto.waitFor();
            var oUi = { onLog: o.onLog };
            if (field === "seat") oUi.seat = value;
            if (field === "passenger") oUi.passenger = value;
            if (field === "wheel") oUi.wheel = value > 0;   // 无障碍层只支持开 / 关，不支持档位
            r = tasks.runComfort(oUi);
        }
    }
    if (r && r.ok) {
        if (!state.comfort) state.comfort = { seat: 0, passenger: 0, wheel: 0, seatVent: 0, passengerVent: 0 };
        state.comfort[field] = parseInt(value, 10) || 0;
        saveState();
        appLog(lg, "成功：" + (r.msg || "已执行"));
        toastS(isVent ? "通风指令已提交" : "加热指令已提交");
    } else if (r && r.status === "need_confirm") {
        appLog(lg, "需要你在领克APP里完成控车验证，验证页面已保留");
        toastS("请在领克APP里完成安全验证");
    } else if (r && r.status === "manual") {
        appLog(lg, r.msg || "请手动关闭");
        toastS(r.msg || "请在领克APP里手动关闭");
    } else {
        appLog(lg, "未成功：" + ((r && r.msg) || "未知原因"));
        toastS(isVent ? "通风未执行成功，请看执行记录" : "加热未执行成功，请看执行记录");
    }
    return r || { ok: false, status: "failed", msg: "未知原因" };
}

// 快捷车控：车锁 / 车窗 / 尾门 / 寻车（只走 USP 接口，无界面回退；只在用户点选并二次确认后调用）
function runCtrlTask(extra) {
    extra = extra || {};
    var label = extra.label || "车控";
    appLog("车控", "开始：" + label + "（手动触发）");
    var r = null;
    try {
        if (!uspApi.available()) {
            r = { ok: false, status: "unavailable", msg: "USP 凭据不可用，无法发送" + label };
        } else {
            appLog("车控", "走接口直发（USP " + (extra.api || "车控接口") + "，不亮屏、不需要无障碍）…");
            if (extra.kind === "lock") r = uspApi.runDoorLock(!!extra.lock, function (m) { appLog("车控", m); });
            else if (extra.kind === "trunk") r = uspApi.runTrunkOpen(function (m) { appLog("车控", m); });
            else if (extra.kind === "window") r = uspApi.runWindowCtrl(extra.target || "window", !!extra.open, function (m) { appLog("车控", m); });
            else if (extra.kind === "find") r = uspApi.runFindCar(extra.mode || "both", function (m) { appLog("车控", m); });
            else r = { ok: false, status: "bad_action", msg: "未知车控动作" };
        }
    } catch (eC) {
        appLog("车控", label + "接口异常：" + eC);
        r = { ok: false, status: "failed", msg: "接口异常：" + eC };
    }
    if (r && r.ok) {
        appLog("车控", "成功：" + (r.msg || "已执行"));
        toastS(label + "指令已提交");
    } else if (r && r.status === "blocked_in_use") {
        appLog("车控", "未成功：" + (r.msg || "车辆使用中，无法远控"));
        toastS("车辆使用中，无法远控");
    } else if (r && r.status === "need_confirm") {
        appLog("车控", "需要你在领克APP里完成控车验证");
        toastS("请在领克APP里完成安全验证");
    } else {
        appLog("车控", label + "未成功：" + ((r && r.msg) || "未知原因"));
        toastS(label + "未执行成功，请看执行记录");
    }
    return r || { ok: false, status: "failed", msg: "未知原因" };
}

// 车况读取：手动点「读取」会提示，自动刷新（进入车控页/回到前台/停留定时/车控后）静默执行、不弹提示
function runVehicleRefresh(opts) {
    var silent = !!(opts && opts.silent);
    var reason = (opts && opts.reason) ? ("" + opts.reason) : "";
    if (busy) { if (!silent) { try { toast("正在执行中，请稍候"); } catch (e) {} } return; }
    busy = true;
    setBusyUI(true);
    threads.start(function () {
        try {
            if (!silent) showCapsule("正在读取车况…");
            if (!uspApi.available()) {
                appLog("车况", "USP 凭据不可用，无法读取车况（readVehicle 读屏方式已不再用于此页）");
                if (!silent) toastS("接口凭据不可用，无法读取车况");
                return;
            }
            appLog("车况", (silent ? ("自动读取（" + reason + "，只读）…") : "走接口直查（USP，不亮屏、不需要无障碍）…"));
            var ru = uspApi.queryVehicleState({ onLog: function (m) { appLog("车况", m); } });
            if (ru && ru.ok) {
                var s = ru.summary || {};
                state.vehicle = {
                    elecRange: s.elecRange,
                    fuelRange: s.fuelRange,
                    interiorTemp: s.interiorTemp,
                    exteriorTemp: s.exteriorTemp,
                    humidity: s.humidity,
                    latitude: s.latitude,
                    longitude: s.longitude,
                    altitude: s.altitude,
                    marsCoordinates: s.marsCoordinates,
                    posCanBeTrusted: s.posCanBeTrusted,
                    carLocatorStatUploadEn: s.carLocatorStatUploadEn,
                    locationTime: s.updateTimeMs || 0,
                    climateOn: s.preClimateActive === true,
                    climateOnAt: s.preClimateActive === true ? new Date().getTime() : 0,
                    airBlowerOpen: s.airBlowerActive === true,
                    defrostOn: s.defrostActive === true,
                    health: s.health || null
                };
                state.vehicleTs = new Date().getTime();
                saveState();
                appLog("车况", "接口读取成功：电量续航 " + fmtKm(state.vehicle.elecRange)
                    + " · 油量续航 " + fmtKm(state.vehicle.fuelRange)
                    + " · 车内 " + fmtTempVal(state.vehicle.interiorTemp)
                    + " · 车外 " + fmtTempVal(state.vehicle.exteriorTemp)
                    + " · 车辆位置" + (currentCarGcj() ? "已获取" : "未获取"));
                if (!silent) toastS("车况已更新");
            } else {
                appLog("车况", "读取失败：" + ((ru && ru.msg) || "未知原因"));
                if (!silent) toastS("读取失败，请看执行记录");
            }
        } catch (err) {
            appLog("系统", "读取车况异常：" + err);
        } finally {
            if (!silent) hideCapsule();
            busy = false;
            ui.run(function () { setBusyUI(false); refreshAll(); });
        }
    });
}

// ---- 车况自动刷新（只读）：参考领克 APP 的刷新时机（进入车控页 / 回到前台 / 停留期间 / 车控指令完成后）----
var VEH_AUTO_STALE_MS = 60000;      // 数据超过 60 秒视为过期
var vehAutoLastTry = 0;
function autoVehicleRefresh(reason, force) {
    try {
        if (busy || settingsOpen) return false;
        if (currentTab !== "car") return false;
        var now = new Date().getTime();
        if (!force && (now - (parseInt(state.vehicleTs, 10) || 0) < VEH_AUTO_STALE_MS)) return false;
        if (now - vehAutoLastTry < 15000) return false;   // 避免连续触发
        var ok = false;
        try { ok = uspApi.available(); } catch (eA) { ok = false; }
        if (!ok) return false;
        vehAutoLastTry = now;
        runVehicleRefresh({ silent: true, reason: reason || "自动刷新" });
        return true;
    } catch (e) { return false; }
}
function scheduleAutoVehicleRefresh(reason, delayMs, force) {
    try {
        setTimeout(function () {
            if (currentTab === "car") autoVehicleRefresh(reason, !!force);
        }, delayMs === undefined ? 300 : delayMs);
    } catch (e) {}
}

function runSingleTask(kind, extra) {
    if (busy) { try { toast("正在执行中，请稍候"); } catch (e) {} return; }
    busy = true;
    setBusyUI(true);
    var wasCtrl = (kind === "ac" || kind === "ac_manual" || kind === "air_purify" || kind === "rapid" || kind === "rapid_off" || kind === "comfort" || kind === "ctrl");
    threads.start(function () {
        try {
            // 车控优先接口直发（USP，不需要解锁屏幕/无障碍）；接口不可用或未成功时各自回退界面模拟（回退前再 auto.waitFor）
            // 签到、分享先走接口直调，不需要无障碍（回退界面模拟时各自再 auto.waitFor）
            if (kind === "signin") { showCapsule("正在签到…"); runSigninTask(); }
            else if (kind === "share") { showCapsule("正在分享…"); runShareTask(); }
            else if (kind === "ac") { showCapsule("正在开空调…"); runAcTask(extra); }
            else if (kind === "ac_manual") {
                showCapsule(extra && extra.on ? "正在开启空调…" : "正在关闭空调…");
                runAcManualTask(!!(extra && extra.on));
            }
            else if (kind === "air_purify") {
                var aOff = !!(extra && extra.off);
                showCapsule(aOff ? "正在关闭车内通风…" : "正在开启车内通风…");
                runAirPurifyTask(aOff);
            }
            else if (kind === "rapid") {
                showCapsule(extra && extra.mode === "heat" ? "正在急速升温…" : "正在急速降温…");
                runRapidTask(extra && extra.mode);
            }
            else if (kind === "rapid_off") {
                showCapsule(extra && extra.mode === "heat" ? "正在关闭急速升温…" : "正在关闭急速降温…");
                runRapidOffTask(extra && extra.mode);
            }
            else if (kind === "comfort") {
                var vt = extra && (extra.field === "seatVent" || extra.field === "passengerVent");
                showCapsule(vt ? "正在调节座椅通风…" : "正在调节加热…");
                runComfortTask(extra);
            }
            else if (kind === "ctrl") { showCapsule((extra && extra.capsule) || "正在发送车控指令…"); runCtrlTask(extra); }
        } catch (err) {
            appLog("系统", "执行异常：" + err);
        } finally {
            hideCapsule();
            busy = false;
            ui.run(function () {
                setBusyUI(false); refreshAll();
                // 车控完成后自动重新读取车况（只读静默），像领克 APP 一样同步最新状态
                if (wasCtrl) scheduleAutoVehicleRefresh("车控指令完成后", 2500, true);
            });
        }
    });
}

// ============================ 手动补拉积分 ============================
// 点「补拉积分」：先经接口只读查询（不打开领克APP、不亮屏）；接口不可用或失败时，才回退打开领克APP读屏（只读，不签到不点任务）；
// 拿到后更新真实核对值并清掉之前的固定记账。
function runPointsPull() {
    if (busy) { try { toast("正在执行中，请稍候"); } catch (e) { return; } return; }
    busy = true;
    setBusyUI(true);
    threads.start(function () {
        try {
            var done = false;
            // ① 接口只读优先（不需要领克APP）
            try { api.reload(); } catch (e0) {}
            var ast = null;
            try { ast = api.status(); } catch (e1) { ast = { available: false }; }
            if (ast && ast.available) {
                showCapsule("正在补拉积分…");
                appLog("积分", "手动补拉：接口只读查询积分（不打开领克APP）…");
                var e = api.getEnergy({ onLog: function (m) { appLog("积分", m); } });
                if (e && e.ok && typeof e.point === "number") {
                    setPointsVerified(e.point);
                    appLog("积分", "补拉成功（接口只读）：真实积分 " + e.point + "；已清掉之前的固定记账");
                    toastS("积分已补拉：" + e.point);
                    done = true;
                } else {
                    appLog("积分", "接口补拉未拿到积分：" + ((e && e.msg) || "未知原因"));
                }
            } else {
                appLog("积分", "接口凭据不可用，跳过接口补拉");
            }
            // ② 接口没拿到时，才回退领克APP读屏（仅已连接无障碍时；不用 auto.waitFor() 以免跳系统设置页打断）
            if (!done) {
                var a11yOk = false;
                try { a11yOk = !!auto.service; } catch (eA) { a11yOk = false; }
                if (a11yOk) {
                    showCapsule("正在从领克APP补拉积分…");
                    appLog("积分", "改用领克APP读屏找积分（只读）…");
                    var r = null;
                    try { r = tasks.readPointsUi({ onLog: function (m) { appLog("积分", m); } }); } catch (eT) { appLog("积分", "读屏异常：" + eT); r = null; }
                    if (r && r.ok && typeof r.value === "number") {
                        setPointsVerified(r.value);
                        appLog("积分", "补拉成功（领克APP读屏）：真实积分 " + r.value + "；已清掉之前的固定记账");
                        toastS("积分已补拉：" + r.value);
                        done = true;
                    } else {
                        appLog("积分", "领克APP读屏未拿到积分：" + ((r && r.msg) || "未知原因"));
                    }
                } else {
                    appLog("积分", "无障碍服务未连接，无法回退领克APP读屏");
                }
            }
            if (!done) {
                appLog("积分", "补拉未成功：接口和读屏都没拿到");
                toastS("未补拉到积分，请看执行记录");
            }
        } catch (err) {
            appLog("积分", "补拉异常：" + err);
        } finally {
            hideCapsule();
            busy = false;
            ui.run(function () { setBusyUI(false); refreshAll(); });
        }
    });
}

// ============================ 通用对话框 ============================
function confirmBox(title, content, onOk) {
    try {
        dialogs.build({
            title: title,
            content: content,
            positiveText: "确认",
            negativeText: "取消",
            cancelable: true
        }).on("positive", function () {
            try { onOk(); } catch (e) {}
        }).on("negative", function () {}).show();
    } catch (e) {
        try { onOk(); } catch (e2) {}
    }
}

function openSystem(opts) {
    try {
        app.startActivity(opts);
    } catch (e) {
        try { toast("无法打开系统设置页，请手动前往"); } catch (e2) {}
    }
}

function comfortClick(field, value) {
    if (busy) { try { toast("正在执行中，请稍候"); } catch (e) {} return; }
    var cur = state.comfort || { seat: 0, passenger: 0, wheel: 0, seatVent: 0, passengerVent: 0 };
    var curVal = clampInt(cur[field], 0, 3, 0);
    var targetVal = clampInt(value, 0, 3, 0);
    if (curVal === targetVal) {
        if (targetVal === 0) {
            try { toast("当前已是关闭"); } catch (e2) {}
            return;
        }
        // 该功能已在这个档位（开着）：再按一次就是关闭
        targetVal = 0;
    }
    var names = { seat: "主驾座椅加热", passenger: "副驾座椅加热", wheel: "方向盘加热", seatVent: "主驾座椅通风", passengerVent: "副驾座椅通风" };
    var isVent = (field === "seatVent" || field === "passengerVent");
    var desc = (targetVal > 0 ? ("开启" + names[field] + " " + targetVal + " 档") : ("关闭" + names[field]));
    var tip;
    var offTip;
    var apiOk = false;
    try { apiOk = uspApi.available(); } catch (eA) { apiOk = false; }
    if (apiOk) {
        tip = "将通过接口直发车控指令（不需要解锁/无障碍）；遇车辆拒绝或异常会停下提示。";
        offTip = "通过接口直发关闭指令，不需要解锁屏幕。";
    } else if (isVent) {
        tip = "接口凭据不可用：座椅通风只支持接口直发，无法回退界面辅助，本次不会执行。";
        offTip = "接口凭据不可用：座椅通风关闭只支持接口直发，本次不会执行。";
    } else {
        tip = "接口凭据不可用，将回退领克APP界面辅助（需完成控车验证；档位以 APP 界面为准）；遇验证会停下等你。";
        offTip = "接口凭据不可用：领克 APP 里加热只能开启、不能手动关闭，选「关」不会执行。";
    }
    confirmBox("确认操作？", desc + "？\n" + (targetVal > 0 ? (tip + "\n开启成功后 15 分钟自动关闭。") : offTip), function () {
        runSingleTask("comfort", { field: field, value: targetVal });
    });
}

// ============================ 快捷车控（点击 → 选择动作 → 二次确认 → 接口直发） ============================
// 车锁 / 车窗 / 尾门 / 寻车都是会改动车辆的写操作：每次都必须由用户点选动作并在确认框点「确认」后才发送。
function qcBusy() {
    if (busy) { try { toast("正在执行中，请稍候"); } catch (e) {} return true; }
    return false;
}
function ctrlPick(title, items, onPick) {
    if (qcBusy()) return;
    var handled = false;
    function pick(idx) {
        if (handled) return;
        handled = true;
        var i = parseInt(idx, 10);
        if (!isNaN(i) && i >= 0) {
            try { onPick(i); } catch (e0) {}
        }
    }
    try {
        var ret = dialogs.select(title, items, function (idx) { pick(idx); });
        if (typeof ret === "number") pick(ret);
        else if (ret && typeof ret.then === "function") ret.then(function (idx) { pick(idx); });
    } catch (e) {
        try { toast("无法弹出选择框"); } catch (e2) {}
    }
}
// 写操作专用确认框：弹窗失败时绝不放行（普通 confirmBox 在异常时会直接执行，不能用于车控）
function confirmWrite(title, content, onOk) {
    try {
        dialogs.build({
            title: title,
            content: content,
            positiveText: "确认",
            negativeText: "取消",
            cancelable: true
        }).on("positive", function () {
            try { onOk(); } catch (e) {}
        }).on("negative", function () {}).show();
    } catch (e) {
        try { toast("无法弹出确认框，已取消本次操作"); } catch (e2) {}
    }
}
function ctrlConfirm(label, desc, extra) {
    confirmWrite("确认" + label + "？", desc + "\n经接口直发（USP），遇车辆拒绝或安全验证会停下提示。", function () {
        extra = extra || {};
        extra.label = label;
        runSingleTask("ctrl", extra);
    });
}
function qcLockClick() {
    ctrlPick("车锁", ["解锁车辆", "锁车"], function (i) {
        if (i === 0) {
            ctrlConfirm("解锁车辆", "将解除四门车锁；请确认车辆周围安全、钥匙随身携带。", { kind: "lock", lock: false, api: "doorControl", capsule: "正在解锁车辆…" });
        } else if (i === 1) {
            ctrlConfirm("锁车", "将锁止四门车锁；请确认车窗已关好、钥匙随身携带，不要把钥匙锁在车内。", { kind: "lock", lock: true, api: "doorControl", capsule: "正在锁车…" });
        }
    });
}
var QC_WINDOW_ACTS = [
    { label: "全部车窗开启", target: "window", open: true, capsule: "正在开启全部车窗…", desc: "将把四门车窗全部降至最低；请确认车内无儿童、宠物，车辆周围无障碍。" },
    { label: "全部车窗关闭", target: "window", open: false, capsule: "正在关闭全部车窗…", desc: "将关闭四门车窗；请确认车窗附近无人、无夹手风险。" },
    { label: "天窗开启", target: "sunroof", open: true, capsule: "正在开启天窗…", desc: "将打开天窗；请确认车顶上方无障碍物（低矮顶棚、树枝等）。" },
    { label: "天窗关闭", target: "sunroof", open: false, capsule: "正在关闭天窗…", desc: "将关闭天窗；请确认天窗轨道无人手或异物。" },
    { label: "遮阳帘开启", target: "curtain", open: true, capsule: "正在开启遮阳帘…", desc: "将打开遮阳帘；请确认轨道附近无异物。" },
    { label: "遮阳帘关闭", target: "curtain", open: false, capsule: "正在关闭遮阳帘…", desc: "将关闭遮阳帘；请确认轨道附近无异物。" },
    { label: "开启车窗透气", target: "vent", open: true, capsule: "正在开启车窗透气…", desc: "将四门车窗留缝透气（不完全打开）；适合暴晒后通风。" },
    { label: "关闭车窗透气", target: "vent", open: false, capsule: "正在关闭车窗透气…", desc: "将关闭车窗透气留缝（全部关好）。" }
];
function qcWindowClick() {
    var items = [];
    for (var i = 0; i < QC_WINDOW_ACTS.length; i++) items.push(QC_WINDOW_ACTS[i].label);
    ctrlPick("车窗", items, function (i) {
        var a = QC_WINDOW_ACTS[i];
        if (!a) return;
        ctrlConfirm(a.label, a.desc, { kind: "window", target: a.target, open: a.open, api: "windowControl", capsule: a.capsule });
    });
}
function qcTrunkClick() {
    if (qcBusy()) return;
    ctrlConfirm("打开尾门", "尾门将解锁并弹起；请确认车辆周围无障碍、尾门后方无人/物，车辆处于 P 档。", { kind: "trunk", api: "doorControl", capsule: "正在打开尾门…" });
}
var QC_FIND_ACTS = [
    { label: "寻车闪灯", mode: "flash", capsule: "正在寻车闪灯…", desc: "车辆将闪烁灯光；请确认你在车辆附近且现场环境允许。" },
    { label: "寻车鸣笛", mode: "honk", capsule: "正在寻车鸣笛…", desc: "车辆将鸣笛；请确认现场环境允许，避免打扰他人。" },
    { label: "寻车闪灯+鸣笛", mode: "both", capsule: "正在寻车闪灯+鸣笛…", desc: "车辆将同时闪灯并鸣笛；请确认现场环境允许，避免打扰他人。" }
];
function qcFindClick() {
    var items = [];
    for (var i = 0; i < QC_FIND_ACTS.length; i++) items.push(QC_FIND_ACTS[i].label);
    ctrlPick("寻车", items, function (i) {
        var a = QC_FIND_ACTS[i];
        if (!a) return;
        ctrlConfirm(a.label, a.desc, { kind: "find", mode: a.mode, api: "searchVehicleLight", capsule: a.capsule });
    });
}

// ============================ 事件绑定 ============================
ui.tabBtnToday.on("click", function () { showTab("today"); });
ui.tabBtnCar.on("click", function () { showTab("car"); });
ui.tabBtnTrip.on("click", function () { showTab("trip"); });
ui.tabBtnPlan.on("click", function () { showTab("plan"); });

// 行车页：读取 / 加载更多 / 行程详情
ui.btnTripRefresh.on("click", function () { runTripList(true); });
ui.btnTripMore.on("click", function () {
    var tr = state.trips || {};
    if ((tr.list || []).length >= (tr.total || 0)) return;
    runTripList(false);
});
ui.btnTdBack.on("click", function () { closeTripDetail(); });
ui.btnTdRefresh.on("click", function () {
    if (!tripDetailCur || !tripDetailCur.trip) return;
    var t = tripDetailCur.trip;
    delete tripDetailCache[t.tripId];
    setTxt(ui.txtTdStatus, "正在读取完整轨迹…");
    fillTripDetailUI(t, null);
    loadTripDetail(t, true);
});

ui.btnOpenSettings.on("click", function () { showSettingsPage(true); });
ui.btnSetBack.on("click", function () { showSettingsPage(false); refreshAll(); });
ui.btnPlanSettings.on("click", function () { showSettingsPage(true); });

ui.btnSetSave.on("click", function () {
    var st = parseTime("" + ui.inpSetSigninTime.text());
    if (!st) { toast("签到时间格式应为 HH:mm，例如 08:30"); return; }
    var sht = parseTime("" + ui.inpSetShareTime.text());
    if (!sht) { toast("分享时间格式应为 HH:mm，例如 12:00"); return; }
    var sj = parseInt("" + ui.inpSetSigninJitter.text(), 10);
    if (isNaN(sj) || sj < 0 || sj > 240) { toast("签到随机分钟请填 0~240 的整数"); return; }
    var shj = parseInt("" + ui.inpSetShareJitter.text(), 10);
    if (isNaN(shj) || shj < 0 || shj > 240) { toast("分享随机分钟请填 0~240 的整数"); return; }
    var sp = parseInt("" + ui.inpSetSigninPts.text(), 10);
    if (isNaN(sp) || sp < 0 || sp > 100) { toast("签到预计参考分请填 0~100 的整数"); return; }
    var shp = parseInt("" + ui.inpSetSharePts.text(), 10);
    if (isNaN(shp) || shp < 0 || shp > 100) { toast("分享预计参考分请填 0~100 的整数"); return; }
    settings.signinTime = pad2(st.h) + ":" + pad2(st.m);
    settings.signinWeekdaysOnly = ui.chkSetSigninWeekdays.isChecked();
    settings.signinJitter = sj;
    settings.signinPoints = sp;
    settings.shareTime = pad2(sht.h) + ":" + pad2(sht.m);
    settings.shareJitter = shj;
    settings.sharePoints = shp;
    settings.shareChannel = (ui.chkSharePoster.isChecked() && !ui.chkShareLink.isChecked()) ? "poster" : "link";
    settings.backToPrevApp = ui.chkSetBack.isChecked();
    settings.showCapsule = ui.chkSetCapsule.isChecked();
    // 地图 Key（只存本机 settings.json；不写日志）
    var mk = ("" + ui.inpMapKey.text()).replace(/^\s+|\s+$/g, "");
    var ms = ("" + ui.inpMapSecret.text()).replace(/^\s+|\s+$/g, "");
    var msid = ("" + ui.inpMapStyle.text()).replace(/^\s+|\s+$/g, "");
    if (mapProviderSel !== "none" && !mk) { toast("请填写地图 Key，或把地图选为「不填」"); return; }
    var mapStyleWarn = "";
    if (mapProviderSel !== "none" && msid) {
        var msNorm = normalizeMapStyle(mapProviderSel, msid);
        if (!msNorm.ok) { toast(msNorm.msg); return; }
        msid = msNorm.value;
        mapStyleWarn = msNorm.warn || "";
        ui.inpMapStyle.setText(msid);
    }
    settings.mapProvider = mapProviderSel;
    settings.mapKey = (mapProviderSel === "none") ? "" : mk;
    settings.mapSecret = (mapProviderSel === "amap") ? ms : "";
    settings.mapStyleId = (mapProviderSel === "none") ? "" : msid;
    saveSettings();
    carMapSig = ""; tdMapSig = "";   // 下次刷新按新 Key 重建内嵌地图
    showSettingsPage(false);
    refreshAll();
    toast(mapStyleWarn ? ("设置已保存。" + mapStyleWarn) : "设置已保存");
});

// 设置页：地图提供商选择
ui.segMapNone.on("click", function () { mapProviderSel = "none"; refreshMapSelUI(); });
ui.segMapTencent.on("click", function () { mapProviderSel = "tencent"; refreshMapSelUI(); });
ui.segMapAmap.on("click", function () { mapProviderSel = "amap"; refreshMapSelUI(); });

ui.chkShareLink.on("click", function () {
    ui.chkSharePoster.setChecked(false);
    ui.chkShareLink.setChecked(true);
});
ui.chkSharePoster.on("click", function () {
    ui.chkShareLink.setChecked(false);
    ui.chkSharePoster.setChecked(true);
});

// 今日页：只做自己那件事，互不连带
ui.btnSignin.on("click", function () { runSingleTask("signin"); });
ui.btnShare.on("click", function () { runSingleTask("share"); });
ui.btnPointsPull.on("click", function () { runPointsPull(); });

// 车控页
ui.btnCarRefresh.on("click", function () { runVehicleRefresh(); });
// 车辆状态卡片 → 车辆健康页（只读）
ui.cardVehStatus.on("click", function () { openHealthPage(); });
ui.btnHealthBack.on("click", function () { closeHealthPage(); });
ui.btnHealthRefresh.on("click", function () { runVehicleRefresh(); });
// 车辆状态下方快捷车控：车锁 / 车窗 / 尾门 / 寻车（选择动作 + 二次确认后才发送）
// 四个快捷车控图标已内嵌在 3D 页面底部（见 CAR3D_QC_SNIPPET），点击经 console `[qcbtn] xxx` 回调到 qcLockClick 等
// 车辆位置 / 行程详情：未配置内嵌地图或地图初始化失败时，点提示文字也能弹出高德/百度选择
bindClick(ui.txtLocTip, function () { chooseMapForPoint(currentCarGcj(), "车辆位置"); });
bindClick(ui.txtTdMapTip, function () {
    if (tripDetailCur && tripDetailCur.data && tripDetailCur.data.points && tripDetailCur.data.points.length) chooseMapForRoute(tripDetailCur.data.points);
});

function rapidClick(mode) {
    if (busy) { try { toast("正在执行中，请稍候"); } catch (e) {} return; }
    var cooling = mode === "cool";
    var label = cooling ? "急速降温" : "急速升温";
    var apiOk = false;
    try { apiOk = uspApi.available(); } catch (eA) { apiOk = false; }
    if (!apiOk) { try { toast("USP 凭据不可用，无法发送" + label); } catch (eT) {} return; }
    // 当前正处于这个急速模式（激活态）：再按一次就是关闭
    var rapidOn = (state.rapidMode === mode) && ((parseInt(state.rapidUntil, 10) || 0) > new Date().getTime());
    if (rapidOn) {
        confirmBox("确认关闭" + label + "？", "将发送关闭空调指令来结束" + label + "（座椅通风/加热等会随车端 15 分钟定时自动结束，也可在下方单独关闭）；遇车辆拒绝或安全验证会停下提示。", function () {
            runSingleTask("rapid_off", { mode: mode });
        });
        return;
    }
    var detail = cooling
        ? "将空调设为 15.5°C、开启前排座椅通风最高档与车窗透气"
        : "将空调设为 28.5°C、开启前排座椅加热最高档与方向盘加热";
    confirmBox("确认" + label + "？", detail + "，15 分钟后自动关闭。\n只在车辆停放、通风处使用；地下车库等封闭空间不要远程启动引擎。\n经接口直发（组合温控），遇车辆拒绝或安全验证会停下提示。", function () {
        runSingleTask("rapid", { mode: mode });
    });
}
ui.btnRapidCool.on("click", function () { rapidClick("cool"); });
ui.btnRapidHeat.on("click", function () { rapidClick("heat"); });

function acTempAdjust(delta) {
    if (busy) { try { toast("正在执行中，请稍候"); } catch (e) {} return; }
    var t = Math.round(((parseFloat(state.acTemp) || 24) + delta) * 2) / 2;
    if (t < 16) { t = 16; toast("最低 16°C"); }
    if (t > 30) { t = 30; toast("最高 30°C"); }
    if (t !== state.acTemp) {
        state.acTemp = t;
        saveState();
        refreshAcManualUI();
    }
}
ui.btnAcTempMinus.on("click", function () { acTempAdjust(-0.5); });
ui.btnAcTempPlus.on("click", function () { acTempAdjust(0.5); });
ui.btnAcToggle.on("click", function () {
    if (busy) { toast("正在执行中，请稍候"); return; }
    var on = acIsOnNow();
    var tipTemp = fmtAcTemp(state.acTemp);
    if (on) {
        confirmWrite("确认关闭空调？", "将通过接口直发关闭空调指令；遇车辆拒绝或安全验证会停下提示。", function () {
            runSingleTask("ac_manual", { on: false });
        });
    } else {
        confirmWrite("确认开启空调？", "将空调设为 " + tipTemp + " 并开启？\n只在车辆停放、通风处使用；地下车库等封闭空间不要远程启动引擎。经接口直发，遇车辆拒绝或安全验证会停下提示。开启后 15 分钟自动关闭。", function () {
            runSingleTask("ac_manual", { on: true });
        });
    }
});
ui.btnAirPurify.on("click", function () {
    if (busy) { toast("正在执行中，请稍候"); return; }
    // 正在通风中（60 秒激活态内）：再按一次就是关闭
    var airOn = (parseInt(state.airUntil, 10) || 0) > new Date().getTime();
    if (airOn) {
        confirmWrite("确认关闭车内通风？", "将关闭车内通风（座舱通风）；遇车辆拒绝或安全验证会停下提示。", function () {
            runSingleTask("air_purify", { off: true });
        });
        return;
    }
    // 官方限制：空调或除霜开启时不能开车内通风（座舱通风），先提示关闭
    if (acIsOnNow()) { toast("请先关闭空调后再开启车内通风"); return; }
    if (state.vehicle && state.vehicle.defrostOn === true) { toast("请先关闭除霜后再开启车内通风"); return; }
    confirmWrite("确认开启车内通风？", "将开启车内通风（领克 APP 的座舱通风换气），约 1 分钟后自动关闭。\n需先关闭空调和除霜；遇车辆拒绝或安全验证会停下提示。", function () {
        runSingleTask("air_purify", {});
    });
});

for (var segLv = 0; segLv < 4; segLv++) {
    (function (l) {
        SEG_SEAT[l].on("click", function () { comfortClick("seat", l); });
        SEG_PASS[l].on("click", function () { comfortClick("passenger", l); });
        SEG_WHEEL[l].on("click", function () { comfortClick("wheel", l); });
        SEG_VSEAT[l].on("click", function () { comfortClick("seatVent", l); });
        SEG_VPASS[l].on("click", function () { comfortClick("passengerVent", l); });
    })(segLv);
}

// 计划页：预约卡片
function bindSchedCard(i) {
    var v = S_VIEWS[i];
    v.edit.on("click", function () {
        if (!settings.schedules[i]) return;
        openEditor(i);
    });
    v.toggle.on("click", function () {
        if (!settings.schedules[i]) return;
        settings.schedules[i].enabled = !settings.schedules[i].enabled;
        saveSettings();
        refreshPlanPage();
        refreshCarPage();
        toast(settings.schedules[i].enabled ? "已启用" : "已停用");
    });
}
bindSchedCard(0);
bindSchedCard(1);
bindSchedCard(2);

ui.btnAddSched.on("click", function () {
    if (settings.schedules.length >= CFG.maxSchedules) { toast("最多 3 条预约"); return; }
    openEditor(-1);
});

// 编辑页
ui.btnEdBack.on("click", function () { closeEditor(); });
ui.btnEdSave.on("click", function () { saveDraft(); });
ui.edHourMinus.on("click", function () { draftAdjustTime(-1, 0); });
ui.edHourPlus.on("click", function () { draftAdjustTime(1, 0); });
ui.edMinMinus.on("click", function () { draftAdjustTime(0, -5); });
ui.edMinPlus.on("click", function () { draftAdjustTime(0, 5); });
ui.edTempMinus.on("click", function () {
    if (draft.temp > 16) { draft.temp--; renderEditor(); } else { toast("最低 16°C"); }
});
ui.edTempPlus.on("click", function () {
    if (draft.temp < 30) { draft.temp++; renderEditor(); } else { toast("最高 30°C"); }
});
ui.edQuickWork.on("click", function () { draft.days = [1, 2, 3, 4, 5]; renderEditor(); });
ui.edQuickWeekend.on("click", function () { draft.days = [6, 0]; renderEditor(); });
ui.edQuickAll.on("click", function () { draft.days = [1, 2, 3, 4, 5, 6, 0]; renderEditor(); });
ui.edD0.on("click", function () { draftToggleDay(0); });
ui.edD1.on("click", function () { draftToggleDay(1); });
ui.edD2.on("click", function () { draftToggleDay(2); });
ui.edD3.on("click", function () { draftToggleDay(3); });
ui.edD4.on("click", function () { draftToggleDay(4); });
ui.edD5.on("click", function () { draftToggleDay(5); });
ui.edD6.on("click", function () { draftToggleDay(6); });
ui.edSeat.on("click", function () {
    draft.seat = draft.seat > 0 ? 0 : 1;
    renderEditor();
});
ui.edWheel.on("click", function () {
    draft.wheel = !draft.wheel;
    renderEditor();
});
ui.btnEdDelete.on("click", function () {
    if (editIdx < 0 || !settings.schedules[editIdx]) return;
    confirmBox("删除这条预约？", "删除后不可恢复。", function () {
        settings.schedules.splice(editIdx, 1);
        saveSettings();
        closeEditor();
        toast("已删除");
    });
});

// 检查项
ui.btnChkA11y.on("click", function () { openSystem({ action: "android.settings.ACCESSIBILITY_SETTINGS" }); });
ui.btnChkFloat.on("click", function () {
    try { floaty.requestPermission(); } catch (e) {
        var pkg = "";
        try { pkg = context.getPackageName(); } catch (e2) {}
        openSystem({ action: "android.settings.action.MANAGE_OVERLAY_PERMISSION", data: "package:" + pkg });
    }
});
ui.btnChkBg.on("click", function () {
    var pkg = "";
    try { pkg = context.getPackageName(); } catch (e) {}
    openSystem({ action: "android.settings.APPLICATION_DETAILS_SETTINGS", data: "package:" + pkg });
});

ui.btnExportLog.on("click", function () { exportLog(); });
ui.btnClearLog.on("click", function () {
    try { files.write(LOG_FILE, ""); } catch (e) {}
    refreshSettingsLog();
    toast("记录已清空");
});

// 回到前台只刷新界面；车况过期时自动静默重读（只读），不自动执行任何任务
ui.emitter.on("resume", function () {
    try { refreshAll(); } catch (e) {}
    try { syncStatusFromApi(); } catch (e) {}
    try { if (currentTab === "car" && !settingsOpen) setCar3DRendering(true); } catch (e3d) {}
    scheduleAutoVehicleRefresh("回到前台", 400);
});
try {
    ui.emitter.on("pause", function () { try { setCar3DRendering(false); } catch (e3d) {} });
} catch (ePause) {}

// 车控页停留时：每 30 秒刷新一次「更新于…」时间文案；车况超过 60 秒则自动静默重读（只读）
try {
    setInterval(function () {
        if (busy || settingsOpen) return;
        if (currentTab === "car") ui.run(function () { try { refreshCarPage(); } catch (e) {} });
    }, 30000);
    setInterval(function () {
        if (busy || settingsOpen) return;
        if (currentTab === "car") autoVehicleRefresh("车控页停留定时");
    }, 60000);
    // 车控激活态计时：车内通风 60 秒倒计时、急速调节 15 分钟到期后恢复普通按钮（仅在有效期内每秒刷新）
    setInterval(function () {
        if (busy || settingsOpen) return;
        if (currentTab !== "car") return;
        var tNow = new Date().getTime();
        var tAir = parseInt(state.airUntil, 10) || 0;
        var tRap = parseInt(state.rapidUntil, 10) || 0;
        if ((tAir > 0 && tNow <= tAir + 2500) || (tRap > 0 && tNow <= tRap + 2500)) {
            ui.run(function () { try { refreshAcManualUI(); } catch (eA) {} });
        }
    }, 1000);
} catch (eTimer) {}

// 车控页卡片顺序：按 settings.carCardOrder 在父容器里重排（长按卡片 → 上移/下移/置顶/置底）
function applyCarCardOrder() {
    try {
        var order = normCarCardOrder(settings.carCardOrder);
        var views = { model: ui.card3d, veh: ui.cardVehStatus, loc: ui.cardLoc, ac: ui.cardAc, comfort: ui.cardComfort };
        var parent = null, firstIdx = -1;
        for (var i = 0; i < CAR_CARD_IDS.length; i++) {
            var v = views[CAR_CARD_IDS[i]];
            if (!v) continue;
            var p = v.getParent();
            if (!p) continue;
            if (!parent) parent = p;
            if (p === parent) {
                var idx = parent.indexOfChild(v);
                if (idx >= 0 && (firstIdx < 0 || idx < firstIdx)) firstIdx = idx;
            }
        }
        if (!parent || firstIdx < 0) return false;
        for (var r = 0; r < CAR_CARD_IDS.length; r++) {
            var rv = views[CAR_CARD_IDS[r]];
            if (rv && rv.getParent() === parent) parent.removeView(rv);
        }
        for (var a = 0; a < order.length; a++) {
            var av = views[order[a]];
            if (!av) continue;
            try { parent.addView(av, firstIdx + a); } catch (eAdd) { try { parent.addView(av); } catch (eAdd2) {} }
        }
        return true;
    } catch (e) { return false; }
}
var cardMenuOpen = false;
function bindLongPress(view, fn) {
    // 注意：不要用 new android.view.View.OnLongClickListener({...}) —— 本机 AutoJs6 里这种适配器返回 boolean 会崩（无法将 null 转换为 boolean）；
    // 直接传函数则正常，但一次长按会回调两次，所以用 cardMenuOpen 防止弹出两个叠在一起的菜单
    try {
        view.setOnLongClickListener(function (v) {
            if (cardMenuOpen) return true;
            try { fn(v); } catch (e) { try { appLog("卡片", "长按处理异常：" + e); } catch (eL) {} }
            return true;
        });
        return true;
    } catch (e0) { try { appLog("卡片", "绑定长按失败：" + e0); } catch (eL0) {} return false; }
}
function carCardLongPress(cardId) {
    if (busy) { try { toast("正在执行中，请稍候"); } catch (e) {} return; }
    var name = CAR_CARD_NAMES[cardId] || cardId;
    var order = normCarCardOrder(settings.carCardOrder);
    var i = order.indexOf(cardId);
    if (i < 0) return;
    var acts = [], labels = [], nexts = [];
    if (i > 0) { labels.push("上移一位"); nexts.push(moveCardOrder(order, i, i - 1)); }
    if (i < order.length - 1) { labels.push("下移一位"); nexts.push(moveCardOrder(order, i, i + 1)); }
    if (i > 0) { labels.push("移到最前"); nexts.push(moveCardOrder(order, i, 0)); }
    if (i < order.length - 1) { labels.push("移到最后"); nexts.push(moveCardOrder(order, i, order.length - 1)); }
    if (!labels.length) return;
    function apply(idx) {
        cardMenuOpen = false;
        var k = parseInt(idx, 10);
        if (isNaN(k) || k < 0 || k >= nexts.length) return;
        settings.carCardOrder = nexts[k];
        saveSettings();
        setTimeout(function () {
            try {
                var ok = applyCarCardOrder();
                try { appLog("卡片", "长按移动「" + name + "」→ " + labels[k] + "：" + (ok ? "已生效" : "未生效") + "（" + settings.carCardOrder.join(",") + "）"); } catch (eLog2) {}
                if (ok) { try { toast("「" + name + "」已" + labels[k]); } catch (eT) {} }
                else { try { toast("调整顺序失败"); } catch (eT2) {} }
            } catch (eAp) {}
        }, 150);
    }
    try {
        cardMenuOpen = true;
        var ret = dialogs.select("移动「" + name + "」", labels, function (idx) { apply(idx); });
        if (typeof ret === "number") apply(ret);
        else if (ret && typeof ret.then === "function") ret.then(function (idx) { apply(idx); });
    } catch (e) {
        cardMenuOpen = false;
        try { toast("无法弹出选择框"); } catch (e2) {}
    }
}
function moveCardOrder(order, from, to) {
    var out = order.slice();
    var item = out.splice(from, 1)[0];
    out.splice(to, 0, item);
    return out;
}
try { applyCar3DSize(); } catch (e3dSize) {}
try {
    applyCarCardOrder();
    bindLongPress(ui.card3d, function () { carCardLongPress("model"); });
    bindLongPress(ui.cardVehStatus, function () { carCardLongPress("veh"); });
    bindLongPress(ui.cardLoc, function () { carCardLongPress("loc"); });
    bindLongPress(ui.cardAc, function () { carCardLongPress("ac"); });
    bindLongPress(ui.cardComfort, function () { carCardLongPress("comfort"); });
    // 顶部标题 / 副标题点击重命名
    bindClick(ui.carTitleRow, function () { editCarTitle("title"); });
    bindClick(ui.carSubRow, function () { editCarTitle("sub"); });
    refreshCarTitle();
} catch (eCard) {}

// 初始化
showTab("today");
refreshAll();
try { syncStatusFromApi(); } catch (e) {}
