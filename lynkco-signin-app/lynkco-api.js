/**
 * lynkco-api.js —— 接口直调层（无感签到 / 分享，纯 HTTP，不亮屏、不点界面）
 *
 * 复刻自 NAS 包（nas-src/src/app/LynkCoHelper）的已验证实现：
 *   - 签名：阿里云 API 网关 HmacSHA256（App 原生 iOS 头 + X-Ca-Signature）
 *   - 续期：GET https://app-services.lynkco.com.cn/auth/login/refresh
 *           方案一 Authorization: APPCODE <nativeAppCode>；失败回退 HMAC 签名方案
 *   - 签到：GET /up/api/v1/user/sign/day/info  POST /up/api/v1/user/sign/upgrade（body "{}"）
 *   - 分享：POST /app/explore/home-page/square/index2 找「文章」
 *           → GET /app/v1/task/getShareCode → POST /app/v1/task/shareReporting?shareCode=
 *   - 积分：GET /app/energy/myEnergy（point 前后对比）
 *   业务网关：https://app-api-gw-toc.lynkco.com ；登录网关：https://app-services.lynkco.com.cn
 *
 * ⚠️ 有效期（写入凭据时务必核对）：
 *   - token（访问令牌）约 30 分钟；到期自动用 refreshToken 续期，无需你操作。
 *   - refreshToken（登录凭证）表面约 30 天，但**实测每次续期（refresh）后，服务端会把它的到期时间顺延 ≈30 天**
 *     （2026-12-19 09:02 续期后，到期由 2027-01-18 08:48 变为 2027-01-18 09:02）。
 *     因此只要 30 天内至少运行/续期过一次（例如每天签到），登录凭证会一直有效，无需重新登录；
 *     若连续 30 天以上完全没用，才会到期，需要在电脑上重新登录一次（滑块+短信），更新 api_creds.json。
 *   - 本次凭据：登录于 2026-12-19 08:48；最近一次续期 09:02，refreshToken 到期 2027-01-18 09:02（剩 30 天）。
 *   - 续期（refresh）不弹滑块、不发短信，不会顶掉手机 APP；但若在手机 APP / 其它设备
 *     重新登录，可能把这份 refreshToken 的会话顶失效（单会话），需要重新登录一次。
 *
 * 凭据文件：<数据目录>/api_creds.json（仅本机，勿外传、勿提交公开仓库）
 *   {
 *     "token": "bearer...", "refreshToken": "bearer...", "deviceId": "16位hex",
 *     "tokenExpireAt": 毫秒时间戳, "refreshExpireAt": 毫秒时间戳,
 *     "secrets": { "nativeAppKey","nativeAppSecret","nativeAppCode","loginAppCode" },
 *     "loginAt": "2026-12-19 08:48", "updatedAt": 毫秒时间戳
 *   }
 *
 * 对外接口（module.exports）：
 *   configure(dataDir)  available()  reload()  status()
 *   runCheckin({onLog})  → {ok,status,msg,already,source:"api"}
 *   runShare({onLog})    → {ok,status:"confirmed"|"unverified"|"failed",msg,energyBefore,energyAfter,articleTitle,source:"api"}
 *   getEnergy({onLog})   refreshNow({onLog})
 * 失败时 status 取值：failed（接口报错/网络异常）| need_login（凭据缺失或 refreshToken 已过期）
 */

var appDefaults = require("./defaults.js");

var APP_VERSION = "4.2.8";
var APP_BUILD = "40208072";
var NATIVE_UA = "CA_iOS_SDK_2.0";
var IOS_HEADERS_ORDER = "X-Ca-Key,X-Ca-Nonce,X-Ca-Signature-Method,X-Ca-Timestamp,X-Ca-Version,token";
var NATIVE_BASE_URL = "https://app-services.lynkco.com.cn";   // 登录 / 续期网关
var BASE_URL = "https://app-api-gw-toc.lynkco.com";           // 签到 / 分享 / 积分业务网关
var H5_SHARE_ORIGIN = "https://h5.lynkco.com";
var DEFAULT_SHARE_ARTICLE_ID = "2075054309774663680";
var REQUEST_TIMEOUT_CONN = 20000;
var REQUEST_TIMEOUT_READ = 30000;

var CREDS_FILE = "";
var credsCache = null;

// ============================ 目录与文件 ============================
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

function configure(dataDir) {
    CREDS_FILE = (dataDir || resolveDataDir()) + "/api_creds.json";
    credsCache = null;
    return CREDS_FILE;
}

function pad2(n) { return n < 10 ? "0" + n : "" + n; }

function fmtDate(d) { return d.getFullYear() + "-" + pad2(d.getMonth() + 1) + "-" + pad2(d.getDate()); }
function fmtDateTime(d) {
    return fmtDate(d) + " " + pad2(d.getHours()) + ":" + pad2(d.getMinutes()) + ":" + pad2(d.getSeconds());
}
function fmtTs(ms) {
    if (!ms) return "";
    var d = new Date(parseInt(ms, 10));
    return fmtDate(d) + " " + pad2(d.getHours()) + ":" + pad2(d.getMinutes());
}

// ============================ 凭据存取 ============================
function loadCreds() {
    if (credsCache) return credsCache;
    if (!CREDS_FILE) configure();
    var c = null;
    try {
        if (files.exists(CREDS_FILE)) {
            c = JSON.parse("" + files.read(CREDS_FILE));
        }
    } catch (e) { c = null; }
    if (!c || typeof c !== "object") c = {};
    // 应用级密钥（AppKey / AppSecret / AppCode / loginAppCode）随应用内置为默认值：
    // 新设备无需手工放 api_creds.json 也能登录；个人 token / refreshToken / deviceId 不内置。
    if (!c.secrets || typeof c.secrets !== "object") c.secrets = {};
    var ds = (appDefaults && appDefaults.secrets) || {};
    for (var sk in ds) {
        if (Object.prototype.hasOwnProperty.call(ds, sk) && !c.secrets[sk]) c.secrets[sk] = ds[sk];
    }
    credsCache = c;
    return c;
}

function saveCreds(c) {
    credsCache = c;
    try {
        c.updatedAt = new Date().getTime();
        var dir = CREDS_FILE.substring(0, CREDS_FILE.lastIndexOf("/"));
        try { files.ensureDir(dir + "/"); } catch (e0) {}
        files.write(CREDS_FILE, JSON.stringify(c));
    } catch (e) {}
}

