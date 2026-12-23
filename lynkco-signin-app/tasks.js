/**
 * tasks.js —— 领克助手的自动化流程（无障碍层，零凭据）
 *
 * 对外接口：
 *   runCheckin({ onLog })            每日签到            -> { ok, status, msg }             status: ok | need_confirm | failed
 *   runAircon({ temp, onLog })       预约开空调（半自动） -> { ok, status, msg }             status: ok | need_confirm | failed
 *   runShare({ channel, onLog })     分享文章 + 任务页核对 -> { ok, status, msg, raw }       status: confirmed | unverified | failed
 *   readVehicle({ onLog })           读取爱车页文字       -> { ok, msg, raw }
 *
 * 纯 ES5；依赖 Auto.js / AutoJs6 全局 API（text、click、sleep、app、device、files、images、back 等）。
 *
 * 说明：
 *   - 全部为界面模拟点击，不调用接口、不抓包、不保存账号与控车密码。
 *   - 空调任务遇到“控车密码 / 指纹 / 面容”等安全验证会立即停在当页等你手动完成，绝不尝试输入或绕过。
 *   - 签到遇到滑块/验证码同样停在当页（need_confirm）。
 *   - 领克 APP 改版后，只需在 CFG 的候选文案里补充实际页面文字，不用改流程。
 */

var CFG = {
    pkg: "com.lynkco.customer",   // 领克APP 包名（v4.x）
    appName: "领克",               // 桌面名称，launchPackage 失败时兜底

    splashWaitMin: 5000,
    splashWaitMax: 8000,
    stepMin: 1400,
    stepMax: 2800,

    shotDir: "",                  // 运行时由 initDataDir() 填充
    enableShot: false,            // 调试时可改 true（首次会弹系统截屏授权）

    // 任务完成后是否切回执行前的前台 App（由主脚本按设置同步 true/false）
    backToPrevApp: true,

    // ---------- 签到 ----------
    mineTab: ["我的"],
    entry: ["签到", "每日签到", "签到有礼", "每日签到领Co币"],
    action: ["立即签到", "去签到", "立即签到领Co币", "签到领Co币", "签到"],
    actionExclude: "规则|记录|说明|日历|攻略|已签到|签到成功|连续签到|明天",
    done: ["已签到", "今日已签到", "签到成功", "明天再来"],
    dismiss: ["我知道了", "知道了", "开心收下", "好的", "关闭"],
    splashSkip: ["跳过", "跳过广告", "关闭"],
    // 签到过程中出现以下提示即判定需要本人验证 -> 停在当页
    signinVerify: ["请完成验证", "拖动滑块", "请拖动滑块", "完成拼图", "安全验证", "人机验证", "请输入验证码", "图形验证码"],

    // ---------- 空调（按你手机上领克APP的实际页面文案在对应列表里补充即可） ----------
    acTab: ["爱车", "我的爱车", "车控", "车辆"],                       // 底部 Tab / 车控入口
    acControl: ["远程控制", "远程车控", "车控", "车辆控制"],            // 首页上的车控入口
    acEntry: ["空调预调节", "远程空调", "空调控制", "空调调节", "开启空调", "一键降温", "一键升温", "快速降温", "快速升温", "空调"],
    acEntryExclude: "滤芯|保养|维修|异味|清洗|怎么|如何|介绍|评测|文章|攻略|知识",
    acStart: ["开启空调", "启动空调", "开启预调节", "立即开启", "开启", "启动"],
    acStartExclude: "滤芯|记录|说明|预约|设置|已开启",
    // 只要出现以下任一提示，就判定为需要本人完成的安全验证 -> 暂停
    acVerify: ["控车密码", "操作密码", "输入密码", "请输入密码", "安全验证", "身份验证", "请验证身份", "验证指纹", "请验证指纹", "使用指纹", "验证面容", "请验证面容", "面容验证", "生物识别", "指纹解锁", "面容解锁"],
    acSuccess: ["开启成功", "操作成功", "指令已发送", "指令已下发", "已下发", "发送成功", "已开启", "空调已开启", "请求成功", "执行成功"],
    acFail: ["操作失败", "发送失败", "开启失败", "请求失败", "执行失败", "车辆离线", "连接失败", "请稍后重试"],
    acOnLabel: "空调开关",         // 环境温度页底部操作项文案（切换空调开/关）

    // ---------- 领克 APP v4.2.4 真机实测控件 id（2026-12-18 抓取 + adb 实点校准） ----------
    envActivity: "UspEnvironmentalControlActivity", // 车控页 Activity 名片段
    envTitle: "环境温度",
    idCarScroll: "usp_car_main_scroll_view",     // 爱车页滚动容器（判断是否在爱车页）
    idCarTempTitle: "gl_veh_grid_title",         // 爱车页 · 温度卡数字（如 24.7°）→ 点它进「环境温度」页
    idCarTempSub: "gl_veh_grid_subtitle",        // 爱车页 · 温度卡副标题「车内温度」
    idCarEntry: "gl_veh_grid_right_rlBtn",       // 爱车页 · 温度卡右侧风扇按钮 = 空调开关（切换型，别点来进页！）
    idEnvBack: "ly_back",                        // 环境温度页返回按钮
    idEnvTempAdd: "ivTemperatureAdd",
    idEnvTempMinus: "ivTemperatureMinus",
    idEnvTempVal: "tv_air_temperature",
    idEnvSeatMainHeat: "iv_left_front_heat",
    idEnvSeatMainVent: "iv_left_front_ventilation",
    idEnvSeatPassHeat: "iv_right_front_heat",
    idEnvSeatPassVent: "iv_right_front_ventilation",
    idEnvWheelHeat: "iv_wheel_heat",
    idEnvActionItem: "ll_item_ec",               // 环境温度页底部操作项（空调开关/座舱通风/车窗微开/除霜/极速升温/极速降温）

    // 「远程开启XX，开启成功后将在15分钟后自动关闭」提示框（座椅加热/方向盘加热/空调共用这套控件）
    reminderKey: "远程开启",
    reminderCb: "下次不再提醒",                   // CheckBox（cb_tips），勾一次后该功能不再弹
    reminderOk: "我知道了",                       // 确认按钮（submit_text）

    // 车控图标「已激活」颜色（真机取色：青绿 (30,241,198)；未激活为白/灰描边）
    tealRMax: 130,
    tealGMin: 170,
    tealBMin: 110,

    // ---------- 舒适加热（领克08：主驾/副驾座椅加热 3 档 + 方向盘加热；页面文案待真机校准） ----------
    seatHeatMain: ["主驾座椅加热", "主驾座椅", "驾驶席座椅加热", "主驾加热"],
    seatHeatPass: ["副驾座椅加热", "副驾座椅", "副驾驶座椅加热", "副驾加热"],
    seatHeatGeneric: ["座椅加热", "前排座椅加热", "座椅加热开启"],
    wheelHeat: ["方向盘加热", "方向盘加热开关"],
    heatLevels: [
        ["1档", "一档", "低档", "1 档"],
        ["2档", "二档", "中档", "2 档"],
        ["3档", "三档", "高档", "3 档"]
    ],

    // ---------- 分享（无障碍：文章 -> 分享 -> 渠道 -> 回任务页核对） ----------
    shareTab: ["社区", "发现", "广场", "精选", "探索", "圈子", "领克社区"],
    shareTabExclude: "文章|帖子|话题|关注|推荐|官方|活动",
    shareTaskEntry: ["任务中心", "每日任务", "积分任务", "任务"],
    shareTaskEntryExclude: "完成|已领|规则|说明|记录|已完成",
    shareGo: ["去分享", "分享文章", "立即分享", "去完成", "立即完成", "去发布"],
    shareGoExclude: "记录|规则|说明|已完成|已分享|分享成功",
    shareBtn: ["分享", "立即分享"],
    shareBtnExclude: "分享到|分享给|分享海报|分享链接|分享有礼|分享得|分享赢|分享排行|分享记录|分享任务|去分享|分享文章",
    shareLinkOpt: ["复制链接", "复制分享链接", "复制网址", "复制", "链接"],
    sharePosterOpt: ["保存海报", "生成海报", "保存图片", "保存到相册", "海报"],
    shareDoneRegex: "已完成|已分享|分享成功|1\\s*/\\s*1|\\+\\s*5",
    shareArticleMinLen: 8
};

