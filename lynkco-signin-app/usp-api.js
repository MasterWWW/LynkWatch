/**
 * usp-api.js —— USP 车控接口层（领克 08 / TSP3 平台，纯 HTTP，不需要无障碍、不需要亮屏解锁）
 *
 * 来源：从官方 App 运行时提取的 USP 网关凭据（VehicleSafeKeysConstants），访问 iov-service-api.lynkco.com：
 *   - 签名：阿里云 API 网关 HmacSHA256（x-ca-key / x-ca-nonce / x-ca-timestamp / x-ca-signature）
 *           + x-ca-appcode / x-ca-stage / ca_version:1 / token / Content-MD5 + 原生 gl_dev_* 头
 *   - 车控：POST /api/v1/uspAggregation/climateControl（空调 / 座舱通风 / 座椅加热 / 座椅通风 / 方向盘加热同一接口）
 *           → 返回 data.sessionId → 轮询 POST /api/v1/uspAggregation/controlVehicleResult
 *             operationResult: "3"=已发送(继续等)  "1"=成功  "2"=失败(description 为原因)
 *   - 车况：POST /api/v1/uspAggregation/queryVehicleState（只读）
 *
 * 请求报文（与 App 一致，来自 DEX 反编译的 UspCarControlAirConditionRequest）：
 *   空调开   {clientType:2, platform:"2.0", vin, conditioner:1, operation:1, temp:"23.0", duration:900}
 *   空调关   {clientType:2, platform:"2.0", vin, conditioner:1, operation:2, temp:"23.0", duration:900}
 *   座椅加热 {clientType:2, platform:"2.0", vin, operation:1, heatLevel:1~3, heats:[1主驾|2副驾], duration:900}
 *   座椅关闭 {clientType:2, platform:"2.0", vin, operation:2, heatLevel:0, heats:[1|2], duration:900}
 *   方向盘加热 {clientType:2, platform:"2.0", vin, operation:1, heatLevel:1~3(默认2), heats:[8], duration:900}
 *   方向盘关闭 {clientType:2, platform:"2.0", vin, operation:2, heatLevel:0, heats:[8], duration:900}
 *   座椅通风 {clientType:2, platform:"2.0", vin, operation:1, ventilationLevel:1~3, ventilations:[1主驾|2副驾], duration:900}
 *   通风关闭 {clientType:2, platform:"2.0", vin, operation:2, ventilationLevel:0, ventilations:[1|2], duration:900}
 *   开启后 15 分钟（duration=900 秒）自动关闭。
 *
 * 凭据文件：<数据目录>/usp_keys.json（仅手机本地，勿外传、勿提交公开仓库）
 *   { "getAccessKeyIDNew","getAccessKeySecretNew","getAppCodeNew","getXCaStageNew","getApiBaseUrlNew","vin" }
 * 访问令牌：复用 api_creds.json 的 token（过期时由 lynkco-api.ensureToken 自动续期）。
 *
 * 约束（按产品原则）：
 *   - 只在你明确指定动作时发送（界面按钮 / 计划到点 / usp_command.json 命令文件），不自动执行、不循环重试。
 *   - 同一时刻 USP 只允许一条指令在途：等上一条 operationResult=1 再发下一条；遇到 2422（车辆使用中）/
 *     1005602（已有指令在执行）/ 其它拒绝立即停下并回报，不绕过。
 *
 * 对外接口（module.exports）：
 *   configure(dataDir)  available()  status()
 *   queryVehicleState({onLog}) → {ok,status,msg,data,summary}
 *   sendAction(kind, opts, onLog) → {ok,status,msg,requestId,operationResult,descriptionCode,raw}
 *   runAcSwitch(on, temp, onLog) → {ok,status,msg,source:"usp"}          // 手动空调开 / 关（单条）
 *   runAirBlower(on, onLog) → {ok,status,msg,source:"usp"}              // 座舱通风/空气净化 开 / 关（ventilations:[99], 60 秒后自动关闭）
 *   runRapid(mode, onLog) → {ok,status,msg,source:"usp"}                 // 急速降温 / 急速升温（组合温控，temperature/intelligent）
 *   runAircon({temp,seat,wheel,onLog}) → {ok,status,msg,source:"usp"}     // 空调开 + 可选座椅/方向盘加热（串行）
 *   runComfort({seat,passenger,wheel,seatVent,passengerVent,onLog}) → {ok,status,msg,source:"usp"} // 座椅加热/通风、方向盘加热 开/关
 *   pollCommand()  // 处理 <数据目录>/usp_command.json → 写 usp_command_result.json
 *   queryLogList({startTime,endTime,pageIndex,pageSize,onLog}) → {ok,list,total,...}   // 行车日志列表（只读）
 *   queryLogDetail(tripId,onLog) → {ok,data}                                          // 行程详情 + 完整轨迹 pointPosition（只读）
 */
var lynkcoApi = require("./lynkco-api.js");
var appDefaults = require("./defaults.js");

var DATA_DIR = "/sdcard/LynkCoAutoSignin";
var KEYS_FILE = "/sdcard/LynkCoAutoSignin/usp_keys.json";
var CMD_FILE = "/sdcard/LynkCoAutoSignin/usp_command.json";
var CMD_RESULT_FILE = "/sdcard/LynkCoAutoSignin/usp_command_result.json";

var CONN_TIMEOUT = 20000;
var READ_TIMEOUT = 30000;
var POLL_TIMES = 20;
var POLL_INTERVAL_MS = 4000;

var keysCache = null;

function configure(dataDir) {
    DATA_DIR = dataDir || DATA_DIR;
    KEYS_FILE = DATA_DIR + "/usp_keys.json";
    CMD_FILE = DATA_DIR + "/usp_command.json";
    CMD_RESULT_FILE = DATA_DIR + "/usp_command_result.json";
    keysCache = null;
    return KEYS_FILE;
}

function pad2(n) { return n < 10 ? "0" + n : "" + n; }
function nowStr() {
    var d = new Date();
    return d.getFullYear() + "-" + pad2(d.getMonth() + 1) + "-" + pad2(d.getDate()) + " "
        + pad2(d.getHours()) + ":" + pad2(d.getMinutes()) + ":" + pad2(d.getSeconds());
}

