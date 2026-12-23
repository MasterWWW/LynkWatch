package dev.lynkco.probe.feature.auth
import dev.lynkco.probe.core.common.LynkCoSecurityConfig


import org.json.JSONObject

/** 极验 GT4 滑块页面（与 LynkCoHelper/lynkco_login.py 的 HTML 模板同思路）。
 * 页面通过 JavascriptInterface 把 lotNumber/captchaOutput/passToken/genTime 回传。 */
internal fun geetestHtml(config: LynkCoSecurityConfig, scene: String): String {
    val apiServer = config.apiServer.trimEnd('/')
    val host = apiServer.substringAfter("://").trimEnd('/')
    return GEETEST_TEMPLATE
        .replace("__API_SERVER__", apiServer)
        .replace("__CAPTCHA_ID__", JSONObject.quote(config.captchaId))
        .replace("__API_HOST__", JSONObject.quote(host))
        .replace("__SCENE__", JSONObject.quote(scene))
}

private const val GEETEST_TEMPLATE = """<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="utf-8" />
<meta name="viewport" content="width=device-width, initial-scale=1" />
<script src="__API_SERVER__/www/gt4.js"></script>
<style>
  html, body { margin: 0; padding: 0; background: #0b1317; color: #e2e8f0;
      font-family: -apple-system, "PingFang SC", sans-serif; }
  h2 { font-size: 16px; margin: 14px 14px 4px; }
  .hint { color: #94a3b8; margin: 0 14px 8px; font-size: 12px; }
  #captcha-box { margin: 8px 14px; }
  #error-box { color: #f87171; margin: 12px 14px; display: none; }
</style>
</head>
<body>
<h2>领克登录 · 极验滑块</h2>
<p class="hint">完成滑块后自动回到车表联调 App。</p>
<div id="captcha-box"></div>
<div id="error-box">极验 SDK 加载失败，请检查网络后重新获取验证码。</div>
<script>
  function __report(name, payload) {
    try { window.LynkCoGeetest[name](payload || ''); } catch (e) {}
  }
  function __onSuccess(captchaObj) {
    captchaObj.onSuccess(function () {
      var r = captchaObj.getValidate();
      __report('result', JSON.stringify({
        lotNumber: r.lot_number,
        captchaOutput: r.captcha_output,
        passToken: r.pass_token,
        genTime: r.gen_time,
        scene: __SCENE__
      }));
    });
    captchaObj.onError(function () { __report('failed', ''); });
    captchaObj.onClose(function () { __report('closed', ''); });
    captchaObj.appendTo('#captcha-box');
    captchaObj.showBox();
  }
  if (typeof initGeetest === 'function') {
    // 注意：gt4.js 的 makeURL 直接用 protocol + domain 拼地址，protocol 必须带 '//'（与 Python 参考一致）。
    // 只写 'https:' 会拼出 https:captcha4.geely.com/... 的非法地址 → 滑块永远不出现。
    initGeetest({ captchaId: __CAPTCHA_ID__, apiServers: [__API_HOST__], protocol: 'https://' }, __onSuccess);
  } else {
    document.getElementById('error-box').style.display = 'block';
    __report('failed', '');
  }
</script>
</body>
</html>
""";