// 截图等数据目录：AutoJs6 里用 /sdcard/LynkCoAutoSignin；打包后的 APP 用应用专属目录（免存储权限）
(function initDataDir() {
    var dir = "/sdcard/LynkCoAutoSignin";
    try {
        if (typeof context !== "undefined" && context && context.getExternalFilesDir) {
            var pkg = "" + (context.getPackageName ? context.getPackageName() : "");
            var ext = context.getExternalFilesDir(null);
            if (ext && pkg && pkg.indexOf("autojs") < 0 && pkg.indexOf("autox") < 0) {
                dir = ext.getAbsolutePath() + "/LynkCoAutoSignin";
            }
        }
    } catch (e) {}
    CFG.shotDir = dir;
})();

// ============================ 基础工具 ============================
function rnd(min, max) { return Math.floor(Math.random() * (max - min + 1)) + min; }
function nap(min, max) { sleep(rnd(min, max)); }
function logMsg(onLog, msg) { try { if (onLog) onLog(msg); } catch (e) {} }

function safeText(node) {
    try { return node.text() || node.desc() || "(无文字)"; } catch (e) { return "(未知)"; }
}

function safeShot(tag, onLog) {
    if (!CFG.enableShot) return "";
    try {
        files.ensureDir(CFG.shotDir + "/");
        var img = captureScreen();
        if (!img) return "";
        var path = CFG.shotDir + "/" + tag + "_" + new Date().getTime() + ".png";
        var ok = images.save(img, path);
        logMsg(onLog, "截图: " + path + (ok ? "" : "（保存失败）"));
        return ok ? path : "";
    } catch (e) {
        logMsg(onLog, "截图失败: " + e);
        return "";
    }
}

function colSize(col) {
    if (!col) return 0;
    if (typeof col.size === "function") return col.size();
    return col.length || 0;
}
function colGet(col, i) {
    if (typeof col.get === "function") return col.get(i);
    return col[i];
}

// 收集当前屏幕上文字匹配的可见节点
function collect(txt, exact) {
    var out = [];
    try {
        var sel = exact ? text(txt) : textContains(txt);
        var col = sel.find();
        var n = colSize(col);
        for (var i = 0; i < n; i++) {
            var node = colGet(col, i);
            try {
                if (node && node.visibleToUser()) out.push(node);
            } catch (e) {}
        }
    } catch (e2) {}
    return out;
}

// 按候选文案优先级查找，返回第一个有命中的可见节点集合
function visibleMatches(list, exact) {
    for (var i = 0; i < list.length; i++) {
        var got = collect(list[i], exact);
        if (got.length > 0) return got;
    }
    return [];
}

function bestNode(nodes) {
    if (!nodes || nodes.length === 0) return null;
    for (var i = 0; i < nodes.length; i++) {
        try { if (nodes[i].clickable()) return nodes[i]; } catch (e) {}
    }
    return nodes[0];
}

function tapNode(node) {
    if (!node) return false;
    try {
        if (node.clickable() && node.click()) return true;
    } catch (e) {}
    try {
        var b = node.bounds();
        if (b.width() <= 0 || b.height() <= 0) return false;
        return click(b.centerX(), b.centerY());
    } catch (e2) {
        return false;
    }
}

function hasAny(list, exact) {
    return visibleMatches(list, exact).length > 0;
}

function firstMatchText(list, exact) {
    var nodes = visibleMatches(list, exact);
    return nodes.length > 0 ? safeText(nodes[0]) : "";
}

function swipeUp() {
    var W = device.width || 1080;
    var H = device.height || 2400;
    swipe(W * 0.5, H * 0.72, W * 0.5, H * 0.42, rnd(500, 800));
}

// 在候选文本里排除“文章/规则”类节点，返回可用节点数组
function filteredNodes(list, exact, excludeRegexStr) {
    var re = excludeRegexStr ? new RegExp(excludeRegexStr) : null;
    for (var i = 0; i < list.length; i++) {
        var candidates = collect(list[i], exact);
        var usable = [];
        for (var j = 0; j < candidates.length; j++) {
            var t = "";
            try { t = candidates[j].text() || candidates[j].desc() || ""; } catch (e) {}
            if (!re || !re.test(t)) usable.push(candidates[j]);
        }
        var n = bestNode(usable);
        if (n) return n;
    }
    return null;
}

// 多个同名节点时取屏幕最下方那个（底部 Tab 场景）
function pickBottomTab(list) {
    var nodes = visibleMatches(list, true);
    var best = null, bestY = -1;
    for (var i = 0; i < nodes.length; i++) {
        try {
            var cy = nodes[i].bounds().centerY();
            if (cy > bestY) { bestY = cy; best = nodes[i]; }
        } catch (e) {}
    }
    return best;
}

// 按 desc 包含关键字找可见节点（常见于图标按钮）
function findByDescContains(kw) {
    try {
        var col = descContains(kw).find();
        var n = colSize(col);
        for (var i = 0; i < n; i++) {
            var node = colGet(col, i);
            try { if (node.visibleToUser()) return node; } catch (e) {}
        }
    } catch (e2) {}
    return null;
}

// 收集某节点子树里的所有 text/desc，拼成一段
function collectTextIn(node, max) {
    var out = [];
    function walk(n, depth) {
        if (!n || depth > 6 || out.length >= max) return;
        try { var t = n.text(); if (t) out.push(t); } catch (e1) {}
        try { var ds = n.desc(); if (ds) out.push(ds); } catch (e2) {}
        var c = 0;
        try { c = n.childCount(); } catch (e3) { c = 0; }
        for (var i = 0; i < c; i++) {
            try { walk(n.child(i), depth + 1); } catch (e4) {}
        }
    }
    walk(node, 0);
    var seen = {}, uniq = [];
    for (var i = 0; i < out.length; i++) {
        var s = ("" + out[i]).replace(/\s+/g, " ").trim();
        if (s && !seen[s]) { seen[s] = 1; uniq.push(s); }
    }
    return uniq.join(" ");
}

// 当前屏幕所有可见文字（去重），用于爱车页读屏降级
function collectAllTexts(maxCount) {
    var out = [], seen = {};
    function add(s) {
        s = ("" + s).replace(/\s+/g, " ").trim();
        if (!s || seen[s]) return;
        seen[s] = 1;
        out.push(s);
    }
    try {
        var col = textMatches(".+").find();
        var n = colSize(col);
        for (var i = 0; i < n && out.length < maxCount; i++) {
            var node = colGet(col, i);
            try { if (node.visibleToUser()) add(node.text()); } catch (e) {}
        }
    } catch (e1) {}
    try {
        var col2 = descMatches(".+").find();
        var n2 = colSize(col2);
        for (var j = 0; j < n2 && out.length < maxCount; j++) {
            var nd = colGet(col2, j);
            try { if (nd.visibleToUser()) add(nd.desc()); } catch (e2) {}
        }
    } catch (e3) {}
    return out;
}

// ============================ 执行前后台 App 记录与切回 ============================
var prevPkg = "";

function rememberPrev() {
    try {
        var p = currentPackage();
        if (p && p !== CFG.pkg) prevPkg = p;
    } catch (e) {}
}

function backToPrev(onLog) {
    if (CFG.backToPrevApp === false) {
        try { home(); } catch (e) {}
        return;
    }
    try {
        if (prevPkg && prevPkg !== CFG.pkg) {
            app.launchPackage(prevPkg);
            sleep(900);
            if (currentPackage() === prevPkg) return;
        }
    } catch (e1) {}
    try { home(); } catch (e2) {}
}