// ============================ 凭据（仅本地文件） ============================
function loadKeys() {
    if (keysCache) return keysCache;
    var k = null;
    try {
        if (files.exists(KEYS_FILE)) k = JSON.parse("" + files.read(KEYS_FILE));
    } catch (e) { k = null; }
    if (!k || typeof k !== "object") k = {};
    // 应用级 USP 网关密钥随应用内置（新设备无需手工拷贝）；VIN 属于个人车辆信息，不内置，在「账号登录」里填写。
    var dk = (appDefaults && appDefaults.uspKeys) || {};
    for (var d in dk) {
        if (Object.prototype.hasOwnProperty.call(dk, d) && !k[d]) k[d] = dk[d];
    }
    keysCache = k;
    return k;
}

function reload() { keysCache = null; return loadKeys(); }

function available() {
    var k = loadKeys();
    return !!(k.getAccessKeyIDNew && k.getAccessKeySecretNew && k.getAppCodeNew &&
        k.getXCaStageNew && k.getApiBaseUrlNew && k.vin);
}

function status() {
    var k = loadKeys();
    var base = "" + (k.getApiBaseUrlNew || "");
    return {
        available: available(),
        hasKeys: !!(k.getAccessKeyIDNew && k.getAccessKeySecretNew && k.getAppCodeNew),
        hasVin: !!k.vin,
        baseUrl: base,
        filePath: KEYS_FILE,
        vinTail: k.vin ? ("" + k.vin).slice(-4) : ""
    };
}

function getVin() {
    return "" + (loadKeys().vin || "");
}

/** 保存个人车辆 VIN（同时把内置的应用级密钥一并落盘到 usp_keys.json）；只接受 17 位字母数字 */
function saveVin(vin) {
    var v = ("" + (vin || "")).replace(/^\s+|\s+$/g, "").toUpperCase();
    if (!/^[A-HJ-NPR-Z0-9]{17}$/.test(v)) return { ok: false, msg: "VIN 应为 17 位字母数字（不含 I/O/Q）" };
    try {
        var k = loadKeys();
        k.vin = v;
        k.savedAt = nowStr().substring(0, 10);
        keysCache = k;
        try { files.ensureDir(DATA_DIR + "/"); } catch (e0) {}
        files.write(KEYS_FILE, JSON.stringify(k));
        return { ok: true };
    } catch (e) {
        keysCache = null;
        return { ok: false, msg: "保存 VIN 失败：" + e };
    }
}

/** 清除本机保存的个人 VIN（退出登录时调用；保留内置应用级密钥） */
function clearVin() {
    try {
        var k = loadKeys();
        delete k.vin;
        delete k.savedAt;
        keysCache = k;
        try { files.ensureDir(DATA_DIR + "/"); } catch (e0) {}
        files.write(KEYS_FILE, JSON.stringify(k));
        return { ok: true };
    } catch (e) {
        keysCache = null;
        return { ok: false, msg: "清除 VIN 失败：" + e };
    }
}

// ============================ 编解码 / 摘要 ============================
function utf8Bytes(s) { return new java.lang.String("" + s).getBytes("UTF-8"); }
function b64(bytes) { return "" + android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP); }

function md5Base64(s) {
    var md = java.security.MessageDigest.getInstance("MD5");
    return b64(md.digest(utf8Bytes(s)));
}

function hmacSha256Base64(key, msg) {
    var mac = javax.crypto.Mac.getInstance("HmacSHA256");
    var sk = new javax.crypto.spec.SecretKeySpec(utf8Bytes(key), "HmacSHA256");
    mac.init(sk);
    return b64(mac.doFinal(utf8Bytes(msg)));
}

function uuidStr() { return "" + java.util.UUID.randomUUID().toString(); }

// ============================ HTTP（java.net.HttpURLConnection） ============================
function readAllText(is) {
    if (!is) return "";
    var reader = new java.io.BufferedReader(new java.io.InputStreamReader(is, "UTF-8"));
    var sb = new java.lang.StringBuilder();
    var line;
    while ((line = reader.readLine()) !== null) sb.append("" + line);
    try { reader.close(); } catch (e) {}
    return "" + sb.toString();
}

function httpOnce(method, url, headers, bodyStr) {
    var conn = (new java.net.URL(url)).openConnection();
    try {
        conn.setRequestMethod(String(method).toUpperCase());
        conn.setConnectTimeout(CONN_TIMEOUT);
        conn.setReadTimeout(READ_TIMEOUT);
        conn.setInstanceFollowRedirects(false);
        conn.setUseCaches(false);
        for (var k in headers) {
            if (!Object.prototype.hasOwnProperty.call(headers, k)) continue;
            try { conn.setRequestProperty(k, "" + headers[k]); } catch (eH) {}
        }
        if (bodyStr !== null && bodyStr !== undefined) {
            var bytes = utf8Bytes(bodyStr);
            conn.setDoOutput(true);
            conn.setFixedLengthStreamingMode(bytes.length);
            var os = conn.getOutputStream();
            os.write(bytes);
            os.flush();
            os.close();
        }
        var code = conn.getResponseCode();
        var stream = (code >= 400) ? conn.getErrorStream() : conn.getInputStream();
        return { status: code, text: readAllText(stream) };
    } finally {
        try { conn.disconnect(); } catch (eD) {}
    }
}

function httpRequest(method, url, headers, bodyStr) {
    var lastErr = null;
    for (var attempt = 0; attempt <= 2; attempt++) {
        try {
            return httpOnce(method, url, headers, bodyStr);
        } catch (e) {
            lastErr = e;
            if (attempt < 2) { try { sleep(3000); } catch (eS) {} }
        }
    }
    throw lastErr || new Error("网络请求失败");
}

