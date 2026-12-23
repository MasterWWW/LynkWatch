var HelpFunctions = {};

/*
 * canvas 退出全网页模式，不填充。根据canvas的长宽设置大小。
*/
HelpFunctions.resizeCanvas = function(app){
    if(!app)
        app = pc.app;
    canvas = app.graphicsDevice.canvas;
    app.setCanvasFillMode(pc.FILLMODE_NONE);
    app.resizeCanvas(canvas.innerWidth, canvas.innerHeight);
};

/*
 * canvas 全网页模式。
*/
HelpFunctions.fullscreenCanvas = function(app){
    if(!app)
        app = pc.app;
    app.setCanvasFillMode(pc.FILLMODE_FILL_WINDOW);
};

HelpFunctions.noMsaa = function(){
    var ua = window.navigator.userAgent;
    return pc.platform.android || ua.includes('AppleWebKit') && (ua.includes('15.4') || ua.includes('15_4'));
};

HelpFunctions.checkCnavasOption = function () {
    if (HelpFunctions.noMsaa())
        window.CONTEXT_OPTIONS.antialias = false;
};

/*
 * 切换车轮、轮毂。由和车相关的具体脚本实现。
 * 参数;
 * targetMeshConfig: 车轮、轮毂模型面显示的配置。如'gr01'等
 * targetMaterialConfig: 车轮、轮毂模型材质的配置。如'gr01'等
*/
HelpFunctions.changeTire = undefined;

HelpFunctions.now = ((typeof window !== 'undefined') && window.performance && window.performance.now) ? window.performance.now.bind(window.performance) : Date.now.bind(Date);
HelpFunctions.startTimeStatistic = function (app) {
    return new Promise(function (resolve, reject) {
        var timeBegin = HelpFunctions.now();
        var timeStartConfigure = 0;
        var timeStartPreload = 0;
        var timeStartLoadScene = 0;
        var timeStart = 0;
        // var timeStartUpdate = 0;
        // var timeStartRender = 0;
        var timeFrameEnd = 0;
        var origin_Application_configure = app.configure;
        app.configure = function () {
            timeStartConfigure = HelpFunctions.now();
            return origin_Application_configure.apply(this, arguments);
        };
        var origin_Application_preload = app.preload;
        app.preload = function () {
            timeStartPreload = HelpFunctions.now();
            return origin_Application_preload.apply(this, arguments);
        };
        var origin_Application_loadScene = app.loadScene;
        app.loadScene = function () {
            timeStartLoadScene = HelpFunctions.now();
            return origin_Application_loadScene.apply(this, arguments);
        };
        app.once('start', function (data) {
            timeStart = data.timestamp;
        });
        // app.once('frameupdate', function (ms) {
        //     timeStartUpdate = HelpFunctions.now();
        // });
        // app.once('framerender', function () {
        //     timeStartRender = HelpFunctions.now();
        // });
        app.once('frameend', function (data) {
            timeFrameEnd = data.timestamp;
            resolve({
                timeBegin: timeBegin,
                timeStartConfigure: timeStartConfigure,
                timeStartPreload: timeStartPreload,
                timeStartLoadScene: timeStartLoadScene,
                timeStart: timeStart,
                // timeStartUpdate: timeStartUpdate,
                // timeStartRender: timeStartRender,
                timeFrameEnd: timeFrameEnd
            });
        });
    });
};
HelpFunctions.printTimeStatistic = function (stat) {
    return `    time configure: ${stat.timeStartPreload - stat.timeStartConfigure} ms
    time preload: ${stat.timeStartLoadScene - stat.timeStartPreload} ms
    time load scene: ${stat.timeStart - stat.timeStartLoadScene} ms
    time initial render: ${stat.timeFrameEnd - stat.timeStart} ms
    time total: ${stat.timeFrameEnd - stat.timeStartPreload} ms`;
};
HelpFunctions.printTimeStatistic2 = function (stat) {
    return `    total: ${stat.timeFrameEnd - stat.timeStartPreload} ms
    load: ${stat.timeStart - stat.timeStartPreload} ms
    first: ${stat.timeFrameEnd - stat.timeStart} ms`;
};

HelpFunctions.setTouchable = function (touchable) {
    if (!pc || !pc.app) return;
    if (touchable) {
        if (pc.app.mouse)
            pc.app.mouse.attach(pc.app.graphicsDevice.canvas);
        if (pc.app.touch)
            pc.app.touch.attach(pc.app.graphicsDevice.canvas);
    } else {
        if (pc.app.mouse)
            pc.app.mouse.detach();
        if (pc.app.touch)
            pc.app.touch.detach();
    }
    // if (!pc.app.scene || !pc.app.scene.root || !pc.app.scene.root.script || !pc.app.scene.root.script.sceneEntityFinder) return;
    // var finder = pc.app.scene.root.script.sceneEntityFinder;
};