// ============================ 后台唤醒并解锁（无安全锁屏时） ============================
// 原理：无密码/无图案的锁屏（仅上滑）时，脚本可自己点亮屏幕并上滑解锁，
//       从而在后台（熄屏/锁屏）触发无障碍车控与界面模拟。
//       若设了安全锁屏（PIN/图案/密码），无障碍无法越过，只能返回 false 等用户手动解锁。
function kgLocked() {
    try {
        var km = context.getSystemService("keyguard");
        if (km && km.isKeyguardLocked) return !!km.isKeyguardLocked();
    } catch (e) {}
    try { return !device.isScreenOn(); } catch (e2) { return false; }
}

function kgSecure() {
    try {
        var km = context.getSystemService("keyguard");
        if (km && km.isKeyguardSecure) return !!km.isKeyguardSecure();
    } catch (e) {}
    return true; // 判断不了时按“有安全锁屏”处理，避免无效点击
}

function wakeUnlock(onLog) {
    if (!kgLocked()) return true;
    if (kgSecure()) {
        logMsg(onLog, "检测到安全锁屏（密码/图案/指纹），无障碍无法越过，请先手动解锁");
        return false;
    }
    try {
        if (!device.isScreenOn()) {
            device.wakeUp();
            sleep(1000);
        }
    } catch (e1) { logMsg(onLog, "点亮屏幕异常: " + e1); }
    if (!kgLocked()) {
        logMsg(onLog, "已唤醒屏幕并解锁");
        return true;
    }
    try {
        var W = device.width, H = device.height;
        for (var i = 0; i < 2 && kgLocked(); i++) {
            swipe(W * 0.5, H * 0.86, W * 0.5, H * 0.28, 300);
            sleep(1000);
        }
    } catch (e2) { logMsg(onLog, "上滑解锁异常: " + e2); }
    var ok = !kgLocked();
    logMsg(onLog, ok ? "已唤醒屏幕并解锁" : "已点亮屏幕但未解锁（可能仍设了锁屏密码），请手动处理");
    return ok;
}

// ============================ 打开领克APP ============================
function openApp(onLog) {
    if (!wakeUnlock(onLog)) return false;
    rememberPrev();
    var launched = false;
    try { launched = app.launchPackage(CFG.pkg); } catch (e1) { logMsg(onLog, "launchPackage 异常: " + e1); }
    if (!launched) {
        try { launched = launchApp(CFG.appName); } catch (e2) { logMsg(onLog, "launchApp 异常: " + e2); }
    }
    nap(CFG.splashWaitMin, CFG.splashWaitMax);

    if (currentPackage() !== CFG.pkg) {
        logMsg(onLog, "前台包名不是 " + CFG.pkg + "（实际: " + currentPackage() + "），按应用名再启动一次");
        try { launchApp(CFG.appName); } catch (e3) {}
        sleep(4000);
    }
    if (currentPackage() !== CFG.pkg) return false;

    // 关开屏广告
    for (var tries = 0; tries < 4; tries++) {
        var skip = bestNode(visibleMatches(CFG.splashSkip, true));
        if (!skip) break;
        logMsg(onLog, "关闭开屏广告：" + safeText(skip));
        tapNode(skip);
        sleep(1800);
    }
    return true;
}

// ============================ 任务一：每日签到 ============================
function findSigninEntry() {
    var n = bestNode(visibleMatches(CFG.entry, true));
    if (n) return n;
    // 包含“签到”兜底，排除“已签到/签到规则”等
    var re = new RegExp(CFG.actionExclude);
    var loose = collect("签到", false);
    var usable = [];
    for (var i = 0; i < loose.length; i++) {
        var t = "";
        try { t = loose[i].text() || ""; } catch (e) {}
        if (t && !re.test(t)) usable.push(loose[i]);
    }
    return bestNode(usable);
}

function findSigninAction() {
    return filteredNodes(CFG.action, true, CFG.actionExclude);
}

function runCheckin(opts) {
    var onLog = (opts && opts.onLog) || function () {};
    logMsg(onLog, "正在打开领克APP…");
    if (!openApp(onLog)) {
        safeShot("open_fail", onLog);
        return { ok: false, status: "failed", msg: "打开领克APP失败，请确认已安装、已登录" };
    }
    try { device.keepScreenOn(3 * 60 * 1000); } catch (e0) {}

    // 1) 点底部“我的”（同文案多个时取屏幕最下方那个）
    var mine = pickBottomTab(CFG.mineTab);
    if (!mine) {
        sleep(2500);
        mine = bestNode(visibleMatches(CFG.mineTab, true));
    }
    if (!mine) {
        safeShot("no_mine_tab", onLog);
        try { home(); } catch (e5) {}
        return { ok: false, status: "failed", msg: "未找到“我的”入口（可能被弹窗遮挡或版本改版）" };
    }
    tapNode(mine);
    nap(CFG.stepMin, CFG.stepMax);

    // 1.5) 领克 APP 4.2.4 真机：今日已签到时「我的」页右上角直接显示“已签到”，无需再找签到入口
    if (hasAny(CFG.done, false)) {
        var doneTxt = firstMatchText(CFG.done, false);
        logMsg(onLog, "“我的”页已显示“" + doneTxt + "”，今日已签到");
        safeShot("already_done", onLog);
        nap(600, 1000);
        backToPrev(onLog);
        return { ok: true, status: "ok", msg: "今日已签到（" + doneTxt + "）" };
    }

    // 2) 找“签到”入口（找不到就上滑再找，最多 4 轮）
    var entry = null;
    var tries;
    for (tries = 0; tries < 4 && !entry; tries++) {
        entry = findSigninEntry();
        if (entry) break;
        logMsg(onLog, "未看到签到入口，上滑后再找（第 " + (tries + 1) + " 次）");
        swipeUp();
        nap(1200, 2000);
    }
    if (!entry) {
        safeShot("no_entry", onLog);
        try { home(); } catch (e6) {}
        return { ok: false, status: "failed", msg: "未找到签到入口（可在 tasks.js 的 CFG.entry 补充文案）" };
    }
    logMsg(onLog, "点击签到入口：" + safeText(entry));
    tapNode(entry);
    nap(2400, 3600);

    // 3) 签到页/弹窗：等“签到成功/已签到”，必要时点一次“立即签到”并关提示
    var result = "unknown";
    var actionTaps = 0;
    var dismissCount = 0;
    var deadline = new Date().getTime() + 16000;
    while (new Date().getTime() < deadline) {
        if (hasAny(CFG.done, false)) { result = "done"; break; }
        if (hasAny(CFG.signinVerify, false)) {
            logMsg(onLog, "出现验证提示，已停在当前页面，请在领克APP里手动完成");
            safeShot("signin_verify", onLog);
            return { ok: false, status: "need_confirm", msg: "领克APP需要完成验证" };
        }
        if (dismissCount < 3) {
            var dis = bestNode(visibleMatches(CFG.dismiss, true));
            if (dis) {
                logMsg(onLog, "关闭提示：" + safeText(dis));
                tapNode(dis);
                dismissCount++;
                sleep(1500);
                continue;
            }
        }
        if (actionTaps < 2) {
            var act = findSigninAction();
            if (act) {
                logMsg(onLog, "点击签到按钮：" + safeText(act));
                tapNode(act);
                actionTaps++;
                nap(1800, 2600);
                continue;
            }
        }
        sleep(1000);
    }
    if (result !== "done" && hasAny(CFG.done, false)) result = "done";

    if (result === "done") {
        var shot = safeShot("success", onLog);
        logMsg(onLog, "识别到“签到成功/今日已签到”" + (shot ? "，截图: " + shot : ""));
        nap(1000, 1600);
        backToPrev(onLog);
        return { ok: true, status: "ok", msg: "签到成功或今日已签到" };
    }
    safeShot("unknown", onLog);
    logMsg(onLog, "未能确认签到结果，请检查领克APP是否已登录或页面是否改版");
    try { home(); } catch (e8) {}
    return { ok: false, status: "failed", msg: "未确认到签到成功提示" };
}