// ============================ USP 网关请求 ============================
// 复刻 Python usp_ct.usp_post：阿里云网关 HMAC-SHA256 签名 + SWXGateway 头
function uspPost(path, bodyObj, onLog) {
    var k = loadKeys();
    if (!available()) throw new Error("USP 凭据未配置（usp_keys.json 缺失密钥或 vin）");
    var c = lynkcoApi.getToken({ onLog: onLog });          // 必要时自动续期
    var token = c.token || "";
    var appKey = "" + k.getAccessKeyIDNew;
    var appSecret = "" + k.getAccessKeySecretNew;
    var appCode = "" + k.getAppCodeNew;
    var stage = "" + k.getXCaStageNew;
    var base = ("" + k.getApiBaseUrlNew).replace(/\/+$/, "");
    var raw = JSON.stringify(bodyObj);

    var accept = "application/json";
    var ctype = "application/json; charset=UTF-8";
    var date = new Date().toUTCString();
    var nonce = uuidStr();
    var ts = "" + new Date().getTime();
    var md5 = md5Base64(raw);
    var items = [["x-ca-key", appKey], ["x-ca-nonce", nonce], ["x-ca-timestamp", ts]];
    var sts = "POST\n" + accept + "\n" + md5 + "\n" + ctype + "\n" + date + "\n";
    for (var i = 0; i < items.length; i++) sts += items[i][0] + ":" + items[i][1] + "\n";
    sts += path;
    var sig = hmacSha256Base64(appSecret, sts);

    var headers = {
        "Accept": accept,
        "Content-Type": ctype,
        "Date": date,
        "Content-MD5": md5,
        "x-ca-key": appKey,
        "x-ca-nonce": nonce,
        "x-ca-timestamp": ts,
        "x-ca-signature-method": "HmacSHA256",
        "x-ca-signature-headers": "x-ca-key,x-ca-nonce,x-ca-timestamp",
        "x-ca-signature": sig,
        "x-ca-appcode": appCode,
        "x-ca-stage": stage,
        "ca_version": "1",
        "token": token
    };
    // 原生 App 头（与 lynkco-api 的 nativeAppHeaders 一致，USP 网关只要求签名头，带上保持一致）
    var cNative = c || {};
    var userAgent = "CA_iOS_SDK_2.0";
    headers["User-Agent"] = userAgent;
    headers["appVersionCode"] = "4.2.8";
    headers["appVersionName"] = "40208072";
    headers["publicPlatform"] = "iOS";
    headers["gl_dev_name"] = "iPhone";
    headers["gl_dev_model"] = "iPhone 15 Pro";
    headers["gl_dev_brand"] = "Apple";
    headers["gl_dev_platform"] = "iOS";
    headers["gl_os_version"] = "27.0.1";
    headers["gl_app_version"] = "4.2.8";
    headers["gl_app_build"] = "40208072";
    headers["gl_dev_id"] = "" + (cNative.deviceId || "");

    var resp = httpRequest("POST", base + path, headers, raw);
    var j = null;
    try { j = JSON.parse("" + resp.text); } catch (e) {
        return { status: resp.status, json: null, text: "" + resp.text };
    }
    return { status: resp.status, json: j, text: "" + resp.text };
}

function errText(e) { return "" + (e && e.message ? e.message : e); }

// ============================ 结果轮询 ============================
function pollResult(sessionId, onLog) {
    var last = null;
    for (var i = 0; i < POLL_TIMES; i++) {
        try { sleep(POLL_INTERVAL_MS); } catch (eS) {}
        var r;
        try {
            r = uspPost("/api/v1/uspAggregation/controlVehicleResult", { clientType: 2, requestId: sessionId }, onLog);
        } catch (e) {
            last = { ok: false, status: "failed", msg: "轮询结果请求异常：" + errText(e) };
            continue;
        }
        var j = r.json || {};
        var d = j.data || {};
        var op = (d.operationResult === null || d.operationResult === undefined) ? "" : ("" + d.operationResult);
        var desc = "" + (d.description || "");
        var dcode = "" + (d.descriptionCode || "");
        if (j.code !== "success") {
            return { ok: false, status: "failed", msg: (j.message || j.msg || ("轮询失败 " + j.code)), code: j.code, operationResult: op, descriptionCode: dcode };
        }
        last = { ok: false, status: "pending", msg: desc || "指令已发送，等待车辆执行", operationResult: op, descriptionCode: dcode };
        if (op === "1") {
            return { ok: true, status: "ok", msg: desc || "已执行", operationResult: op, descriptionCode: dcode };
        }
        if (op === "2") {
            return {
                ok: false,
                status: (dcode === "2422" ? "blocked_in_use" : "failed"),
                msg: desc || "车辆拒绝执行",
                operationResult: op,
                descriptionCode: dcode
            };
        }
        // op === "3"（已发送）或空：继续等
    }
    return { ok: false, status: "timeout", msg: (last && last.msg ? last.msg : "指令已受理，但等待执行结果超时"), operationResult: (last && last.operationResult) || "" };
}

// ============================ 动作 → 报文 ============================
var SEAT_POS = { driver: 1, passenger: 2, left: 1, right: 2, wheel: 8 };

function normalizeTemp(t) {
    var n = parseFloat(t);
    if (isNaN(n)) n = 24;
    if (n < 16) n = 16;
    if (n > 30) n = 30;
    // 0.5 步进
    n = Math.round(n * 2) / 2;
    var s = "" + n;
    if (s.indexOf(".") < 0) s += ".0";
    return s;
}

function buildClimateBody(kind, o) {
    o = o || {};
    var k = loadKeys();
    var vin = "" + k.vin;
    var b = { clientType: 2, platform: "2.0", vin: vin };
    if (kind === "ac_on") {
        b.conditioner = 1; b.operation = 1; b.temp = normalizeTemp(o.temp); b.duration = 900;
    } else if (kind === "ac_off") {
        b.conditioner = 1; b.operation = 2; b.temp = normalizeTemp(o.temp); b.duration = 900;
    } else if (kind === "air_on" || kind === "air_off") {
        // 官方 RealControlService.airBlowerOperate：座舱通风/空气净化 ventilations:[99]、2 档、60 秒自动关闭
        b.operation = kind === "air_on" ? 1 : 2;
        b.ventilationLevel = 2;
        b.ventilations = [99];
        b.duration = 60;
    } else if (kind === "wheel_on") {
        var wlv = parseInt(o.level, 10);
        if (!(wlv >= 1 && wlv <= 3)) wlv = 2;
        b.operation = 1; b.heatLevel = wlv; b.heats = [8]; b.duration = 900;
    } else if (kind === "wheel_off") {
        b.operation = 2; b.heatLevel = 0; b.heats = [8]; b.duration = 900;
    } else if (kind === "seat_on") {
        var lv = parseInt(o.level, 10);
        if (!(lv >= 1 && lv <= 3)) lv = 1;
        var pos = SEAT_POS[o.position] || parseInt(o.position, 10) || 1;
        b.operation = 1; b.heatLevel = lv; b.heats = [pos]; b.duration = 900;
    } else if (kind === "seat_off") {
        var posOff = SEAT_POS[o.position] || parseInt(o.position, 10) || 1;
        b.operation = 2; b.heatLevel = 0; b.heats = [posOff]; b.duration = 900;
    } else if (kind === "vent_on") {
        // 官方 RealControlService.seatVentilationOperate：operation=1, ventilationLevel=档位, ventilations=[位置], duration=900
        var vlv = parseInt(o.level, 10);
        if (!(vlv >= 1 && vlv <= 3)) vlv = 1;
        var vpos = SEAT_POS[o.position] || parseInt(o.position, 10) || 1;
        b.operation = 1; b.ventilationLevel = vlv; b.ventilations = [vpos]; b.duration = 900;
    } else if (kind === "vent_off") {
        var vposOff = SEAT_POS[o.position] || parseInt(o.position, 10) || 1;
        b.operation = 2; b.ventilationLevel = 0; b.ventilations = [vposOff]; b.duration = 900;
    } else {
        return null;
    }
    return b;
}