function reload() { credsCache = null; return loadCreds(); }

function secretOf(c, key) {
    var s = (c && c.secrets) || {};
    var v = s[key];
    if (v) return "" + v;
    // 兼容：把密钥写在凭据顶层
    return c && c[key] ? "" + c[key] : "";
}

function available() {
    var c = loadCreds();
    return !!(secretOf(c, "nativeAppKey") && secretOf(c, "nativeAppSecret") &&
              (secretOf(c, "nativeAppCode") || secretOf(c, "nativeAppSecret")) &&
              c.refreshToken && c.deviceId);
}

function status() {
    var c = loadCreds();
    var now = new Date().getTime();
    var tExp = parseInt(c.tokenExpireAt, 10) || 0;
    var rExp = parseInt(c.refreshExpireAt, 10) || 0;
    var daysLeft = rExp ? Math.ceil((rExp - now) / 86400000) : null;
    if (daysLeft !== null && daysLeft < 0) daysLeft = 0;
    return {
        available: available(),
        hasToken: !!c.token,
        tokenValid: !!c.token && tExp > now,
        tokenExpireAt: tExp,
        tokenExpireStr: fmtTs(tExp),
        refreshExpireAt: rExp,
        refreshExpireStr: fmtTs(rExp),
        daysLeft: daysLeft,
        expired: !!(rExp && rExp <= now),
        loginAt: c.loginAt || "",
        mobileMask: c.mobileMask || "",
        deviceIdTail: c.deviceId ? ("" + c.deviceId).slice(-4) : "",
        filePath: CREDS_FILE
    };
}

// ============================ 字节 / 编解码 / 摘要 ============================
function utf8Bytes(s) { return new java.lang.String("" + s).getBytes("UTF-8"); }

function b64(bytes) { return "" + android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP); }

function md5Base64(s) {
    var md = java.security.MessageDigest.getInstance("MD5");
    var d = md.digest(utf8Bytes(s));
    return b64(d);
}

function hmacSha256Base64(key, msg) {
    var mac = javax.crypto.Mac.getInstance("HmacSHA256");
    var sk = new javax.crypto.spec.SecretKeySpec(utf8Bytes(key), "HmacSHA256");
    mac.init(sk);
    var out = mac.doFinal(utf8Bytes(msg));
    return b64(out);
}

function uuidStr() { return "" + java.util.UUID.randomUUID().toString(); }

// ============================ 签名 ============================
function sortedQueryRaw(query) {
    if (!query) return "";
    var keys = [];
    for (var k in query) {
        if (Object.prototype.hasOwnProperty.call(query, k)) {
            var v = query[k];
            if (v !== null && v !== undefined && v !== "") keys.push(k);
        }
    }
    keys.sort();
    var out = [];
    for (var i = 0; i < keys.length; i++) out.push(keys[i] + "=" + query[keys[i]]);
    return out.join("&");
}

function queryString(obj) {
    if (!obj) return "";
    var parts = [];
    for (var k in obj) {
        if (Object.prototype.hasOwnProperty.call(obj, k)) {
            var v = obj[k];
            if (v === null || v === undefined) continue;
            parts.push(encodeURIComponent(k) + "=" + encodeURIComponent("" + v));
        }
    }
    return parts.join("&");
}

/**
 * 复刻 lynkco_common.build_native_signature：
 *   METHOD\n Accept\n Content-MD5\n Content-Type\n Date\n (header行...)\n path(?排序后query)
 * signature = Base64(HMAC-SHA256(appSecret, stringToSign))
 * opts: {query, accept, contentType, bodyStr, signatureHeadersOrder, extraCaHeaders, itemsFn}
 */
function buildNativeSignature(method, path, c, opts) {
    opts = opts || {};
    var accept = opts.accept || "application/json; charset=utf-8";
    var contentType = opts.contentType || "application/x-www-form-urlencoded; charset=utf-8";
    var nonce = uuidStr();
    var timestamp = "" + new Date().getTime();
    var dateStr = new Date().toUTCString();
    var contentMd5 = opts.bodyStr ? md5Base64(opts.bodyStr) : "";

    var parts = [String(method).toUpperCase(), "\n", accept, "\n", contentMd5, "\n", contentType, "\n", dateStr, "\n"];
    var resultHeaders = {};

    if (opts.itemsFn) {
        var items = opts.itemsFn(nonce, timestamp);
        for (var i = 0; i < items.length; i++) {
            parts.push(items[i][0] + ":" + items[i][1]);
            parts.push("\n");
            resultHeaders[items[i][0]] = items[i][1];
        }
    } else {
        var ca = {
            "x-ca-key": secretOf(c, "nativeAppKey"),
            "x-ca-nonce": nonce,
            "x-ca-timestamp": timestamp
        };
        if (opts.extraCaHeaders) {
            for (var ek in opts.extraCaHeaders) {
                if (Object.prototype.hasOwnProperty.call(opts.extraCaHeaders, ek)) ca[ek] = opts.extraCaHeaders[ek];
            }
        }
        var keys = [];
        for (var k in ca) if (Object.prototype.hasOwnProperty.call(ca, k)) keys.push(k);
        keys.sort();
        for (var j = 0; j < keys.length; j++) {
            parts.push(keys[j] + ":" + ca[keys[j]]);
            parts.push("\n");
            resultHeaders[keys[j]] = ca[keys[j]];
        }
    }

    parts.push(path);
    var sq = sortedQueryRaw(opts.query);
    if (sq) { parts.push("?"); parts.push(sq); }
    var s2s = parts.join("");
    var sig = hmacSha256Base64(secretOf(c, "nativeAppSecret"), s2s);

    var headers = {};
    for (var hk in resultHeaders) if (Object.prototype.hasOwnProperty.call(resultHeaders, hk)) headers[hk] = resultHeaders[hk];
    headers["x-ca-signature-headers"] = opts.signatureHeadersOrder || "x-ca-nonce,x-ca-timestamp,x-ca-key";
    headers["x-ca-signature"] = sig;
    headers["date"] = dateStr;
    headers["accept"] = accept;
    headers["content-type"] = contentType;
    if (contentMd5) headers["content-md5"] = contentMd5;
    return headers;
}