// ============================ 任务二：预约开空调（半自动） ============================
function findAcEntry() {
    return filteredNodes(CFG.acEntry, true, CFG.acEntryExclude);
}

function findAcStart() {
    return filteredNodes(CFG.acStart, true, CFG.acStartExclude);
}

function hasAcVerify() {
    return hasAny(CFG.acVerify, false);
}

// 按 resource-id 找可见节点（AutoJs6: id(...) 返回选择器）
function byId(idStr) {
    try {
        var col = id(idStr).find();
        var n = colSize(col);
        for (var i = 0; i < n; i++) {
            var node = colGet(col, i);
            try { if (node.visibleToUser()) return node; } catch (e) {}
        }
        if (n > 0) return colGet(col, 0);
    } catch (e2) {}
    return null;
}

function waitUntil(fn, timeoutMs, stepMs) {
    var end = new Date().getTime() + timeoutMs;
    while (new Date().getTime() < end) {
        try { if (fn()) return true; } catch (e) {}
        sleep(stepMs || 600);
    }
    return false;
}

// 是否处于「环境温度」车控页（UspEnvironmentalControlActivity）
function isEnvPage() {
    try {
        if (("" + currentActivity()).indexOf(CFG.envActivity) >= 0) return true;
    } catch (e) {}
    if (byId(CFG.idEnvTempAdd)) return true;
    return hasAny([CFG.envTitle], true);
}

// ============================ 屏幕取色（读车控开关状态） ============================
// 领克 APP 的开关状态不体现在无障碍节点里（selected 恒 false），只能看图标颜色：
// 青绿色 = 已激活（空调开 / 座椅加热开 / 方向盘加热开），白/灰 = 未激活
function isTealColor(c) {
    try {
        var r = colors.red(c), g = colors.green(c), b = colors.blue(c);
        return g >= CFG.tealGMin && r <= CFG.tealRMax && b >= CFG.tealBMin;
    } catch (e) { return false; }
}

// 在 [left,top,right,bottom] 区域内抽样找青绿色像素；截图失败返回 null（未知）
function regionHasTeal(left, top, right, bottom, step) {
    var img = null;
    try { img = captureScreen(); } catch (e) { return null; }
    if (!img) return null;
    var s = step || 6;
    var hit = false;
    try {
        for (var y = top; y <= bottom && !hit; y += s) {
            for (var x = left; x <= right && !hit; x += s) {
                if (isTealColor(images.pixel(img, x, y))) hit = true;
            }
        }
    } catch (e2) { return null; }
    return hit;
}

// 节点矩形内是否有青绿色像素；节点不存在/取色失败返回 null
function rectHasTeal(node, inset, step) {
    if (!node) return null;
    var b = null;
    try { b = node.bounds(); } catch (e1) { return null; }
    if (!b || b.width() <= 0 || b.height() <= 0) return null;
    var d = inset || 0;
    return regionHasTeal(b.left + d, b.top + d, b.right - d, b.bottom - d, step || 6);
}

// ============================ 爱车页 / 环境温度页 导航（真机校准 2026-12-18） ============================
// 说明：爱车页温度卡右侧的「风扇按钮」（gl_veh_grid_right_rlBtn）经实点是空调开关（点一下直接开/关空调，切换型），
//       不是进入环境温度页的入口！要进环境温度页必须点温度卡左侧的数字/文字区（gl_veh_grid_title / subtitle）。
function carPageVisible() {
    return !!(byId(CFG.idCarScroll) || byId(CFG.idCarTempTitle) || byId(CFG.idCarEntry));
}

// 切到爱车 Tab 并等页面就绪（必要时下拉回到顶部，确保温度卡在屏幕内）
function gotoCarPage(onLog) {
    if (isEnvPage()) return true;
    if (byId(CFG.idCarEntry)) return true;
    var tab = pickBottomTab(CFG.acTab);
    if (!tab) tab = bestNode(visibleMatches(CFG.acTab, true));
    if (tab) {
        logMsg(onLog, "进入爱车页：" + safeText(tab));
        tapNode(tab);
        nap(1800, 2600);
    }
    if (!waitUntil(function () { return !!byId(CFG.idCarScroll) || !!byId(CFG.idCarTempTitle) || !!byId(CFG.idCarEntry); }, 8000, 600)) {
        return !!byId(CFG.idCarTempTitle);
    }
    var W = device.width || 1080, H = device.height || 2400;
    for (var i = 0; i < 2 && !byId(CFG.idCarEntry); i++) {
        swipe(W * 0.5, H * 0.42, W * 0.5, H * 0.8, 320);   // 下拉回到顶部
        nap(900, 1400);
    }
    return !!byId(CFG.idCarEntry) || !!byId(CFG.idCarTempTitle);
}

// 爱车页：风扇按钮是否青绿色 → true 空调已开 / false 已关 / null 读不到
function acStateOnCarPage() {
    var fan = byId(CFG.idCarEntry);
    if (!fan) return null;
    return rectHasTeal(fan, 4, 6);
}

// 环境温度页：底部「空调开关」图标是否青绿色
function envAcIconOn() {
    var item = findEnvAction(CFG.acOnLabel);
    if (!item) return null;
    return rectHasTeal(item, 4, 6);
}

// 环境温度页：某个加热图标（id）是否青绿色（开启）
function envIconOn(idStr) {
    var n = byId(idStr);
    if (!n) return null;
    return rectHasTeal(n, 4, 5);
}

// 从环境温度页返回爱车页（优先点页面返回按钮 ly_back）
function goBackToCar(onLog) {
    if (!isEnvPage()) return carPageVisible();
    var bk = byId(CFG.idEnvBack);
    if (bk) {
        tapNode(bk);
    } else {
        try { back(); } catch (e1) {}
    }
    if (waitUntil(function () { return carPageVisible() && !isEnvPage(); }, 5000, 500)) return true;
    try { back(); } catch (e2) {}
    return waitUntil(function () { return carPageVisible() && !isEnvPage(); }, 4000, 500);
}

// 打开「环境温度」页：爱车 Tab → 点温度卡左侧数字区（不是风扇按钮）
function openEnvPage(onLog) {
    if (isEnvPage()) return true;
    if (!gotoCarPage(onLog)) {
        logMsg(onLog, "未进入爱车页（找不到爱车 Tab / 温度卡）");
        return false;
    }
    if (waitUntil(isEnvPage, 500, 250)) return true;
    var title = byId(CFG.idCarTempTitle);
    if (!title) title = byId(CFG.idCarTempSub);
    if (title) {
        logMsg(onLog, "点温度卡数字区，进入环境温度页");
        tapNode(title);
    } else {
        var W = device.width || 1080, H = device.height || 2400;
        logMsg(onLog, "未按 id 找到温度卡数字，按坐标点温度卡左半区");
        try { click(Math.round(W * 680 / 1080), Math.round(H * 830 / 2340)); } catch (e1) {}
    }
    // 点击后可能先转圈加载，最多等 10 秒
    if (waitUntil(isEnvPage, 10000, 600)) return true;
    // 再试一次（可能刚好在刷新车况数据）
    var t2 = byId(CFG.idCarTempTitle);
    if (t2) {
        logMsg(onLog, "第一次没进去，再点一次温度卡");
        tapNode(t2);
        return waitUntil(isEnvPage, 8000, 600);
    }
    return false;
}

// 「远程开启XX…15分钟后自动关闭」提示框是否在屏上
function reminderDialogVisible() {
    return hasAny([CFG.reminderKey, "自动关闭"], false);
}