var ACTION_LABEL = {
    ac_on: "空调开启", ac_off: "空调关闭",
    air_on: "座舱通风开启", air_off: "座舱通风关闭",
    wheel_on: "方向盘加热开启", wheel_off: "方向盘加热关闭",
    seat_on: "座椅加热开启", seat_off: "座椅加热关闭",
    vent_on: "座椅通风开启", vent_off: "座椅通风关闭"
};

function actionLabel(kind, opts) {
    var lv = parseInt((opts || {}).level, 10);
    if (lv >= 1 && lv <= 3) {
        if (kind === "wheel_on") return "方向盘加热开启 " + lv + " 档";
        if (kind === "seat_on") return "座椅加热开启 " + lv + " 档";
        if (kind === "vent_on") return "座椅通风开启 " + lv + " 档";
    }
    return ACTION_LABEL[kind] || kind;
}

function log(onLog, m) { try { if (onLog) onLog(m); } catch (e) {} }

/**
 * 发送一条车控指令并等待车辆执行结果（串行：内部会轮询到有明确结果才返回）
 * kind: ac_on | ac_off | wheel_on | wheel_off | seat_on | seat_off
 */
function sendAction(kind, opts, onLog) {
    var label = actionLabel(kind, opts);
    var body = buildClimateBody(kind, opts);
    if (!body) return { ok: false, status: "bad_action", msg: "未知动作：" + kind };
    return sendControlRequest("/api/v1/uspAggregation/climateControl", body, label, onLog);
}

/** 通用车控请求：POST 网关 → 取 data.sessionId → 轮询 controlVehicleResult 到明确结果 */
function sendControlRequest(path, body, label, onLog) {
    if (!available()) return { ok: false, status: "unavailable", msg: "USP 凭据未配置" };
    log(onLog, "[接口] " + label + " 请求已发送，等待车辆执行…");
    var r;
    try {
        r = uspPost(path, body, onLog);
    } catch (e) {
        return { ok: false, status: "failed", msg: label + " 请求异常：" + errText(e) };
    }
    var j = r.json || {};
    if (j.code !== "success") {
        var emsg = "" + (j.message || j.msg || ("HTTP " + r.status + " " + (r.text || "").substring(0, 80)));
        var busy = emsg.indexOf("已有指令在执行") >= 0;
        return {
            ok: false, status: busy ? "busy" : "failed",
            msg: label + " 未受理：" + emsg, code: j.code || ("http_" + r.status)
        };
    }
    var sid = "";
    if (j.data && typeof j.data === "object") sid = j.data.sessionId || j.data.requestId || "";
    if (!sid) return { ok: false, status: "failed", msg: label + " 网关未返回 sessionId", raw: j };
    var pr = pollResult(sid, onLog);
    var out = {
        ok: !!pr.ok,
        status: pr.status,
        msg: (pr.ok ? "√ " : "× ") + label + "：" + pr.msg,
        requestId: sid,
        operationResult: pr.operationResult || "",
        descriptionCode: pr.descriptionCode || ""
    };
    log(onLog, "[接口] " + out.msg);
    return out;
}

// 若上一条指令还在途（busy），等几秒后重试一次（仍失败就如实返回）
function sendActionRetry(kind, opts, onLog) {
    var r = sendAction(kind, opts, onLog);
    if (r.status === "busy") {
        log(onLog, "[接口] 有指令在执行，等 6 秒后重试一次…");
        try { sleep(6000); } catch (e) {}
        r = sendAction(kind, opts, onLog);
    }
    return r;
}

/**
 * 手动空调开 / 关（单条）：on=true 按 temp 开启；on=false 关闭。
 * 同一时刻只允许一条指令在途，busy 时等 6 秒重试一次；遇 2422 等拒绝原样返回。
 */
function runAcSwitch(on, temp, onLog) {
    var t = parseFloat(temp);
    if (!(t >= 16 && t <= 30)) t = 24;
    t = Math.round(t * 2) / 2;
    var r = sendActionRetry(on ? "ac_on" : "ac_off", { temp: t }, onLog);
    r.source = "usp";
    return r;
}

// 座舱通风 / 空气净化 开 / 关（官方 airBlowerOperate：ventilations:[99]、ventilationLevel:2、duration:60，开启约 1 分钟后自动关闭）
function runAirBlower(on, onLog) {
    var r = sendActionRetry(on ? "air_on" : "air_off", {}, onLog);
    r.source = "usp";
    return r;
}