function buildIosSignature(method, path, c, token, query, bodyStr, accept, contentType) {
    var a = accept || "application/json";
    var ct = contentType || "application/json; charset=UTF-8";
    return buildNativeSignature(method, path, c, {
        query: query,
        accept: a,
        contentType: ct,
        bodyStr: bodyStr,
        signatureHeadersOrder: IOS_HEADERS_ORDER,
        itemsFn: function (nonce, timestamp) {
            return [
                ["X-Ca-Key", secretOf(c, "nativeAppKey")],
                ["X-Ca-Nonce", nonce],
                ["X-Ca-Signature-Method", "HmacSHA256"],
                ["X-Ca-Timestamp", timestamp],
                ["X-Ca-Version", "1"],
                ["token", token || ""]
            ];
        }
    });
}

// 复刻 lynkco_common.build_native_app_headers
function nativeAppHeaders(c, deviceId, token) {
    var h = {
        "User-Agent": NATIVE_UA,
        "appVersionCode": APP_VERSION,
        "appVersionName": APP_BUILD,
        "publicPlatform": "iOS",
        "gl_dev_name": "iPhone",
        "gl_dev_model": "iPhone 15 Pro",
        "gl_dev_brand": "Apple",
        "gl_dev_platform": "iOS",
        "gl_os_version": "27.0.1",
        "gl_app_version": APP_VERSION,
        "gl_app_build": APP_BUILD,
        "gl_dev_id": "" + (deviceId || c.deviceId || "")
    };
    if (token) h["svcsid"] = token;
    return h;
}

function mergeHeaders(dst) {
    for (var i = 1; i < arguments.length; i++) {
        var src = arguments[i];
        if (!src) continue;
        for (var k in src) if (Object.prototype.hasOwnProperty.call(src, k)) dst[k] = src[k];
    }
    return dst;
}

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
        conn.setConnectTimeout(REQUEST_TIMEOUT_CONN);
        conn.setReadTimeout(REQUEST_TIMEOUT_READ);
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
        // 不主动设置 Accept-Encoding；Android 的 HttpURLConnection 会自行协商并透明解压 gzip，这里不再二次 GZIP 包装
        var stream = (code >= 400) ? conn.getErrorStream() : conn.getInputStream();
        var text = readAllText(stream);
        return { status: code, text: text };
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

function parseJsonSafe(resp, tag) {
    try {
        return JSON.parse("" + resp.text);
    } catch (e) {
        throw new Error(tag + " 返回非 JSON（HTTP " + resp.status + "）：" + ("" + resp.text).substring(0, 120));
    }
}

// ============================ 凭据续期 ============================
function parseRefreshResponse(data, oldRefresh) {
    if (!data || data.code !== "success") {
        throw new Error("refreshToken 续期失败：" + JSON.stringify(data || {}).substring(0, 160));
    }
    var dto = (data.data || {}).centerTokenDto || {};
    var token = dto.token;
    if (!token) throw new Error("refreshToken 续期响应缺少 token：" + JSON.stringify(data).substring(0, 160));
    return {
        token: token,
        refreshToken: dto.refreshToken || oldRefresh,
        expireAt: dto.expireAt,
        refreshExpireAt: dto.refreshExpireAt
    };
}

function applyRefreshed(c, r) {
    c.token = r.token;
    if (r.refreshToken) c.refreshToken = r.refreshToken;
    if (r.expireAt) c.tokenExpireAt = r.expireAt;
    if (r.refreshExpireAt) c.refreshExpireAt = r.refreshExpireAt;
    saveCreds(c);
}

// 方案一：AppCode 静态认证
function refreshByAppcode(c) {
    var path = "/auth/login/refresh";
    var q = {
        refreshToken: c.refreshToken,
        deviceId: c.deviceId,
        deviceType: "IOS",
        appVersion: APP_VERSION
    };
    var headers = {
        "Authorization": "APPCODE " + secretOf(c, "nativeAppCode"),
        "accept": "application/json",
        "content-type": "application/json; charset=UTF-8",
        "token": "",
        "x-ca-version": "1"
    };
    mergeHeaders(headers, nativeAppHeaders(c, c.deviceId, null));
    var resp = httpRequest("GET", NATIVE_BASE_URL + path + "?" + queryString(q), headers, null);
    return parseRefreshResponse(parseJsonSafe(resp, "refresh"), c.refreshToken);
}

// 方案二：HMAC 签名认证（兜底）
function refreshBySignature(c) {
    var path = "/auth/login/refresh";
    var q = { deviceId: c.deviceId, refreshToken: c.refreshToken };
    var headers = buildIosSignature("GET", path, c, "", q, null);
    headers["ca_version"] = "1";
    headers["x-requiretoken"] = "false";
    headers["oauth"] = "false";
    mergeHeaders(headers, nativeAppHeaders(c, c.deviceId, null));
    var resp = httpRequest("GET", NATIVE_BASE_URL + path + "?" + queryString(q), headers, null);
    return parseRefreshResponse(parseJsonSafe(resp, "refresh"), c.refreshToken);
}

function needLoginErr(msg) {
    var e = new Error(msg);
    e.apiCode = "need_login";
    return e;
}

/**
 * 确保有可用 token：未过期直接返回；过期或未知则用 refreshToken 续期（不弹滑块、不发短信）。
 * 续期失败抛出 apiCode="need_login" 的错误。
 */
function ensureToken(onLog) {
    var c = loadCreds();
    if (!available()) throw needLoginErr("未配置接口凭据（api_creds.json 缺失 refreshToken/deviceId/密钥）");
    var now = new Date().getTime();
    var exp = parseInt(c.tokenExpireAt, 10) || 0;
    if (c.token && exp - now > 60000) return c;

    // refreshToken 本身过期 → 不再尝试
    var rExp = parseInt(c.refreshExpireAt, 10) || 0;
    if (rExp && rExp <= now) {
        throw needLoginErr("登录凭证已于 " + fmtTs(rExp) + " 到期，需要重新登录一次（滑块+短信）更新 api_creds.json");
    }

    var e1 = null;
    try {
        var r1 = refreshByAppcode(c);
        applyRefreshed(c, r1);
        log(onLog, "token 已用 refreshToken 静默续期（AppCode），新到期 " + fmtTs(c.tokenExpireAt));
        return c;
    } catch (err1) { e1 = err1; }

    try {
        var r2 = refreshBySignature(c);
        applyRefreshed(c, r2);
        log(onLog, "token 已用 refreshToken 静默续期（签名），新到期 " + fmtTs(c.tokenExpireAt));
        return c;
    } catch (err2) {
        // 若 refreshToken 实际已过期/被顶，提示重新登录
        throw needLoginErr("refreshToken 续期失败（可能已过期或被其它登录顶掉），需要重新登录一次："
            + ("" + (err2 && err2.message ? err2.message : err2)).substring(0, 120)
            + " ｜ 方案一：" + ("" + (e1 && e1.message ? e1.message : e1)).substring(0, 80));
    }
}