// 处理提示框：勾选「下次不再提醒」→ 点「我知道了」
function handleReminderDialog(onLog) {
    if (!reminderDialogVisible()) return false;
    var cb = bestNode(collect(CFG.reminderCb, true));
    if (cb) {
        var checked = false;
        try { checked = !!cb.checked(); } catch (e1) {}
        if (!checked) {
            logMsg(onLog, "勾选「" + CFG.reminderCb + "」");
            tapNode(cb);
            nap(450, 750);
        }
    }
    var ok = bestNode(collect(CFG.reminderOk, true));
    if (!ok) ok = bestNode(collect("知道了", false));
    if (ok) {
        logMsg(onLog, "点「" + safeText(ok) + "」确认");
        tapNode(ok);
        nap(700, 1100);
        return true;
    }
    logMsg(onLog, "提示框里没找到确认按钮");
    return false;
}

// 点完车控按钮后，首次可能弹「远程开启…」提示：等 4 秒，出现就自动勾选+确认
function waitAndHandleReminder(onLog) {
    if (waitUntil(reminderDialogVisible, 4000, 450)) {
        logMsg(onLog, "出现「远程开启」提示框");
        return handleReminderDialog(onLog);
    }
    return false;
}

function readEnvTemp() {
    var n = byId(CFG.idEnvTempVal);
    if (!n) return null;
    var t = "";
    try { t = "" + n.text(); } catch (e) {}
    var m = /(\d+(\.\d+)?)/.exec(t);
    return m ? parseFloat(m[1]) : null;
}

// 用页面上的 + / − 按钮把设定温度调到目标值（每次点击后重读温度，自动适配步长）
function setEnvTemp(target, onLog) {
    var cur = readEnvTemp();
    if (cur === null) {
        logMsg(onLog, "读不到当前设定温度（" + CFG.idEnvTempVal + "），跳过调温");
        return false;
    }
    logMsg(onLog, "当前设定温度 " + cur + "°C，目标 " + target + "°C");
    var guard = 0, strikes = 0;
    while (Math.abs(cur - target) > 0.01 && guard < 40 && strikes < 3) {
        var btnId = (target > cur) ? CFG.idEnvTempAdd : CFG.idEnvTempMinus;
        var btn = byId(btnId);
        if (!btn) { logMsg(onLog, "找不到温度加减按钮（" + btnId + "）"); break; }
        tapNode(btn);
        nap(600, 900);
        guard++;
        var nv = readEnvTemp();
        if (nv === null) break;
        if (Math.abs(nv - cur) < 0.01) {
            strikes++;
            nap(400, 600);
            continue;
        }
        strikes = 0;
        logMsg(onLog, "温度：" + cur + " → " + nv + "°C");
        cur = nv;
    }
    nap(700, 1000);
    var fin = readEnvTemp();
    if (fin !== null) cur = fin;
    var ok = Math.abs(cur - target) <= 0.26;
    if (ok) logMsg(onLog, "设定温度已到 " + cur + "°C");
    else logMsg(onLog, "注意：当前设定 " + cur + "°C，未到目标 " + target + "°C（可能到上下限或指令被重置）");
    return ok;
}

// 在环境温度页底部操作行里按文案找项（空调开关 / 座舱通风 / 车窗微开 / 除霜 / 极速升温 / 极速降温）
function findEnvAction(label) {
    try {
        var col = id(CFG.idEnvActionItem).find();
        var n = colSize(col);
        for (var i = 0; i < n; i++) {
            var it = colGet(col, i);
            var txt = "";
            try { txt = collectTextIn(it, 4); } catch (e1) {}
            if (txt && txt.indexOf(label) >= 0) return it;
        }
    } catch (e2) {}
    return null;
}

function tapEnvAction(label, onLog) {
    var item = findEnvAction(label);
    if (!item) {
        // 兜底：直接点同名文字节点
        var t = bestNode(collect(label, true));
        if (t) { logMsg(onLog, "点击底部操作（按文字）：" + label); tapNode(t); nap(800, 1300); return true; }
        logMsg(onLog, "未找到底部操作「" + label + "」");
        return false;
    }
    logMsg(onLog, "点击底部操作：" + label);
    tapNode(item);
    nap(900, 1400);
    return true;
}

// ---------- 辅助：进入爱车/车控区域 ----------
function gotoCarArea(onLog) {
    var tab = pickBottomTab(CFG.acTab);
    if (!tab) tab = bestNode(visibleMatches(CFG.acTab, true));
    if (tab) {
        logMsg(onLog, "进入爱车/车控页：" + safeText(tab));
        tapNode(tab);
        nap(2000, 3000);
    }
    var ctl = bestNode(visibleMatches(CFG.acControl, true));
    if (ctl) {
        logMsg(onLog, "点击车控入口：" + safeText(ctl));
        tapNode(ctl);
        nap(2000, 3000);
        return true;
    }
    return false;
}

// ---------- 舒适加热（真机校准 2026-12-18：图标单击=直接开启，无档位可选，开启后 15 分钟自动关闭） ----------
// 实测结论：
//   - 单击 iv_left_front_heat / iv_right_front_heat / iv_wheel_heat 即下发「开启」指令（无档位弹窗、长按无反应）。
//   - 首次点击会弹「远程开启XX，开启成功后将在15分钟后自动关闭」提示框 → 勾「下次不再提醒」→ 点「我知道了」。
//   - 开启后图标变青绿色；再点只会重发开启（toast「座椅加热已开启」），APP 内无法手动关闭，只能等 15 分钟自动关。
function tapHeatIcon(which, onLog) {
    var idStr = which === "main" ? CFG.idEnvSeatMainHeat : (which === "pass" ? CFG.idEnvSeatPassHeat : CFG.idEnvWheelHeat);
    var node = byId(idStr);
    if (node) {
        logMsg(onLog, "点击图标 id=" + idStr);
        tapNode(node);
        return true;
    }
    // 文案兜底
    var list = which === "main" ? CFG.seatHeatMain : (which === "pass" ? CFG.seatHeatPass : CFG.wheelHeat);
    var t = filteredNodes(list, true, "");
    if (t) {
        logMsg(onLog, "按文案点击：" + safeText(t));
        tapNode(t);
        return true;
    }
    logMsg(onLog, "未找到加热图标（id=" + idStr + "）");
    return false;
}

// 打开座椅加热：which = "main" | "pass"。level 参数保留兼容（APP 只有开/关一档，忽略档位）
function turnOnSeatHeat(which, level, onLog) {
    var name = which === "main" ? "主驾座椅加热" : "副驾座椅加热";
    var idStr = which === "main" ? CFG.idEnvSeatMainHeat : CFG.idEnvSeatPassHeat;
    var before = envIconOn(idStr);
    if (before === true) {
        logMsg(onLog, name + "已经是开启状态，无需重复点");
        return true;
    }
    logMsg(onLog, "点「" + name + "」图标（APP 只有开/关，无档位；开成功后 15 分钟自动关）");
    if (!tapHeatIcon(which, onLog)) return false;
    nap(600, 1000);
    waitAndHandleReminder(onLog);
    var ok = waitUntil(function () { return envIconOn(idStr) === true; }, 5000, 700);
    if (ok) logMsg(onLog, name + "已开启（图标变青绿，15 分钟后自动关闭）");
    else logMsg(onLog, name + "已点击，但没确认到开启状态，请以 APP 显示为准");
    return true;
}

// 打开方向盘加热：单击图标即可（无档位）
function turnOnWheelHeat(onLog) {
    var name = "方向盘加热";
    var idStr = CFG.idEnvWheelHeat;
    var before = envIconOn(idStr);
    if (before === true) {
        logMsg(onLog, name + "已经是开启状态，无需重复点");
        return true;
    }
    logMsg(onLog, "点「" + name + "」图标（单击即开启，15 分钟后自动关闭）");
    if (!tapHeatIcon("wheel", onLog)) return false;
    nap(600, 1000);
    waitAndHandleReminder(onLog);
    var ok = waitUntil(function () { return envIconOn(idStr) === true; }, 5000, 700);
    if (ok) logMsg(onLog, name + "已开启（图标变青绿，15 分钟后自动关闭）");
    else logMsg(onLog, name + "已点击，但没确认到开启状态，请以 APP 显示为准");
    return true;
}