// ============================ 急速降温 / 急速升温（组合温控） ============================
// 官方 App：DragRecyclerAdapter.quickFastCool/quickFastHeat → CombinedEnvUtil.getFastCoolClimate/getFastHeartClimate
//          → RealControlService.iovTemperature → UspRealControlServiceImpl → POST /api/v1/uspAggregation/temperature/intelligent
// 报文（UspCarControlTempRequest）：paa=0 立即(type=3)，duration=90(15×6)；空调取能力范围两端 15.5 / 28.5；
//   降温：座椅通风 1/2 档位 3 + 车窗透气；升温：座椅加热 1/2 档位 3 + 方向盘加热。paaSw 方向盘 / paaVlt 车窗透气。
// 说明：08 能力表「远程空调控制」含 seatvent/seatheat 1~3、前后排、空调范围 15.5|28.5；组合温控为 TSP3 特性。
//       实际是否被车端接受需实车下发验证，若被拒会按规则停下并回报。
function buildRapidBody(mode) {
    var k = loadKeys();
    var b = {
        clientType: 2, platform: "2.0", vin: "" + k.vin,
        paa: 0, type: 3, duration: 90,
        paaAc: true
    };
    if (mode === "cool") {
        b.paaAcTemp = "15.5";
        b.paaSw = false;
        b.paaVlt = true;
        b.paaVltPos = 8;
        b.paaVltDuration = 60;
        b.paaVentilation = [11, 19];
        b.paaVentilationValue = 3;
    } else if (mode === "heat") {
        b.paaAcTemp = "28.5";
        b.paaSw = true;
        b.paaVlt = false;
        b.paaHeat = [11, 19];
        b.paaHeatValue = 3;
    } else {
        return null;
    }
    return b;
}

function runRapid(mode, onLog) {
    var body = buildRapidBody(mode);
    if (!body) return { ok: false, status: "bad_action", msg: "未知模式：" + mode };
    var label = mode === "cool" ? "急速降温" : "急速升温";
    var r = sendControlRequest("/api/v1/uspAggregation/temperature/intelligent", body, label, onLog);
    if (r.status === "busy") {
        log(onLog, "[接口] 有指令在执行，等 6 秒后重试一次…");
        try { sleep(6000); } catch (e) {}
        r = sendControlRequest("/api/v1/uspAggregation/temperature/intelligent", body, label, onLog);
    }
    r.source = "usp";
    return r;
}

// ============================ 组合动作 ============================
/** 空调开启 + 可选主驾座椅加热 / 方向盘加热（串行；15 分钟自动关） */
function runAircon(o) {
    o = o || {};
    var onLog = o.onLog || function () {};
    var temp = parseInt(o.temp, 10);
    if (!(temp >= 16 && temp <= 30)) temp = 24;
    var seat = parseInt(o.seat, 10);
    if (!(seat >= 1 && seat <= 3)) seat = 0;
    // wheel：true 按 2 档（旧行为）；数字 1~3 按档位
    var wheelLv = 0;
    if (o.wheel === true) wheelLv = 2;
    else if (o.wheel) {
        wheelLv = parseInt(o.wheel, 10);
        if (!(wheelLv >= 1 && wheelLv <= 3)) wheelLv = 2;
    }

    var r1 = sendAction("ac_on", { temp: temp }, onLog);
    if (!r1.ok) {
        return { ok: false, status: r1.status, msg: r1.msg, source: "usp" };
    }
    var parts = ["空调已开启，设定 " + temp + "°C"];
    var failed = false;
    if (seat > 0) {
        var r2 = sendActionRetry("seat_on", { level: seat, position: "driver" }, onLog);
        if (r2.ok) parts.push("主驾座椅加热 " + seat + " 档已开");
        else { failed = true; parts.push("主驾座椅加热未成功（" + r2.msg + "）"); }
    }
    if (wheelLv > 0) {
        var r3 = sendActionRetry("wheel_on", { level: wheelLv }, onLog);
        if (r3.ok) parts.push("方向盘加热 " + wheelLv + " 档已开");
        else { failed = true; parts.push("方向盘加热未成功（" + r3.msg + "）"); }
    }
    var msg = parts.join("；") + "（15 分钟后自动关闭）";
    return { ok: true, status: failed ? "partial" : "ok", msg: msg, source: "usp" };
}

/** 舒适控制：seat / passenger / wheel 传 1~3 开（档位）或 0 关；wheel 也兼容 true(2档)/false(关)；
 *  seatVent / passengerVent 为座椅通风（1~3 档 / 0 关，报文 ventilationLevel + ventilations）；undefined 不动 */
function runComfort(o) {
    o = o || {};
    var onLog = o.onLog || function () {};
    var todo = [];
    if (o.seat !== undefined && o.seat !== null) {
        var sv = parseInt(o.seat, 10);
        if (sv >= 1) { sv = sv > 3 ? 3 : sv; todo.push(["seat_on", { level: sv, position: "driver" }, "主驾座椅加热 " + sv + " 档"]); }
        else if (sv === 0) todo.push(["seat_off", { position: "driver" }, "主驾座椅加热关闭"]);
    }
    if (o.passenger !== undefined && o.passenger !== null) {
        var pv = parseInt(o.passenger, 10);
        if (pv >= 1) { pv = pv > 3 ? 3 : pv; todo.push(["seat_on", { level: pv, position: "passenger" }, "副驾座椅加热 " + pv + " 档"]); }
        else if (pv === 0) todo.push(["seat_off", { position: "passenger" }, "副驾座椅加热关闭"]);
    }
    if (o.seatVent !== undefined && o.seatVent !== null) {
        var vsv = parseInt(o.seatVent, 10);
        if (vsv >= 1) { vsv = vsv > 3 ? 3 : vsv; todo.push(["vent_on", { level: vsv, position: "driver" }, "主驾座椅通风 " + vsv + " 档"]); }
        else if (vsv === 0) todo.push(["vent_off", { position: "driver" }, "主驾座椅通风关闭"]);
    }
    if (o.passengerVent !== undefined && o.passengerVent !== null) {
        var vpv = parseInt(o.passengerVent, 10);
        if (vpv >= 1) { vpv = vpv > 3 ? 3 : vpv; todo.push(["vent_on", { level: vpv, position: "passenger" }, "副驾座椅通风 " + vpv + " 档"]); }
        else if (vpv === 0) todo.push(["vent_off", { position: "passenger" }, "副驾座椅通风关闭"]);
    }
    if (o.wheel === true) todo.push(["wheel_on", { level: 2 }, "方向盘加热 2 档"]);
    else if (o.wheel === false) todo.push(["wheel_off", {}, "方向盘加热关闭"]);
    else if (o.wheel !== undefined && o.wheel !== null) {
        var wv = parseInt(o.wheel, 10);
        if (wv >= 1) { wv = wv > 3 ? 3 : wv; todo.push(["wheel_on", { level: wv }, "方向盘加热 " + wv + " 档"]); }
        else if (wv === 0) todo.push(["wheel_off", {}, "方向盘加热关闭"]);
    }
    if (todo.length === 0) return { ok: false, status: "bad_action", msg: "没有要执行的舒适控制动作", source: "usp" };

    var okMsg = [], badMsg = [];
    for (var i = 0; i < todo.length; i++) {
        var r = sendActionRetry(todo[i][0], todo[i][1], onLog);
        if (r.ok) okMsg.push(todo[i][2]);
        else badMsg.push(todo[i][2] + "未成功（" + r.msg + "）");
        if (i < todo.length - 1) { try { sleep(3000); } catch (eS) {} }
    }
    if (okMsg.length > 0) {
        var m = okMsg.join("；") + (badMsg.length ? "；" + badMsg.join("；") : "") + "（15 分钟内有效/自动关闭）";
        return { ok: true, status: badMsg.length ? "partial" : "ok", msg: m, source: "usp" };
    }
    return { ok: false, status: "failed", msg: badMsg.join("；"), source: "usp" };
}