function log(onLog, m) { try { if (onLog) onLog(m); } catch (e) {} }

function refreshNow(opts) {
    var onLog = (opts && opts.onLog) || function () {};
    try {
        var c = loadCreds();
        if (!available()) return { ok: false, status: "need_login", msg: "未配置接口凭据" };
        c.tokenExpireAt = 0;      // 强制续期
        saveCreds(c);
        ensureToken(onLog);
        return { ok: true, status: "ok", msg: "已续期，token 至 " + fmtTs(c.tokenExpireAt) };
    } catch (e) {
        return { ok: false, status: (e && e.apiCode) || "failed", msg: ("" + (e && e.message ? e.message : e)) };
    }
}

/** 供其他模块（usp-api.js）取用有效 token：必要时自动续期，返回凭据对象（含 token/deviceId） */
function getToken(opts) {
    var onLog = (opts && opts.onLog) || function () {};
    return ensureToken(onLog);
}

// ============================ 业务接口 ============================
// 原生签名请求（签到查询/积分）：与 lynkco_sign._request 一致
function signedGet(c, path, extraHeaders) {
    var headers = buildIosSignature("GET", path, c, c.token, null, null);
    headers["ca_version"] = "1";
    headers["x-requiretoken"] = "false";
    mergeHeaders(headers, nativeAppHeaders(c, c.deviceId, null), extraHeaders);
    var resp = httpRequest("GET", BASE_URL + path, headers, null);
    return parseJsonSafe(resp, "GET " + path);
}

function doSign(c) {
    var path = "/up/api/v1/user/sign/upgrade";
    var body = "{}";
    var headers = buildIosSignature("POST", path, c, c.token, null, body);
    headers["ca_version"] = "1";
    headers["x-requiretoken"] = "false";
    mergeHeaders(headers, nativeAppHeaders(c, c.deviceId, null));
    var resp = httpRequest("POST", BASE_URL + path, headers, body);
    return parseJsonSafe(resp, "POST " + path);
}

function getEnergyPoint(c) {
    var j = signedGet(c, "/app/energy/myEnergy");
    try {
        var p = parseInt((j.data || {}).point, 10);
        return isNaN(p) ? null : p;
    } catch (e) { return null; }
}

function articleShareUrl(id) {
    return "https://h5.lynkco.com/app-h5/dist/web/pages/exploration/article/index.html?id=" + id
        + "&isShare=lynkco%3A%2F%2Fwx%2F%3FrouteUrl%3D%2Fpages%2Fexploration%2Farticle%2Findex.js%3Fid%3D" + id;
}

function buildSweetSecurityInfo(deviceId) {
    var o = {
        osVersion: "27.0.1",
        platform: "ios",
        os: "iOS",
        brand: "Apple",
        model: "iPhone 15 Pro",
        appVersion: APP_VERSION,
        isUsingVpn: "true",
        isSetProxy: "true",
        isJailbreak: "false",
        isCharging: "4",
        battery: "95",
        networkType: "NETWORK_5G",
        screenResolution: "1179 * 2556",
        channel: "ios%E5%AE%98%E6%96%B9",
        geelyDeviceId: deviceId,
        deviceUUID: deviceId,
        deviceToken: ""
    };
    return JSON.stringify(o);
}

function findArticle(v) {
    if (v === null || v === undefined) return null;
    if (Object.prototype.toString.call(v) === "[object Array]") {
        for (var i = 0; i < v.length; i++) {
            var f = findArticle(v[i]);
            if (f) return f;
        }
        return null;
    }
    if (typeof v === "object") {
        var aid = v.articleId;
        var ctype = v.contentType || v.contentTypeCode;
        if (aid && (!ctype || ctype === "文章" || ctype === "article")) {
            return { articleId: "" + aid, title: "" + (v.title || "") };
        }
        for (var k in v) {
            if (Object.prototype.hasOwnProperty.call(v, k)) {
                var r = findArticle(v[k]);
                if (r) return r;
            }
        }
    }
    return null;
}

// 分享类请求默认头（复刻 lynkco_share._request）
function shareRequestHeaders(c, method, path, query, bodyStr, extra) {
    var headers = buildIosSignature(method, path, c, c.token, query, bodyStr);
    headers["ca_version"] = "1";
    headers["x-requiretoken"] = "false";
    mergeHeaders(headers, nativeAppHeaders(c, c.deviceId, c.token), {
        "Origin": "https://h5.lynkco.cn",
        "Referer": "https://h5.lynkco.cn/"
    }, extra);
    return headers;
}

function getLatestArticle(c, onLog) {
    for (var page = 1; page <= 5; page++) {
        try {
            var body = JSON.stringify({ dynamicSort: "new", uniqueId: "", refreshType: "MORE", pageNo: page });
            var headers = shareRequestHeaders(c, "POST", "/app/explore/home-page/square/index2", null, body, null);
            var resp = httpRequest("POST", BASE_URL + "/app/explore/home-page/square/index2", headers, body);
            var json = parseJsonSafe(resp, "探索广场");
            var found = findArticle(json);
            if (found) return found;
            log(onLog, "探索广场第 " + page + " 页未命中文章（code=" + (json && json.code) + "）");
        } catch (e) {
            log(onLog, "探索广场第 " + page + " 页异常：" + e);
        }
    }
    return null;
}