// 确保空调开启（当前已停在环境温度页）。acStateOnCar = 进页前在爱车页读到的风扇图标状态：true/false/null
// 返回：true 已开启 / "verify" 遇安全验证 / false 失败或无法确认
function ensureAcOn(acStateOnCar, onLog) {
    if (acStateOnCar === true) {
        logMsg(onLog, "空调已经是开启状态，不再点开关（避免被关掉）");
        return true;
    }
    for (var attempt = 0; attempt < 2; attempt++) {
        logMsg(onLog, "点底部「" + CFG.acOnLabel + "」开启空调" + (attempt > 0 ? "（重试）" : ""));
        if (!tapEnvAction(CFG.acOnLabel, onLog)) return false;
        if (waitAndHandleReminder(onLog)) {
            logMsg(onLog, "已确认开启提示框");
        } else {
            logMsg(onLog, "未弹提示框（该功能之前勾过不再提醒，指令直接下发）");
        }
        nap(2000, 2800);
        if (hasAcVerify()) return "verify";
        // 环境温度页的状态高亮在「不再提醒」快速路径下不刷新（APP 自身行为），
        // 所以回爱车页看温度卡风扇图标颜色确认
        if (!goBackToCar(onLog)) {
            logMsg(onLog, "没能返回爱车页确认空调状态");
            return null;
        }
        var on = waitUntil(function () { return acStateOnCarPage() === true; }, 5000, 800);
        if (on) {
            logMsg(onLog, "爱车页确认：空调已开启（风扇图标变绿）");
            return true;
        }
        var st = acStateOnCarPage();
        if (st === null) {
            logMsg(onLog, "取不到屏幕颜色，无法确认空调状态");
            return null;
        }
        logMsg(onLog, "爱车页显示空调仍是关闭状态");
        if (!openEnvPage(onLog)) return false;
        nap(900, 1400);
    }
    return false;
}

// ============================ 任务二：立即开空调（真机校准 2026-12-18） ============================
// 实测路径：
//   爱车 Tab → 看温度卡风扇图标颜色判断空调开/关 → 点温度卡数字区进「环境温度」页 →
//   若空调没开：点底部「空调开关」→ (首次弹提示框：勾不再提醒+我知道了) → 回爱车页确认风扇变绿 → 再进环境页 →
//   用 +/− 把温度调到目标（每步 0.5℃，必须空调开启后才生效）→ 可选联动 主驾座椅加热 / 方向盘加热（各单击一次）→ 结束
function runAircon(opts) {
    var onLog = (opts && opts.onLog) || function () {};
    var targetTemp = parseInt(opts && opts.temp, 10);
    if (!(targetTemp >= 16 && targetTemp <= 30)) targetTemp = 24;
    var wantSeat = parseInt(opts && opts.seat, 10);   // 1~3 都按「开」处理（APP 无档位）
    if (!(wantSeat >= 1 && wantSeat <= 3)) wantSeat = 0;
    var wantWheel = !!(opts && opts.wheel);

    logMsg(onLog, "正在打开领克APP…");
    if (!openApp(onLog)) {
        safeShot("ac_open_fail", onLog);
        return { ok: false, status: "failed", msg: "打开领克APP失败" };
    }
    try { device.keepScreenOn(4 * 60 * 1000); } catch (e0) {}

    // 1) 爱车页：看风扇图标颜色判断空调当前开/关
    if (!gotoCarPage(onLog)) {
        var shot0 = safeShot("ac_no_car", onLog);
        logMsg(onLog, "没能进入爱车页" + (shot0 ? "，截图: " + shot0 : ""));
        try { home(); } catch (e1) {}
        return { ok: false, status: "failed", msg: "未进入爱车页" };
    }
    nap(600, 1000);
    var acOn0 = acStateOnCarPage();
    logMsg(onLog, "爱车页空调状态：" + (acOn0 === true ? "已开启" : (acOn0 === false ? "已关闭" : "未知（取色失败）")));

    // 2) 进入「环境温度」页
    if (!openEnvPage(onLog)) {
        var shot1 = safeShot("ac_no_entry", onLog);
        logMsg(onLog, "没能进入环境温度页（应点温度卡数字区 " + CFG.idCarTempTitle + "）" + (shot1 ? "，截图: " + shot1 : ""));
        try { home(); } catch (e2) {}
        return { ok: false, status: "failed", msg: "未找到空调入口" };
    }
    nap(1100, 1700);

    if (hasAcVerify()) {
        logMsg(onLog, "出现控车安全验证，已停下，请在领克APP里手动完成");
        return { ok: false, status: "need_confirm", msg: "需要完成控车密码或生物识别验证" };
    }

    // 3) 空调没开就开空调，并确认真的开了
    if (acOn0 !== true) {
        var r = ensureAcOn(acOn0, onLog);
        if (r === "verify") {
            logMsg(onLog, "出现控车安全验证，已停下，请在领克APP里手动完成");
            return { ok: false, status: "need_confirm", msg: "需要完成控车密码或生物识别验证" };
        }
        if (r !== true) {
            safeShot("ac_on_fail", onLog);
            logMsg(onLog, "未能确认空调开启" + (r === false ? "（找不到空调开关或重试后仍未开启）" : ""));
            try { home(); } catch (e3) {}
            return { ok: false, status: "need_confirm", msg: "未能确认空调已开启，请在领克APP里查看" };
        }
        // ensureAcOn 结束时停在爱车页；重新进环境温度页（此时页面状态是全新的、可调温）
        if (!openEnvPage(onLog)) {
            logMsg(onLog, "确认开启后没能再次进入环境温度页");
            try { home(); } catch (e4) {}
            return { ok: false, status: "failed", msg: "未能重新进入环境温度页" };
        }
        nap(1000, 1500);
    }

    // 4) 调温（+ / −，每步 0.5℃；空调已开启，调温立即生效）
    var tempOk = setEnvTemp(targetTemp, onLog);
    if (hasAcVerify()) {
        logMsg(onLog, "出现控车安全验证，已停下，请在领克APP里手动完成");
        return { ok: false, status: "need_confirm", msg: "需要完成控车密码或生物识别验证" };
    }

    // 5) 可选联动加热（勾了才做；各单击一次，15 分钟后自动关）
    var didSeat = false, didWheel = false;
    if (wantSeat > 0) { didSeat = turnOnSeatHeat("main", wantSeat, onLog); }
    if (hasAcVerify()) {
        logMsg(onLog, "出现控车安全验证，已停下，请在领克APP里手动完成");
        return { ok: false, status: "need_confirm", msg: "需要完成控车密码或生物识别验证" };
    }
    if (wantWheel) { didWheel = turnOnWheelHeat(onLog); }
    if (hasAcVerify()) {
        logMsg(onLog, "出现控车安全验证，已停下，请在领克APP里手动完成");
        return { ok: false, status: "need_confirm", msg: "需要完成控车密码或生物识别验证" };
    }

    var extras = "";
    if (didSeat) extras += " · 主驾座椅加热已开";
    if (didWheel) extras += " · 方向盘加热已开";
    if (extras) extras += "（15 分钟后自动关闭）";
    safeShot("ac_done", onLog);
    if (!tempOk) {
        logMsg(onLog, "空调已开，但温度没调到 " + targetTemp + "°C" + extras);
        backToPrev(onLog);
        return { ok: true, status: "ok", msg: "空调已开启" + extras + "；温度未到 " + targetTemp + "°C，请查看 APP" };
    }
    logMsg(onLog, "完成：空调已开启，设定 " + targetTemp + "°C" + extras);
    backToPrev(onLog);
    return { ok: true, status: "ok", msg: "空调已开启，设定 " + targetTemp + "°C" + extras };
}

