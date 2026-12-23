/* 本地 3D 车模桥接垫片（替代原生 BridgeWebView 的 WebViewJavascriptBridge） */
(function () {
    var handlers = {};
    function toStr(d) {
        try { return typeof d === "string" ? d.substring(0, 300) : JSON.stringify(d); } catch (e) { return ""; }
    }
    var bridge = {
        init: function (cb) { try { if (cb) cb({}); } catch (e) {} },
        registerHandler: function (name, cb) { handlers[name] = cb; },
        callHandler: function (name, data, cb) {
            try { console.log("[car3d] call " + name + " " + toStr(data)); } catch (e0) {}
            if (typeof data === "string") { try { data = JSON.parse(data); } catch (eP) {} }
            if (name === "initialize.callScene") {
                var ok = !!(data && data.init === "success");
                setTimeout(function () {
                    if (ok) {
                        try { console.log("[car3d] scene ok, load car"); } catch (e1) {}
                        bridge._dispatch("carmethod.car", JSON.stringify({ key: "lynkco08" }));
                    }
                }, 120);
            } else if (name === "initialize.callback" && data && data.init === "success") {
                try { console.log("[car3d] READY"); } catch (e2) {}
            } else if (name === "initialize.fail" || name === "initialize.WrongResource" || name === "GeneralError") {
                try { console.log("[car3d] ERR " + name + " " + toStr(data)); } catch (e3) {}
            }
            try { if (cb) cb({}); } catch (e4) {}
        },
        _dispatch: function (name, data) {
            var h = handlers[name];
            if (!h) { try { console.log("[car3d] nohandler " + name); } catch (e0) {} return false; }
            var d = data;
            if (typeof d === "string") { try { d = JSON.parse(d); } catch (e1) {} }
            try { h(d, function () {}); return true; } catch (e2) {
                try { console.log("[car3d] dispatch error " + name + " " + e2); } catch (e3) {}
                return false;
            }
        }
    };
    window.WebViewJavascriptBridge = bridge;
    try { document.dispatchEvent(new Event("WebViewJavascriptBridgeReady")); } catch (e5) {}
    window.__carNative = {
        dispatch: function (name, data) { return bridge._dispatch(name, data); }
    };
})();