function getShareCode(c, articleId, onLog) {
    var path = "/app/v1/task/getShareCode";
    var riskInfo = JSON.stringify({
        openTimeStamp: fmtDateTime(new Date()),
        shareContentType: 1,
        shareContentURL: articleShareUrl(articleId)
    });
    var extra = {
        "risk_type": "1",
        "risk_request_info": riskInfo,
        "sweet_security_info": buildSweetSecurityInfo(c.deviceId),
        "os": "13"
    };
    var headers = buildIosSignature("GET", path, c, c.token, null, null);
    headers["ca_version"] = "1";
    headers["appversion"] = APP_VERSION;
    mergeHeaders(headers, nativeAppHeaders(c, c.deviceId, c.token), extra);
    var resp = httpRequest("GET", BASE_URL + path, headers, null);
    return parseJsonSafe(resp, "getShareCode");
}

function shareReporting(c, shareCode, articleId) {
    var path = "/app/v1/task/shareReporting";
    var q = { shareCode: shareCode };
    var body = JSON.stringify({ businessNo: articleId, eventData: { firstClassification: "文章", secondClassification: "" } });
    var headers = shareRequestHeaders(c, "POST", path, q, body, {
        "Origin": H5_SHARE_ORIGIN,
        "Referer": H5_SHARE_ORIGIN + "/"
    });
    var resp = httpRequest("POST", BASE_URL + path + "?" + queryString(q), headers, body);
    return parseJsonSafe(resp, "shareReporting");
}

// ============================ 对外高层任务 ============================
function errMsg(e) { return "" + (e && e.message ? e.message : e); }

/** 接口签到（前后对比真实积分）：返回 {ok,status,msg,already,reward,energyBefore,energyAfter,diff,source:"api"} */
function runCheckin(opts) {
    var onLog = (opts && opts.onLog) || function () {};
    try {
        var c = ensureToken(onLog);
        var info = signedGet(c, "/up/api/v1/user/sign/day/info");
        var d = (info && info.data) || {};
        var already = (d.signStatus === 1 || d.signStatus === "1");
        if (info && !info.success && String(info.code) !== "200" && String(info.code) !== "success") {
            return { ok: false, status: "failed", msg: "签到状态查询失败：" + (info.message || JSON.stringify(info).substring(0, 80)), source: "api" };
        }
        if (already) {
            log(onLog, "领克接口显示今日已签到（无需重复签）");
            return { ok: true, status: "ok", already: true, msg: "今日已签到（接口查询）", source: "api" };
        }
        // 签前查真实积分（只读），签后等几秒再查，用前后差值核对真实到账（不再用固定值记账）
        var before = null;
        try { before = getEnergyPoint(c); } catch (e0) { log(onLog, "签到前积分查询失败（继续签到）：" + errMsg(e0)); }
        log(onLog, "签到前积分：" + (before === null ? "未知" : before));
        var r = doSign(c);
        var ok = r && (r.success === true || String(r.code) === "200" || String(r.code) === "success");
        if (ok) {
            var rd = r.data || {};
            var reward = null;
            if (rd.rewardEnergyNumber !== null && rd.rewardEnergyNumber !== undefined && rd.rewardEnergyNumber !== "") {
                var rn = parseInt(rd.rewardEnergyNumber, 10);
                if (!isNaN(rn)) reward = rn;
            }
            var extra = (reward !== null) ? "，接口返回奖励 " + reward : "";
            log(onLog, "接口签到成功" + extra);
            // 积分可能延迟到账，等 3 秒再查（与分享的 5 秒一致思路）
            try { sleep(3000); } catch (eS) {}
            var after = null;
            try { after = getEnergyPoint(c); } catch (e1) { log(onLog, "签到后积分查询失败：" + errMsg(e1)); }
            var diff = (before !== null && after !== null) ? (after - before) : null;
            log(onLog, "签到后积分：" + (after === null ? "未知" : after) + (diff === null ? "" : "（" + (diff >= 0 ? "+" : "") + diff + "）"));
            return {
                ok: true, status: "ok", msg: "签到成功（接口直调）" + extra,
                reward: reward, energyBefore: before, energyAfter: after, diff: diff, source: "api"
            };
        }
        return { ok: false, status: "failed", msg: "签到接口未成功：" + ((r && (r.message || r.msg)) || JSON.stringify(r || {}).substring(0, 80)), source: "api" };
    } catch (e) {
        return { ok: false, status: (e && e.apiCode) || "failed", msg: errMsg(e), source: "api" };
    }
}

/**
 * 接口分享：返回 {ok,status:"confirmed"|"unverified"|"failed",msg,energyBefore,energyAfter,articleTitle,source:"api"}
 */
function runShare(opts) {
    var onLog = (opts && opts.onLog) || function () {};
    try {
        var c = ensureToken(onLog);
        var before = null;
        try { before = getEnergyPoint(c); } catch (e0) { log(onLog, "分享前积分查询失败（继续分享）：" + errMsg(e0)); }
        log(onLog, "分享前积分：" + (before === null ? "未知" : before));

        var art = null;
        try { art = getLatestArticle(c, onLog); } catch (eA) { art = null; }
        if (!art) { art = { articleId: DEFAULT_SHARE_ARTICLE_ID, title: "" }; log(onLog, "未取到最新文章，使用兜底文章 " + art.articleId); }
        var articleId = "" + art.articleId;

        var codeInfo = getShareCode(c, articleId, onLog);
        var shareCode = codeInfo && codeInfo.data ? ("" + codeInfo.data) : "";
        if (!shareCode) {
            return { ok: false, status: "failed", msg: "getShareCode 未返回 shareCode：" + JSON.stringify(codeInfo || {}).substring(0, 100), source: "api" };
        }
        log(onLog, "拿到一次性 shareCode（文章《" + (art.title || "无标题") + "》）");

        var rep = shareReporting(c, shareCode, articleId);
        var repCode = rep ? String(rep.code) : "";
        var reported = repCode === "200" || repCode === "success";
        var repMsg = rep ? (rep.message || rep.msg || "") : "";
        if (!reported) {
            // 后端明确提示“已分享过”等也算已上报（幂等）
            if (repMsg.indexOf("已分享") < 0 && repMsg.indexOf("已领取") < 0 && repMsg.indexOf("今日已") < 0 && repMsg.indexOf("已结束") < 0) {
                return { ok: false, status: "failed", msg: "分享上报未成功：" + (repMsg || JSON.stringify(rep || {}).substring(0, 100)), source: "api" };
            }
        }
        log(onLog, "分享上报" + (reported ? "成功" : "提示：" + repMsg) + "，等待积分同步…");

        // 积分是异步更新的，等 5 秒再查（与 NAS 脚本一致）
        try { sleep(5000); } catch (eS) {}
        var after = null;
        try { after = getEnergyPoint(c); } catch (e1) { log(onLog, "分享后积分查询失败：" + errMsg(e1)); }
        var diff = (before !== null && after !== null) ? (after - before) : null;
        log(onLog, "分享后积分：" + (after === null ? "未知" : after) + (diff === null ? "" : "（" + (diff >= 0 ? "+" : "") + diff + "）"));

        if (diff !== null && diff > 0) {
            return {
                ok: true, status: "confirmed", energyBefore: before, energyAfter: after, diff: diff,
                articleId: articleId, articleTitle: art.title,
                msg: "分享已上报，积分 +" + diff + "（" + before + "→" + after + "）", source: "api"
            };
        }
        return {
            ok: true, status: "unverified", energyBefore: before, energyAfter: after, diff: diff,
            articleId: articleId, articleTitle: art.title,
            msg: "分享已上报，积分暂未变化（" + (before === null ? "?" : before) + "→" + (after === null ? "?" : after) + "，可能延迟/已达上限/需被打开）",
            source: "api"
        };
    } catch (e) {
        return { ok: false, status: (e && e.apiCode) || "failed", msg: errMsg(e), source: "api" };
    }
}