// ============================ 任务二·补：舒适加热（手动单独操作） ============================
// opts: { seat: 1~3, passenger: 1~3, wheel: true, onLog }；未传的字段不动作；>0 / true 都按「开启」处理
// 真机实测：APP 里加热图标只能开启（无档位、无关闭按钮），开启后 15 分钟自动关闭 → 关闭请求不代劳。
function runComfort(opts) {
    var onLog = (opts && opts.onLog) || function () {};
    var seat = opts ? opts.seat : undefined;
    var pass = opts ? opts.passenger : undefined;
    var wheel = opts ? opts.wheel : undefined;
    if (seat === 0 || pass === 0 || wheel === false) {
        logMsg(onLog, "领克APP里加热只能开启、不能手动关闭（开启后 15 分钟自动关），关闭请求不做处理");
        return { ok: false, status: "manual", msg: "APP 内无法手动关闭加热，开启后 15 分钟自动关闭" };
    }
    logMsg(onLog, "正在打开领克APP…");
    if (!openApp(onLog)) {
        safeShot("comfort_open_fail", onLog);
        return { ok: false, status: "failed", msg: "打开领克APP失败" };
    }
    try { device.keepScreenOn(3 * 60 * 1000); } catch (e0) {}
    if (!openEnvPage(onLog)) {
        safeShot("comfort_no_entry", onLog);
        logMsg(onLog, "没能进入环境温度页（入口：爱车页温度卡数字区 " + CFG.idCarTempTitle + "）");
        try { home(); } catch (e1) {}
        return { ok: false, status: "failed", msg: "未找到车控入口" };
    }
    nap(1000, 1600);

    if (hasAcVerify()) {
        logMsg(onLog, "出现控车安全验证，已停下，请在领克APP里手动完成");
        return { ok: false, status: "need_confirm", msg: "需要完成控车密码或生物识别验证" };
    }
    var did = false;
    if (seat >= 1 && seat <= 3) { if (turnOnSeatHeat("main", seat, onLog)) did = true; }
    if (hasAcVerify()) {
        logMsg(onLog, "出现控车安全验证，已停下，请在领克APP里手动完成");
        return { ok: false, status: "need_confirm", msg: "需要完成控车密码或生物识别验证" };
    }
    if (pass >= 1 && pass <= 3) { if (turnOnSeatHeat("pass", pass, onLog)) did = true; }
    if (hasAcVerify()) {
        logMsg(onLog, "出现控车安全验证，已停下，请在领克APP里手动完成");
        return { ok: false, status: "need_confirm", msg: "需要完成控车密码或生物识别验证" };
    }
    if (wheel === true) { if (turnOnWheelHeat(onLog)) did = true; }
    if (hasAcVerify()) {
        logMsg(onLog, "出现控车安全验证，已停下，请在领克APP里手动完成");
        return { ok: false, status: "need_confirm", msg: "需要完成控车密码或生物识别验证" };
    }
    safeShot("comfort_done", onLog);
    if (!did) {
        try { home(); } catch (e1) {}
        return { ok: false, status: "failed", msg: "未找到加热图标（id 未命中且文案兜底也未命中）" };
    }
    backToPrev(onLog);
    return { ok: true, status: "ok", msg: "已开启所选加热（15 分钟后自动关闭）" };
}

// ============================ 任务三：分享文章 + 任务页核对（无障碍） ============================
// 在社区页找一篇可点击的文章卡片：横跨屏幕、位于中部、文字足够多、不是广告
function findArticleCard() {
    try {
        var col = clickable().find();
        var n = colSize(col);
        var H = device.height || 2400;
        var W = device.width || 1080;
        var best = null, bestScore = -1;
        for (var i = 0; i < n; i++) {
            var node = colGet(col, i);
            try {
                if (!node.visibleToUser()) continue;
                var b = node.bounds();
                if (b.width() < W * 0.6) continue;
                if (b.top < H * 0.15 || b.bottom > H * 0.86) continue;
                var txt = collectTextIn(node, 30);
                if (txt.length < (CFG.shareArticleMinLen || 8)) continue;
                if (/广告|推广/.test(txt)) continue;
                if (txt.length > bestScore) { bestScore = txt.length; best = node; }
            } catch (e) {}
        }
        return best;
    } catch (e2) { return null; }
}

// 在任务页找含“分享”的任务行，并判断是否显示已完成
function checkShareOnTaskPage() {
    var re = new RegExp(CFG.shareDoneRegex);
    var nodes = collect("分享", false);
    var bestText = "", confirmed = false;
    for (var i = 0; i < nodes.length; i++) {
        var cur = nodes[i], line = "";
        for (var d = 0; d < 3 && cur; d++) {
            var t = "";
            try { t = collectTextIn(cur, 20); } catch (e) {}
            if (t && t.length >= 2) line = t;
            if (t && t.length >= 6) break;
            try { cur = cur.parent(); } catch (e2) { cur = null; }
        }
        line = ("" + line).replace(/\s+/g, " ").trim().substring(0, 160);
        if (!line) continue;
        if (!bestText) bestText = line;
        if (re.test(line)) { confirmed = true; bestText = line; break; }
    }
    return { confirmed: confirmed, text: bestText };
}

function runShare(opts) {
    var onLog = (opts && opts.onLog) || function () {};
    var channel = (opts && opts.channel) === "poster" ? "poster" : "link";
    logMsg(onLog, "正在打开领克APP…");
    if (!openApp(onLog)) {
        safeShot("share_open_fail", onLog);
        return { ok: false, status: "failed", msg: "打开领克APP失败" };
    }
    try { device.keepScreenOn(3 * 60 * 1000); } catch (e0) {}

    var onTaskPage = false;
    // 1) 我的 → 任务入口（优先）
    var mine = pickBottomTab(CFG.mineTab);
    if (mine) { tapNode(mine); nap(CFG.stepMin, CFG.stepMax); }
    var te = filteredNodes(CFG.shareTaskEntry, true, CFG.shareTaskEntryExclude);
    if (!te) {
        swipeUp();
        nap(1200, 1800);
        te = filteredNodes(CFG.shareTaskEntry, true, CFG.shareTaskEntryExclude);
    }
    if (te) {
        logMsg(onLog, "进入任务页：" + safeText(te));
        tapNode(te);
        nap(2200, 3200);
        onTaskPage = true;
    } else {
        logMsg(onLog, "未找到任务入口，改从社区文章直接分享");
    }

    // 2) 任务页里的“去分享”
    var go = onTaskPage ? filteredNodes(CFG.shareGo, true, CFG.shareGoExclude) : null;
    if (go) {
        logMsg(onLog, "点击分享任务入口：" + safeText(go));
        tapNode(go);
        nap(2400, 3600);
    } else {
        // 3) 回退：社区 Tab → 第一篇文章
        if (onTaskPage) { back(); nap(800, 1400); }
        var tab = filteredNodes(CFG.shareTab, true, CFG.shareTabExclude);
        if (!tab) {
            back();
            nap(900, 1500);
            tab = filteredNodes(CFG.shareTab, true, CFG.shareTabExclude);
        }
        if (tab) {
            logMsg(onLog, "进入社区：" + safeText(tab));
            tapNode(tab);
            nap(2200, 3200);
        }
        var art = findArticleCard();
        if (!art) {
            safeShot("share_no_article", onLog);
            logMsg(onLog, "没找到可打开的文章（可在 tasks.js 的 CFG.shareTab / shareGo 里补充文案）");
            try { home(); } catch (e1) {}
            return { ok: false, status: "failed", msg: "没找到分享入口" };
        }
        logMsg(onLog, "打开文章：" + safeText(art).substring(0, 24));
        tapNode(art);
        nap(2400, 3600);
        onTaskPage = false;
    }

    // 4) 文章页找分享按钮；若“去分享”已直接打开分享面板，则跳过这一步
    var optList = channel === "poster" ? CFG.sharePosterOpt : CFG.shareLinkOpt;
    var shareBtn = filteredNodes(CFG.shareBtn, true, CFG.shareBtnExclude);
    if (!shareBtn) shareBtn = findByDescContains("分享");
    if (shareBtn) {
        logMsg(onLog, "点击分享按钮");
        tapNode(shareBtn);
        nap(1600, 2600);
    } else if (!hasAny(optList, true)) {
        safeShot("share_no_btn", onLog);
        logMsg(onLog, "没找到分享按钮（可在 CFG.shareBtn 补充文案）");
        try { home(); } catch (e2) {}
        return { ok: false, status: "failed", msg: "没找到分享按钮" };
    }

    // 5) 选择渠道
    var opt = filteredNodes(optList, true, "");
    if (!opt) { sleep(1500); opt = filteredNodes(optList, true, ""); }
    if (!opt) {
        // 面板可能要继续上滑才露出“复制链接”
        swipeUp();
        nap(800, 1200);
        opt = filteredNodes(optList, true, "");
    }
    if (!opt) {
        safeShot("share_no_opt", onLog);
        logMsg(onLog, "没找到分享渠道「" + (channel === "poster" ? "保存海报" : "复制链接") + "」（可在 CFG 里补充文案）");
        try { home(); } catch (e3) {}
        return { ok: false, status: "failed", msg: "没找到分享渠道" };
    }
    logMsg(onLog, "选择渠道：" + safeText(opt));
    tapNode(opt);
    nap(1500, 2200);

    // 6) 关闭分享面板 / 返回
    for (var b = 0; b < 2; b++) {
        try { back(); } catch (e4) {}
        nap(800, 1300);
    }

    // 7) 回任务页核对（任务页或领克 APP 任务页显示完成才算 confirmed）
    if (!onTaskPage) {
        var mine2 = pickBottomTab(CFG.mineTab);
        if (mine2) { tapNode(mine2); nap(CFG.stepMin, CFG.stepMax); }
        var te2 = filteredNodes(CFG.shareTaskEntry, true, CFG.shareTaskEntryExclude);
        if (!te2) {
            swipeUp();
            nap(1000, 1600);
            te2 = filteredNodes(CFG.shareTaskEntry, true, CFG.shareTaskEntryExclude);
        }
        if (te2) {
            tapNode(te2);
            nap(2200, 3200);
            onTaskPage = true;
        }
    }
    var confirmed = false, raw = "";
    if (onTaskPage) {
        var chk = checkShareOnTaskPage();
        confirmed = chk.confirmed;
        raw = chk.text;
        logMsg(onLog, "任务页核对：" + (raw ? raw.substring(0, 90) : "未找到分享任务行") + (confirmed ? "（已完成）" : "（未显示完成）"));
    } else {
        logMsg(onLog, "未能回到任务页核对，到账以领克 APP 任务页与积分为准");
    }
    safeShot(confirmed ? "share_confirmed" : "share_unverified", onLog);
    backToPrev(onLog);
    if (confirmed) return { ok: true, status: "confirmed", msg: "已分享并核对通过", raw: raw };
    return { ok: true, status: "unverified", msg: "已分享，任务页未显示完成", raw: raw };
}