// ============================ 快捷车控：车锁 / 车窗 / 尾门 / 寻车 ============================
// 报文与官方 App 4.2.8 的 UspCarDoorControlRequest / UspCarControlWindowRequest / UspCarControlFindRequest 一致：
//   车锁 POST /api/v1/uspAggregation/doorControl        {clientType:2, platform:"2.0", vin, positions:[0], operation:1解锁 / 2锁车}
//   尾门 POST /api/v1/uspAggregation/doorControl        {clientType:2, platform:"2.0", vin, targets:[1], operation:1打开}
//        （官方 App 只有「打开尾门」一个动作，没有关闭）
//   车窗 POST /api/v1/uspAggregation/windowControl      {clientType:2, platform:"2.0", vin, position:[p], operation:1开 / 2关}
//        p=1 全部车窗（带 percent:100/0）、2 天窗、3 遮阳帘、4 车窗透气（留缝）
//   寻车 POST /api/v1/uspAggregation/searchVehicleLight {clientType:2, platform:"2.0", vin, operation:1鸣笛 / 2闪灯 / 3闪灯+鸣笛}
// 全部为写操作：只在用户在界面上点选并二次确认后调用；遇车辆拒绝 / 安全验证原样返回，不重试其它通道。
function baseCtrlBody() {
    var k = loadKeys();
    return { clientType: 2, platform: "2.0", vin: "" + k.vin };
}

function sendCtrlWithRetry(path, body, label, onLog) {
    var r = sendControlRequest(path, body, label, onLog);
    if (r.status === "busy") {
        log(onLog, "[接口] 有指令在执行，等 6 秒后重试一次…");
        try { sleep(6000); } catch (e) {}
        r = sendControlRequest(path, body, label, onLog);
    }
    r.source = "usp";
    return r;
}

function runDoorLock(lock, onLog) {
    var b = baseCtrlBody();
    b.positions = [0];
    b.operation = lock ? 2 : 1;
    return sendCtrlWithRetry("/api/v1/uspAggregation/doorControl", b, lock ? "锁车" : "解锁车辆", onLog);
}

function runTrunkOpen(onLog) {
    var b = baseCtrlBody();
    b.targets = [1];
    b.operation = 1;
    return sendCtrlWithRetry("/api/v1/uspAggregation/doorControl", b, "打开尾门", onLog);
}

function runWindowCtrl(target, open, onLog) {
    var posMap = { window: 1, sunroof: 2, curtain: 3, vent: 4 };
    var nameMap = { window: "全部车窗", sunroof: "天窗", curtain: "遮阳帘", vent: "车窗透气" };
    var pos = posMap[target];
    if (!pos) return { ok: false, status: "bad_action", msg: "未知车窗位置：" + target, source: "usp" };
    var b = baseCtrlBody();
    b.position = [pos];
    b.operation = open ? 1 : 2;
    if (target === "window") b.percent = open ? 100 : 0;
    var label = (open ? "开启" : "关闭") + nameMap[target];
    return sendCtrlWithRetry("/api/v1/uspAggregation/windowControl", b, label, onLog);
}

function runFindCar(mode, onLog) {
    var opMap = { honk: 1, flash: 2, both: 3 };
    var nameMap = { honk: "寻车鸣笛", flash: "寻车闪灯", both: "寻车闪灯+鸣笛" };
    var op = opMap[mode];
    if (!op) return { ok: false, status: "bad_action", msg: "未知寻车模式：" + mode, source: "usp" };
    var b = baseCtrlBody();
    b.operation = op;
    return sendCtrlWithRetry("/api/v1/uspAggregation/searchVehicleLight", b, nameMap[mode], onLog);
}