function getEnergy(opts) {
    var onLog = (opts && opts.onLog) || function () {};
    try {
        var c = ensureToken(onLog);
        var p = getEnergyPoint(c);
        return { ok: p !== null, point: p, msg: p === null ? "未读到积分" : ("当前积分 " + p) };
    } catch (e) {
        return { ok: false, msg: errMsg(e), status: (e && e.apiCode) || "failed" };
    }
}

/** 只读查询今日签到状态（不签到、不改任何数据）：返回 {ok,signedToday,continueDays,source:"api"} */
function querySignInfo(opts) {
    var onLog = (opts && opts.onLog) || function () {};
    try {
        var c = ensureToken(onLog);
        var info = signedGet(c, "/up/api/v1/user/sign/day/info");
        if (info && !info.success && String(info.code) !== "200" && String(info.code) !== "success") {
            return { ok: false, status: "failed", msg: "签到状态查询失败：" + (info.message || JSON.stringify(info).substring(0, 80)), source: "api" };
        }
        var d = (info && info.data) || {};
        var signed = (d.signStatus === 1 || d.signStatus === "1");
        // 连续签到天数与签到卡在另一个只读接口里（与 NAS 脚本 EP_CONTINUE_DAYS 一致）
        var continueDays = null;
        try {
            var cj = signedGet(c, "/up/api/v1/userReward/getContinueDaysAndSignCard");
            var cd = (cj && cj.data) || {};
            if (cd.continueDays !== null && cd.continueDays !== undefined && cd.continueDays !== "") {
                var cn = parseInt(cd.continueDays, 10);
                if (!isNaN(cn)) continueDays = cn;
            }
        } catch (eC) { log(onLog, "连续签到天数查询失败：" + errMsg(eC)); }
        return { ok: true, status: "ok", signedToday: signed, continueDays: continueDays, source: "api" };
    } catch (e) {
        return { ok: false, status: (e && e.apiCode) || "failed", msg: errMsg(e), source: "api" };
    }
}


// ============================ 账号登录（手机号 + 极验滑块 + 短信验证码） ============================
// 复刻 NAS 包 lynkco_login.py 的登录流程：仅首次登录 / 凭证过期后重新登录时使用；
// 登录成功后把 token / refreshToken / deviceId / 到期时间写入本机 api_creds.json，平时仍由 refreshToken 自动续期。
var LOGIN_SCENE = "mobileLoginSendsms";
var LOGIN_TENANT_ID = "569001643002";

function newDeviceId() {
    var s = "";
    for (var i = 0; i < 16; i++) s += "0123456789abcdef".charAt(Math.floor(Math.random() * 16));
    return s;
}

function loginBaseHeaders(method, path, c, deviceId, opts) {
    opts = opts || {};
    var headers = buildNativeSignature(method, path, c, {
        query: opts.query,
        accept: opts.accept || "application/json; charset=utf-8",
        contentType: opts.contentType || "application/x-www-form-urlencoded; charset=utf-8",
        bodyStr: opts.bodyStr || null,
        signatureHeadersOrder: "x-ca-appcode,x-ca-nonce,x-ca-key,x-ca-timestamp",
        extraCaHeaders: { "x-ca-appcode": secretOf(c, "loginAppCode") }
    });
    headers["ca_version"] = "1";
    headers["tenantid"] = LOGIN_TENANT_ID;
    headers["x-refresh-token"] = "true";
    mergeHeaders(headers, nativeAppHeaders(c, deviceId, null));
    return headers;
}

/** 第 1 步：取极验 v4 滑块配置（captchaId / apiServer），不发送短信 */
function loginSecurityConfig(deviceId) {
    try {
        var c = loadCreds();
        if (!secretOf(c, "nativeAppKey") || !secretOf(c, "nativeAppSecret") || !secretOf(c, "loginAppCode")) {
            return { ok: false, msg: "缺少应用级登录密钥" };
        }
        var path = "/auth/v1/security/config";
        var q = { type: "GEE_TEST_V4" };
        var headers = loginBaseHeaders("GET", path, c, deviceId, { query: q });
        var resp = httpRequest("GET", NATIVE_BASE_URL + path + "?" + queryString(q), headers, null);
        var j = parseJsonSafe(resp, "security config");
        var d = (j && j.data) || {};
        if (!d.captchaId) {
            return { ok: false, msg: "获取滑块配置失败：" + ("" + ((j && j.message) || JSON.stringify(j || {}))).substring(0, 100) };
        }
        return { ok: true, captchaId: "" + d.captchaId, apiServer: "" + (d.apiServer || "https://captcha4.geely.com") };
    } catch (e) {
        return { ok: false, msg: errMsg(e) };
    }
}