// ============================ 只读：读取爱车页文字（读屏降级） ============================
function readVehicle(opts) {
    var onLog = (opts && opts.onLog) || function () {};
    logMsg(onLog, "正在打开领克APP读取爱车页…");
    if (!openApp(onLog)) {
        safeShot("car_open_fail", onLog);
        return { ok: false, msg: "打开领克APP失败" };
    }
    try { device.keepScreenOn(60 * 1000); } catch (e0) {}

    var tab = pickBottomTab(CFG.acTab);
    if (!tab) tab = bestNode(visibleMatches(CFG.acTab, true));
    if (tab) {
        logMsg(onLog, "进入爱车页：" + safeText(tab));
        tapNode(tab);
        nap(2200, 3200);
    } else {
        var ctl = bestNode(visibleMatches(CFG.acControl, true));
        if (ctl) {
            logMsg(onLog, "点击车控入口：" + safeText(ctl));
            tapNode(ctl);
            nap(2000, 3000);
        } else {
            logMsg(onLog, "未找到爱车/车控入口（可在 CFG.acTab 补充文案）");
        }
    }
    nap(1200, 1800);
    var texts = collectAllTexts(80);
    safeShot("car_page", onLog);
    backToPrev(onLog);
    if (texts.length === 0) {
        return { ok: false, msg: "没读到页面文字（可能未进入爱车页）" };
    }
    logMsg(onLog, "读到 " + texts.length + " 段文字");
    return { ok: true, msg: "已读取爱车页", raw: texts.join(" | ") };
}

// ============================ 只读：从「我的」页读积分（补拉核对用） ============================
// 从屏幕文字里找积分：优先「积分/能量/能量值/Co币」同节点带数字，其次看后面 1~2 个节点是否纯数字
function extractPoints(texts) {
    if (!texts) return null;
    var kw = /积分|能量|能量值|Co\s*币|Co币| Coin/i;
    for (var i = 0; i < texts.length; i++) {
        var t = "" + texts[i];
        if (!kw.test(t)) continue;
        if (/规则|说明|记录|明细|任务|兑换|商城|排行|攻略|怎么|如何|获取|有效期|即将|过期/.test(t)) continue;
        var m = t.match(/(\d[\d,]{0,8})/);
        if (m) return { value: parseInt(m[1].replace(/,/g, ""), 10), raw: t };
        for (var j = i + 1; j <= i + 2 && j < texts.length; j++) {
            var m2 = ("" + texts[j]).trim().match(/^(\d[\d,]{0,8})$/);
            if (m2) return { value: parseInt(m2[1].replace(/,/g, ""), 10), raw: t + " " + texts[j] };
        }
    }
    return null;
}

// 打开领克APP →「我的」→ 读屏找积分/能量数字（只读：不签到、不点任务；不处理登录）
function readPointsUi(opts) {
    var onLog = (opts && opts.onLog) || function () {};
    logMsg(onLog, "正在打开领克APP，从「我的」页读积分…");
    if (!openApp(onLog)) {
        safeShot("points_open_fail", onLog);
        return { ok: false, msg: "打开领克APP失败" };
    }
    try { device.keepScreenOn(2 * 60 * 1000); } catch (e0) {}
    nap(800, 1400);

    // 被顶下线/登录页：不自动登录，只报告
    var loginHints = ["请重新登录", "已在其他设备登录", "去登录", "立即登录", "手机号登录", "验证码登录", "密码登录"];
    if (hasAny(loginHints, false)) {
        logMsg(onLog, "领克APP当前要求重新登录（被脚本的接口登录顶下线），脚本不会自动登录");
        return { ok: false, status: "need_login", msg: "领克APP需要重新登录，无法读屏" };
    }

    var mine = pickBottomTab(CFG.mineTab);
    if (!mine) { sleep(2200); mine = bestNode(visibleMatches(CFG.mineTab, true)); }
    if (!mine) {
        safeShot("points_no_mine", onLog);
        return { ok: false, msg: "未找到「我的」入口" };
    }
    logMsg(onLog, "点击底部「" + safeText(mine) + "」");
    tapNode(mine);
    nap(1800, 2600);

    var found = null;
    for (var round = 0; round < 3 && !found; round++) {
        var texts = collectAllTexts(90);
        found = extractPoints(texts);
        if (!found) {
            logMsg(onLog, "当前屏没看到积分字样，上滑再找（第 " + (round + 1) + " 次）");
            swipeUp();
            nap(1100, 1700);
        }
    }
    if (!found) {
        safeShot("points_not_found", onLog);
        return { ok: false, msg: "没在「我的」页读到积分文字（可在 tasks.js 的 extractPoints 里补充关键词）" };
    }
    logMsg(onLog, "读到积分：" + found.value + "（原文：" + found.raw + "）");
    safeShot("points_read", onLog);
    return { ok: true, value: found.value, raw: found.raw };
}

module.exports = {
    CFG: CFG,
    wakeUnlock: wakeUnlock,
    runCheckin: runCheckin,
    runAircon: runAircon,
    runComfort: runComfort,
    runShare: runShare,
    readVehicle: readVehicle,
    readPointsUi: readPointsUi
};