// ============================ 只读车况 ============================
function queryVehicleState(o) {
    o = o || {};
    var onLog = o.onLog || function () {};
    if (!available()) return { ok: false, status: "unavailable", msg: "USP 凭据未配置" };
    var k = loadKeys();
    try {
        var r = uspPost("/api/v1/uspAggregation/queryVehicleState",
            { clientType: 2, dataTypeList: ["all"], statusType: o.statusType || "local", vin: "" + k.vin }, onLog);
        var j = r.json || {};
        if (j.code !== "success") {
            return { ok: false, status: "failed", msg: (j.message || j.msg || ("HTTP " + r.status)), raw: j };
        }
        var d = j.data || {};
        var b = d.basicVehicleStatus || {};
        var cs = d.vehicleClimateStatus || {};
        var env = d.vehicleEnvironmentStatus || {};
        var loc = d.vehicleLocationStatus || {};
        var ut = d.updateTime || 0;
        var timeStr = "";
        try {
            var dd = new Date(ut);
            timeStr = pad2(dd.getHours()) + ":" + pad2(dd.getMinutes()) + ":" + pad2(dd.getSeconds());
        } catch (eT) {}
        var summary = {
            updateTime: timeStr,
            usageMode: b.usageMode,
            preClimateActive: b.preClimateActive,
            airBlowerActive: cs.airBlowerActive,
            defrostActive: cs.defrostActive,
            steerWhlHeatgAvlSts: cs.steerWhlHeatgAvlSts,
            drvHeatSts: cs.drvHeatSts,
            passHeatingSts: cs.passHeatingSts,
            chargeLevelPct: b.chargeLevelPct,
            fuelLevelPct: b.fuelLevelPct,
            chargeLevel: b.chargeLevel,
            fuelLevel: b.fuelLevel,
            // 续航（km）：distanceToEmptyOnBatteryOnly=纯电续航；distanceToEmpty=燃油续航
            elecRange: b.distanceToEmptyOnBatteryOnly,
            fuelRange: b.distanceToEmpty,
            interiorTemp: env.interiorTemp,
            exteriorTemp: env.exteriorTemp,
            humidity: env.relHumSts,
            rapidCoolingActive: cs.rapidCoolingActive,
            rapidWarmingActive: cs.rapidWarmingActive,
            // 车辆定位（只读，来自 vehicleLocationStatus）：
            //   latitude/longitude/altitude 字符串坐标；marsCoordinates=false 表示 WGS84(GPS) 坐标（true 为 GCJ-02）
            //   posCanBeTrusted 定位是否可信；carLocatorStatUploadEn 车辆定位上传开关（关时位置可能不是最新）
            latitude: loc.latitude,
            longitude: loc.longitude,
            altitude: loc.altitude,
            marsCoordinates: loc.marsCoordinates,
            posCanBeTrusted: loc.posCanBeTrusted,
            carLocatorStatUploadEn: loc.carLocatorStatUploadEn,
            updateTimeMs: ut,
            // 车辆健康（只读，来自同一份车况返回；供车控页「车辆状态 → 车辆健康」页展示）：
            //   胎压 kPa / 胎温 °C / 胎压预警（0 或 7=正常，其余=预警）
            //   保养：距保养里程 km / 天数 / 发动机运行小时 / 保养警告状态
            //   油液液位状态码：0 正常、1 偏低、2 过低、3/4 偏高（机油 3/4=偏高）、7 未知
            //   PM2.5：车内/车外数值（内部分级按国标：≤35 优、≤75 良、≤115 轻度、≤150 中度、≤250 重度、>250 严重）
            //   车锁/车窗状态：centralLockingStatus 1=已锁、0=解锁；doorLockStatus* 2=已锁；winPos/sunroofPos/curtainPos 0=关闭
            health: (function () {
                var ty = d.vehicleTyreStatus || {};
                var mt = d.vehicleMaintainStatus || {};
                var eng = d.vehicleEngineStatus || {};
                var dc = d.vehicleDoorCoverStatus || {};
                var win = d.vehicleWindowStatus || {};
                var run = d.vehicleRunningStatus || {};
                return {
                    tyre: {
                        fl: { p: ty.tyreStatusDriver, t: ty.tyreTempDriver, w: ty.tyrePreWarningDriver },
                        fr: { p: ty.tyreStatusPassenger, t: ty.tyreTempPassenger, w: ty.tyrePreWarningPassenger },
                        rl: { p: ty.tyreStatusDriverRear, t: ty.tyreTempDriverRear, w: ty.tyrePreWarningDriverRear },
                        rr: { p: ty.tyreStatusPassengerRear, t: ty.tyreTempPassengerRear, w: ty.tyrePreWarningPassengerRear }
                    },
                    maint: {
                        distanceToService: mt.distanceToService,
                        daysToService: mt.daysToService,
                        engineHrsToService: mt.engineHrsToService,
                        serviceWarningStatus: mt.serviceWarningStatus,
                        odometer: (run.odometer === null || run.odometer === undefined) ? b.odometer : run.odometer
                    },
                    fluids: {
                        // 机油液位在 vehicleMaintainStatus.engineOilLevelStatus（不是 vehicleEngineStatus）
                        oil: mt.engineOilLevelStatus,
                        coolant: eng.engineCoolantLevelStatus,
                        brake: eng.brakeFluidLevelStatus,
                        washer: eng.washerFluidLevelStatus
                    },
                    pm25: {
                        interior: env.interiorPM25,
                        interiorLevel: env.interiorPM25Level,
                        exterior: env.exteriorPM25
                    },
                    locks: {
                        centralLockingStatus: dc.centralLockingStatus,
                        doorLockDriver: dc.doorLockStatusDriver,
                        doorLockPassenger: dc.doorLockStatusPassenger,
                        doorLockDriverRear: dc.doorLockStatusDriverRear,
                        doorLockPassengerRear: dc.doorLockStatusPassengerRear,
                        trunkOpenStatus: dc.trunkOpenStatus,
                        trunkLockStatus: dc.trunkLockStatus,
                        // 四门开闭（用于 3D 车模动画；1=开）
                        doorOpenDriver: dc.doorOpenStatusDriver,
                        doorOpenPassenger: dc.doorOpenStatusPassenger,
                        doorOpenDriverRear: dc.doorOpenStatusDriverRear,
                        doorOpenPassengerRear: dc.doorOpenStatusPassengerRear,
                        winPosDriver: win.winPosDriver,
                        winPosPassenger: win.winPosPassenger,
                        winPosDriverRear: win.winPosDriverRear,
                        winPosPassengerRear: win.winPosPassengerRear,
                        sunroofPos: win.sunroofPos,
                        curtainPos: win.curtainPos
                    }
                };
            })()
        };
        return { ok: true, status: "ok", msg: "车况已读取（" + timeStr + "）", data: d, summary: summary };
    } catch (e) {
        return { ok: false, status: "failed", msg: "车况查询异常：" + errText(e) };
    }
}