/** 第 2 步：校验极验滑块结果，返回 certifyId */
function loginValidateGeetest(deviceId, gt) {
    try {
        var c = loadCreds();
        var path = "/auth/v1/security/geeTestV4/validate";
        var body = JSON.stringify({
            passToken: "" + (gt.passToken || ""),
            lotNumber: "" + (gt.lotNumber || ""),
            genTime: "" + (gt.genTime || ""),
            captchaOutput: "" + (gt.captchaOutput || ""),
            scene: "" + (gt.scene || LOGIN_SCENE)
        });
        var headers = loginBaseHeaders("POST", path, c, deviceId, {
            accept: "application/json; charset=utf-8",
            contentType: "application/json; charset=utf-8",
            bodyStr: body
        });
        var resp = httpRequest("POST", NATIVE_BASE_URL + path, headers, body);
        var j = parseJsonSafe(resp, "geeTest validate");
        var certifyId = (j && j.data && j.data.certifyId) || "";
        if (!certifyId) return { ok: false, msg: "滑块校验未通过：" + ("" + ((j && j.message) || JSON.stringify(j || {}))).substring(0, 100) };
        return { ok: true, certifyId: "" + certifyId };
    } catch (e) {
        return { ok: false, msg: errMsg(e) };
    }
}

/** 第 3 步：凭 certifyId 发送短信验证码 */
function loginSendSms(deviceId, mobile, certifyId) {
    try {
        var c = loadCreds();
        var path = "/auth/login/sliding/sendSms";
        var body = JSON.stringify({ mobile: "" + mobile, challenge: "" + certifyId });
        var headers = buildIosSignature("POST", path, c, "", null, body, "application/json", "application/json; charset=UTF-8");
        headers["ca_version"] = "1";
        mergeHeaders(headers, nativeAppHeaders(c, deviceId, null));
        var resp = httpRequest("POST", NATIVE_BASE_URL + path, headers, body);
        var j = parseJsonSafe(resp, "sendSms");
        var code = j && j.code !== undefined ? ("" + j.code) : "";
        if (code && code !== "success" && code !== "200" && code !== "0" && !(j && j.success === true)) {
            return { ok: false, msg: "发送短信失败：" + ("" + ((j && j.message) || code)).substring(0, 100) };
        }
        return { ok: true };
    } catch (e) {
        return { ok: false, msg: errMsg(e) };
    }
}

/** 第 4 步：手机号 + 短信验证码完成登录，并写入本机 api_creds.json（不返回 token 原文） */
function loginByMobileCode(deviceId, mobile, code) {
    try {
        var c = loadCreds();
        var path = "/auth/login/mobileCodeLogin";
        var q = {
            deviceType: "IOS",
            appVersion: APP_VERSION,
            hardwareDeviceId: "" + deviceId,
            mobile: "" + mobile,
            deviceModel: "iPhone 15 Pro",
            verificationCode: "" + code
        };
        var body = "{}";
        var headers = buildIosSignature("POST", path, c, "", q, body, "application/json", "application/json; charset=UTF-8");
        headers["certifyid"] = "";
        headers["ca_version"] = "1";
        mergeHeaders(headers, nativeAppHeaders(c, deviceId, null));
        var resp = httpRequest("POST", NATIVE_BASE_URL + path + "?" + queryString(q), headers, body);
        var j = parseJsonSafe(resp, "login");
        var r = parseRefreshResponse(j, "");
        c.token = r.token;
        c.refreshToken = r.refreshToken || "";
        c.deviceId = "" + deviceId;
        c.tokenExpireAt = r.expireAt || 0;
        c.refreshExpireAt = r.refreshExpireAt || 0;
        c.loginAt = fmtDateTime(new Date());
        var m = "" + mobile;
        c.mobileMask = m.length >= 7 ? (m.substring(0, 3) + "****" + m.substring(m.length - 4)) : "";
        saveCreds(c);
        return {
            ok: true, status: "ok",
            tokenExpireStr: fmtTs(c.tokenExpireAt),
            refreshExpireStr: fmtTs(c.refreshExpireAt),
            msg: "登录成功"
        };
    } catch (e) {
        return { ok: false, status: (e && e.apiCode) || "failed", msg: errMsg(e).substring(0, 200) };
    }
}

/** 退出登录：清除本机个人凭证（保留应用级密钥），不影响领克 APP 账号 */
function logout() {
    try {
        var c = loadCreds();
        delete c.token;
        delete c.refreshToken;
        delete c.deviceId;
        delete c.tokenExpireAt;
        delete c.refreshExpireAt;
        delete c.loginAt;
        delete c.mobileMask;
        saveCreds(c);
        return { ok: true };
    } catch (e) {
        return { ok: false, msg: errMsg(e) };
    }
}

// ============================ 账号绑定车辆（登录后自动获取 VIN） ============================
// 链路：领克登录 token → 领克 access-code → 吉利 GRIC JWT → favorite-vehicles（返回账号名下车辆，含 VIN 明文）。
// 全部为只读查询；不修改账号或车辆状态，不打印 token/JWT/VIN 原文。
var GRIC_BASE_URL = "https://gric-api.geely.com";
var GRIC_GET_TOKEN_PATH = "/ms-midground-user/api/v1.0/user/auth/get/token";
var GRIC_FAVORITE_PATH = "/ms-vehicle-core/api/v1.0/vehicle/favorite-vehicles";
var ACCESS_CODE_PATH = "/auth/oauth2/access-code";

function gricCfg(c) {
    var g = (c && c.gric) || (appDefaults && appDefaults.gric) || {};
    if (!g.secret && appDefaults && appDefaults.gric) g = appDefaults.gric;
    return g || {};
}

/** 领克登录 token 换一次性 accessCode（appsecret 头留空即可，与 4.2.8 抓包一致） */
function getLynkAccessCode(c) {
    var q = { scope: "openid", state: "vehiclenet" };
    var headers = buildNativeSignature("GET", ACCESS_CODE_PATH, c, {
        query: q,
        accept: "application/json; charset=utf-8",
        contentType: "application/x-www-form-urlencoded; charset=utf-8",
        signatureHeadersOrder: "x-ca-nonce,x-ca-timestamp,x-ca-key"
    });
    headers["appsecret"] = "";
    headers["token"] = c.token;
    headers["ca_version"] = "1";
    headers["appVersionCode"] = APP_VERSION;
    headers["appVersionName"] = APP_BUILD;
    mergeHeaders(headers, nativeAppHeaders(c, c.deviceId, c.token));
    var resp = httpRequest("GET", NATIVE_BASE_URL + ACCESS_CODE_PATH + "?" + queryString(q), headers, null);
    var j = parseJsonSafe(resp, "access-code");
    var ac = j && j.data && j.data.accessCode;
    if (!ac) throw new Error("access-code 获取失败：" + ("" + ((j && j.message) || resp.status || "")).substring(0, 100));
    return "" + ac;
}