// ============================ 只读：行车日志（行程列表 / 轨迹详情） ============================
// 接口来自官方 UspLynkCoContributeProxyImpl（同走 USP 网关签名 + token）：
//   列表 POST /api/v1/uspAggregation/queryLogList   {vin, clientType:2, startDateTime, endDateTime, pageSize, pageIndex, version:1}
//        （实测 version 必须为 1；version=2 返回 gbop.request.error 网络错误）
//   详情 POST /api/v1/uspAggregation/queryLogDetail {vin, clientType:2, id:<tripId>, version:1}
//        完整轨迹点数组在 data.pointPosition（每点 latitude/longitude/altitude/updateTime/speed/direction），
//        data.trackpoints 只含起止 2 个点。官方 App 把轨迹点按 GPS(WGS84) → GCJ-02 转换后绘制。
// 只读接口，不会改动车辆。
function queryLogList(o) {
    o = o || {};
    var onLog = o.onLog || function () {};
    if (!available()) return { ok: false, status: "unavailable", msg: "USP 凭据未配置" };
    var k = loadKeys();
    var end = parseInt(o.endTime, 10) || new Date().getTime();
    var start = parseInt(o.startTime, 10) || (end - 30 * 86400000);   // 默认最近 30 天（与官方 App 一致）
    var pageSize = parseInt(o.pageSize, 10);
    if (!(pageSize >= 1 && pageSize <= 50)) pageSize = 10;
    var pageIndex = parseInt(o.pageIndex, 10);
    if (!(pageIndex >= 1)) pageIndex = 1;
    var body = {
        vin: "" + k.vin, clientType: 2,
        startDateTime: start, endDateTime: end,
        pageSize: pageSize, pageIndex: pageIndex, version: 1
    };
    try {
        var r = uspPost("/api/v1/uspAggregation/queryLogList", body, onLog);
        var j = r.json || {};
        if (j.code !== "success") {
            return { ok: false, status: "failed", msg: (j.message || j.msg || ("HTTP " + r.status)), code: j.code || ("http_" + r.status), raw: j };
        }
        var d = j.data || {};
        var pag = d.pagination || {};
        var list = (d.list && typeof d.list.length === "number") ? d.list : [];
        return {
            ok: true, status: "ok", msg: "行程列表已读取",
            data: d, list: list,
            total: (pag.totalSize === null || pag.totalSize === undefined) ? list.length : parseInt(pag.totalSize, 10),
            pageIndex: parseInt(pag.pageIndex, 10) || pageIndex,
            pageSize: parseInt(pag.pageSize, 10) || pageSize,
            startTime: start, endTime: end
        };
    } catch (e) {
        return { ok: false, status: "failed", msg: "行程列表查询异常：" + errText(e) };
    }
}

function queryLogDetail(tripId, onLog) {
    if (!available()) return { ok: false, status: "unavailable", msg: "USP 凭据未配置" };
    var id = "" + (tripId === null || tripId === undefined ? "" : tripId);
    if (!id) return { ok: false, status: "bad_action", msg: "缺少行程 id" };
    var k = loadKeys();
    try {
        var r = uspPost("/api/v1/uspAggregation/queryLogDetail",
            { vin: "" + k.vin, clientType: 2, id: id, version: 1 }, onLog);
        var j = r.json || {};
        if (j.code !== "success") {
            return { ok: false, status: "failed", msg: (j.message || j.msg || ("HTTP " + r.status)), code: j.code || ("http_" + r.status), raw: j };
        }
        var d = j.data || {};
        return { ok: true, status: "ok", msg: "行程详情已读取", data: d };
    } catch (e) {
        return { ok: false, status: "failed", msg: "行程详情查询异常：" + errText(e) };
    }
}

// ============================ 命令文件（单次动作入口） ============================
/**
 * 轮询 <数据目录>/usp_command.json：{"id":"任意唯一串","action":"...", ...参数}
 * 支持：status | ac_on{temp} | ac_off{temp} | wheel_on | wheel_off |
 *       seat_on{level,position:"driver"|"passenger"} | seat_off{position} |
 *       aircon{temp,seat,wheel} | comfort{seat,passenger,wheel}
 * 执行完写 usp_command_result.json（含同 id）并删除命令文件；同一 id 不会重复执行。
 */
function pollCommand(onLog) {
    try {
        if (!files.exists(CMD_FILE)) return null;
        var cmd = null;
        try { cmd = JSON.parse("" + files.read(CMD_FILE)); } catch (eP) { cmd = null; }
        if (!cmd || typeof cmd !== "object" || !cmd.id) {
            try { files.remove(CMD_FILE); } catch (eR) {}
            return null;
        }
        // 已处理过的同 id 命令不重复执行
        try {
            if (files.exists(CMD_RESULT_FILE)) {
                var prev = JSON.parse("" + files.read(CMD_RESULT_FILE));
                if (prev && ("" + prev.id) === ("" + cmd.id)) {
                    try { files.remove(CMD_FILE); } catch (eR2) {}
                    return null;
                }
            }
        } catch (ePrev) {}

        var res = executeCommand(cmd, onLog || function () {});
        var out = {
            id: cmd.id, action: cmd.action || "",
            ok: !!res.ok, status: res.status || "", msg: res.msg || "",
            at: new Date().getTime(), time: nowStr()
        };
        if (res.summary) out.summary = res.summary;
        try { files.write(CMD_RESULT_FILE, JSON.stringify(out)); } catch (eW) {}
        try { files.remove(CMD_FILE); } catch (eD) {}
        log(onLog, "命令[" + out.id + "] " + out.action + " → " + (out.ok ? "OK" : "FAIL") + "：" + out.msg);
        return out;
    } catch (e) {
        log(onLog, "命令文件处理异常：" + errText(e));
        return null;
    }
}

function executeCommand(cmd, onLog) {
    if (!available()) return { ok: false, status: "unavailable", msg: "USP 凭据未配置（usp_keys.json）" };
    var a = "" + (cmd.action || "");
    if (a === "status") return queryVehicleState({ onLog: onLog });
    if (a === "ac_on" || a === "ac_off" || a === "wheel_on" || a === "wheel_off" || a === "seat_on" || a === "seat_off") {
        return sendActionRetry(a, cmd, onLog);
    }
    if (a === "aircon") return runAircon({ temp: cmd.temp, seat: cmd.seat, wheel: cmd.wheel, onLog: onLog });
    if (a === "rapid_cool" || a === "rapid_heat") return runRapid(a === "rapid_cool" ? "cool" : "heat", onLog);
    if (a === "comfort") return runComfort({ seat: cmd.seat, passenger: cmd.passenger, wheel: cmd.wheel, onLog: onLog });
    return { ok: false, status: "unknown_action", msg: "不支持的动作：" + a };
}

module.exports = {
    configure: configure,
    reload: reload,
    available: available,
    status: status,
    getVin: getVin,
    saveVin: saveVin,
    clearVin: clearVin,
    sendAction: sendAction,
    runAcSwitch: runAcSwitch,
    runAirBlower: runAirBlower,
    buildRapidBody: buildRapidBody,
    runRapid: runRapid,
    runAircon: runAircon,
    runComfort: runComfort,
    queryVehicleState: queryVehicleState,
    queryLogList: queryLogList,
    queryLogDetail: queryLogDetail,
    runDoorLock: runDoorLock,
    runTrunkOpen: runTrunkOpen,
    runWindowCtrl: runWindowCtrl,
    runFindCar: runFindCar,
    pollCommand: pollCommand
};