function gricBaseHeaders(jwt, g) {
    var h = {
        "accept-language": "zh_CN",
        "x-api-signature-nonce": uuidStr(),
        "x-api-signature-version": "2.1",
        "x-app-id": "" + (g.appId || ""),
        "x-app-version": "" + (g.appVersion || "4.2.8"),
        "x-device-brand": "" + (g.deviceBrand || "google"),
        "x-device-id": "" + (g.deviceId || ""),
        "x-device-model": "" + (g.deviceModel || "sdk_gphone64_arm64"),
        "x-device-os-version": "" + (g.deviceOsVersion || "Android 13 (API 33)"),
        "x-platform": "" + (g.devicePlatform || "Android"),
        "x-sales-platform": "" + (g.salesPlatform || "LYNKCO"),
        "x-tenant-id": "" + (g.tenantId || "LYNKCO"),
        "x-timestamp": "" + new Date().getTime(),
        "x-tsp-platform": "" + (g.tspPlatform || "3"),
        "x-vehicle-brand": "LYNKCO"
    };
    if (jwt) h["authorization"] = jwt;
    return h;
}

// X-SIGNATURE v2.1：accept-language / authorization / 排序后的全部 x-* 头 / Base64(MD5(body)) / query / METHOD / path
function buildGricSignature(method, path, headers, body, query, secret) {
    var lines = [];
    if (headers["accept-language"]) lines.push("accept-language:" + headers["accept-language"]);
    if (headers["authorization"]) lines.push("authorization:" + headers["authorization"]);
    var xk = [];
    for (var k in headers) {
        if (!Object.prototype.hasOwnProperty.call(headers, k)) continue;
        if (k.indexOf("x-") === 0 && k !== "x-signature" && headers[k]) xk.push(k);
    }
    xk.sort();
    for (var i = 0; i < xk.length; i++) lines.push(xk[i] + ":" + headers[xk[i]]);
    if (body) lines.push(md5Base64(body));
    if (query) lines.push(query);
    lines.push(String(method).toUpperCase());
    lines.push(path);
    return hmacSha256Base64(secret, lines.join("\n"));
}

/** accessCode 换 GRIC JWT（约 7 天有效，仅本次查询使用，不落盘） */
function getGricJwt(accessCode, g) {
    var body = JSON.stringify({ authCode: accessCode, identityType: "1" });
    var headers = gricBaseHeaders("", g);
    headers["x-signature"] = buildGricSignature("POST", GRIC_GET_TOKEN_PATH, headers, body, "", g.secret);
    headers["accept"] = "application/json";
    headers["content-type"] = "application/json";
    var resp = httpRequest("POST", GRIC_BASE_URL + GRIC_GET_TOKEN_PATH, headers, body);
    var j = parseJsonSafe(resp, "gric token");
    var ok = j && (j.code === "0" || j.code === 0 || j.code === "success");
    var d = (j && j.data) || {};
    var jwt = d.token || d.accessToken || d.access_token || "";
    if (!ok || !jwt) throw new Error("获取车辆列表失败（JWT 换取失败 " + ("" + ((j && (j.msg || j.message)) || resp.status || "")).substring(0, 80) + "）");
    return "" + jwt;
}

/** 查询当前登录账号名下的车辆列表（只读） */
function fetchVehicles(opts) {
    var onLog = (opts && opts.onLog) || function () {};
    try {
        var c = loadCreds();
        if (!available()) return { ok: false, status: "need_login", msg: "未登录账号" };
        var g = gricCfg(c);
        if (!g.secret) return { ok: false, msg: "缺少内置的车辆查询配置" };
        c = ensureToken(onLog);
        log(onLog, "正在从账号获取绑定车辆…");
        var ac = getLynkAccessCode(c);
        var jwt = getGricJwt(ac, g);
        var headers = gricBaseHeaders(jwt, g);
        headers["x-signature"] = buildGricSignature("GET", GRIC_FAVORITE_PATH, headers, "", "", g.secret);
        headers["accept"] = "application/json";
        var resp = httpRequest("GET", GRIC_BASE_URL + GRIC_FAVORITE_PATH, headers, null);
        var j = parseJsonSafe(resp, "favorite vehicles");
        var status = resp.status;
        var code = (j && j.code !== undefined) ? ("" + j.code) : "";
        if (status !== 200 || (code && code !== "0" && code !== "200")) {
            return { ok: false, msg: "查询车辆失败：" + ("" + ((j && (j.msg || j.message)) || status || "")).substring(0, 100) };
        }
        var arr = j && j.data;
        if (!arr || typeof arr.length !== "number") arr = [];
        var out = [];
        for (var i = 0; i < arr.length; i++) {
            var v = arr[i] || {};
            var vin = ("" + (v.vin || "")).toUpperCase();
            if (!/^[A-HJ-NPR-Z0-9]{17}$/.test(vin)) continue;
            out.push({
                vin: vin,
                modelCode: "" + (v.modelCode || ""),
                modelName: "" + (v.seriesName || v.modelName || v.modelCode || ""),
                seriesCode: "" + (v.seriesCode || v.modelCode || ""),
                plateNo: "" + (v.plateNo || ""),
                defaultCarFlag: !!v.defaultCarFlag
            });
        }
        if (!out.length) return { ok: false, msg: "账号下未找到已绑定车辆" };
        log(onLog, "已获取 " + out.length + " 辆绑定车辆");
        return { ok: true, vehicles: out };
    } catch (e) {
        return { ok: false, msg: errMsg(e).substring(0, 200) };
    }
}

module.exports = {
    configure: configure,
    available: available,
    reload: reload,
    status: status,
    runCheckin: runCheckin,
    runShare: runShare,
    getEnergy: getEnergy,
    querySignInfo: querySignInfo,
    refreshNow: refreshNow,
    getToken: getToken,
    newDeviceId: newDeviceId,
    loginSecurityConfig: loginSecurityConfig,
    loginValidateGeetest: loginValidateGeetest,
    loginSendSms: loginSendSms,
    loginByMobileCode: loginByMobileCode,
    logout: logout,
    fetchVehicles: fetchVehicles
};
