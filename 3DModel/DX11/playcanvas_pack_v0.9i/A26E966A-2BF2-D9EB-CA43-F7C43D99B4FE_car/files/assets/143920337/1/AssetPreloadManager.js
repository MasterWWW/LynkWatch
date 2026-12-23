/* jshint esversion: 6 */

window.car = window.car || {};
window.precompile_shader = window.precompile_shader || {};
if (typeof (window.car.PRELOAD_CAR_ID) !== 'number')
    // 设置初始车辆配置 1 无车
    window.car.PRELOAD_CAR_ID = 1;
if (typeof (window.car.CAR_EXTERIOR_ID) !== 'number')
    window.car.CAR_EXTERIOR_ID = 161;

var AssetPreloadManager = {};

AssetPreloadManager.log = function (message) {
    let now = new Date();
    let hh = now.getHours();
    let mm = now.getMinutes();
    let ss = now.getSeconds();
    let ms = now.getMilliseconds();
    console.log(`[frame: ${pc.app.frame}][${hh}:${mm}:${ss}:${ms}] ${message}`);
};

AssetPreloadManager.getQueryParameter = function (name) {
    if (!name || !name.length) return null;
    var reg = new RegExp(name + '=[^?&]*[^&$]');
    var m = window.location.search.match(reg);
    if (!m || m.length <= 0) return null;
    return m[0].substring(name.length + 1);
};
//scene_vehicle;scene
AssetPreloadManager.tags = [
    ["scene_vehicle", 'lynk_08', "lynk_08_gr01", "scene"],
    ['scene', "scene_vehicle"],
    ["scene_vehicle", 'lynk_08', "lynk_08_gr02", "scene"],
];

AssetPreloadManager.indeies = [
    0,
    1,
    2
];

AssetPreloadManager.precomlieShader = [
    'lynk_08',
    'scene',
    "lynk_08"
];

AssetPreloadManager.events = new pc.EventHandler();

AssetPreloadManager.loadAssetLoadConfig = function (app, callback, scope) {
    var configAssetTag = 'asset-config';
    var assets = app.assets.findByTag(configAssetTag);
    if (!assets || assets.length <= 0) {
        if (typeof callback === 'function')
            callback.call(scope, null);
        return;
    }
    var configAsset = assets[0];
    if (configAsset.resource) {
        var i;
        if (configAsset.resource.tags instanceof Array) {
            AssetPreloadManager.tags.length = 0;
            for (i = 0; i < configAsset.resource.tags.length; ++i) {
                AssetPreloadManager.tags.push(configAsset.resource.tags[i]);
            }
        }
        if (configAsset.resource.indeies instanceof Array) {
            AssetPreloadManager.indeies.length = 0;
            for (i = 0; i < configAsset.resource.indeies.length; ++i) {
                AssetPreloadManager.indeies.push(configAsset.resource.indeies[i]);
            }
        }
        if (configAsset.resource.precomlieShader instanceof Array) {
            AssetPreloadManager.precomlieShader.length = 0;
            for (i = 0; i < configAsset.resource.precomlieShader.length; ++i) {
                AssetPreloadManager.precomlieShader.push(configAsset.resource.precomlieShader[i]);
            }
        }
        if (typeof configAsset.resource.car_default === 'object') {
            var carKs = Object.keys(configAsset.resource.car_default);
            if (carKs && carKs.length > 0) {
                window.car = window.car || {};
                for (var cark of carKs) {
                    window.car[cark] = configAsset.resource.car_default[cark];
                }
            }
        }
        AssetPreloadManager.options = {};
        var ks = Object.keys(configAsset.resource);
        for (var k of ks) {
            if (k === 'tags' || k === 'indeies' || k === 'precomlieShader' || k === 'car_default') continue;
            AssetPreloadManager.options[k] = configAsset.resource[k];
        }
        if (typeof callback === 'function')
            callback.call(scope, configAsset.resource);
    } else {
        configAsset.once('load', AssetPreloadManager.loadAssetLoadConfig.bind(this, app, callback, scope), this);
        app.assets.load(configAsset);
    }
};

AssetPreloadManager.setPreloadByTag = function (tags, isPreload) {
    if (isPreload === undefined)
        isPreload = true;
    else
        isPreload = !!isPreload;
    if (!(tags instanceof Array)) {
        tags = [tags];
    }
    var assets = pc.app.assets.findByTag.apply(pc.app.assets, tags);
    if (!assets || assets.length <= 0) return;
    var preloadDef = Object.getOwnPropertyDescriptor(pc.Asset.prototype, 'preload');
    var use_preload_getter = !!preloadDef.get;
    assets.forEach(function (a) {
        if (!a) return;
        a.preload = isPreload;
        if (use_preload_getter) {
            a._preload = isPreload;
        } else {
            a.preload = isPreload;
        }
    });
};

AssetPreloadManager.getAllAssetsTags = function (otherTags) {
    var ret = (otherTags instanceof Array) ? otherTags : [];
    for (var a of AssetPreloadManager.tags)
        ret = ret.concat(a);
    return ret;
};

AssetPreloadManager.unloadAssetsByTag = function (tags, protectedTags) {
    if (tags != null && !(tags instanceof Array)) {
        tags = [tags];
    }
    var assets = tags == null ? pc.app.assets.list().filter(function (a) { switch (a.type) { case 'folder': case 'script': return false; }return true; }) : pc.app.assets.findByTag.apply(pc.app.assets, tags);
    if (!assets || assets.length <= 0) return;
    if (protectedTags != null) {
        if (!(protectedTags instanceof Array))
            protectedTags = [protectedTags];
        var protectedAssets = pc.app.assets.findByTag.apply(pc.app.assets, protectedTags);
        assets = AssetPreloadSetting.assetSetSubtraction(assets, protectedAssets);
    }
    assets.forEach(function (a) {
        if (!a) return;
        a.unload();
    });
};

AssetPreloadManager.loadAssetsByTag = function (tags, assetLoadedCallback) {
    if (tags != null && !(tags instanceof Array)) {
        tags = [tags];
    }
    var assets = tags == null ? pc.app.assets.list().filter(function (a) { switch (a.type) { case 'folder': case 'script': return false; }return true; }) : pc.app.assets.findByTag.apply(pc.app.assets, tags);
    if (!assets || assets.length <= 0) return Promise.resolve();
    return new Promise(function (resolve, reject) {
        var scope = {};
        var _check = function () {
            var notLoaded = assets.filter(function (a) { return !a.loaded; });
            if (notLoaded && notLoaded.length > 0) {
                if (typeof assetLoadedCallback === 'function')
                    assetLoadedCallback(assets.length - (notLoaded ? notLoaded.length : 0), assets.length);
                return;
            }
            pc.app.assets.off('load', _check, scope);
            resolve(assets);
        };
        pc.app.assets.on('load', _check, scope);

        assets.forEach(function (a) {
            if (!a) return;
            pc.app.assets.load(a);
        });
        _check();
    });
};

AssetPreloadManager.loadAssetsByPreloadSetting = function (assetLoadedCallback) {
    var tags = AssetPreloadManager.tags[car.PRELOAD_CAR_ID];
    return AssetPreloadManager.loadAssetsByTag(tags, assetLoadedCallback);
};

AssetPreloadManager.unloadAssetsByPreloadSetting = function () {
    var tags = AssetPreloadManager.getAllAssetsTags();
    var protectedTags = AssetPreloadManager.tags[car.PRELOAD_CAR_ID];
    return AssetPreloadManager.unloadAssetsByTag(tags, protectedTags);
};

AssetPreloadManager.setPreload = function (callback, scope) {
    if (typeof car.FRAME_SKIP !== 'number') {
        var s = AssetPreloadManager.getQueryParameter('skip');
        if (s)
            car.FRAME_SKIP = parseInt(s);
    }

    var carId = AssetPreloadManager.getQueryParameter('vehicle');
    if (carId)
        window.car.PRELOAD_CAR_ID = parseInt(carId);

    var extId = AssetPreloadManager.getQueryParameter('exterior');
    if (extId)
        window.car.CAR_EXTERIOR_ID = parseInt(extId);

    var no_mirror = AssetPreloadManager.getQueryParameter('no-mirror');
    if (no_mirror)
        window.NO_MIRROR = true;

    var mirror_limit = AssetPreloadManager.getQueryParameter('mirror-limit');
    if (mirror_limit) {
        window.car.MIRROR_LIMIT = parseInt(mirror_limit);
    }

    AssetPreloadManager.loadAssetLoadConfig(pc.app, function (config) {
        if (AssetPreloadManager.options && AssetPreloadManager.options.NO_MIRROR) {
            window.NO_MIRROR = true;
        }

        AssetPreloadManager.events.fire('asset-config:load');
        window.car.INIT_CAR_ID = AssetPreloadManager.indeies[window.car.PRELOAD_CAR_ID];
        console.log('set preload index: ' + window.car.PRELOAD_CAR_ID);
        var tag;
        for (var i = 0; i < AssetPreloadManager.tags.length; ++i) {
            tag = null;
            tag = AssetPreloadManager.tags[i];
            if (!tag) continue;
            if (i !== window.car.PRELOAD_CAR_ID)
                AssetPreloadManager.setPreloadByTag(tag, false);
        }
        tag = null;
        tag = AssetPreloadManager.tags[window.car.PRELOAD_CAR_ID];
        if (!tag) return;
        AssetPreloadManager.setPreloadByTag(tag, true);

        if (typeof callback === 'function')
            callback.call(scope);
    });
};

// 将预加载分成两段, preload和precompile
// 分别通过AssetPreloadManager.isPreloaded和AssetPreloadManager.isPrecompiled标记
// 只有当两者都完成后, 才执行preload的回调, 这个回调保存在AssetPreloadManager.preloadCallback

AssetPreloadManager.injectAppPreload = function () {
    var AppClass = pc.AppBase || pc.Application;
    if (!pc || !AppClass) return;
    if (AppClass.prototype._origin_preloadFunc && AppClass.prototype._origin_preloadFunc !== AppClass.prototype.preload) return;
    AppClass.prototype._origin_preloadFunc = AppClass.prototype.preload;
    AppClass.prototype.preload = function (callback) {

        var debug = AssetPreloadManager.getQueryParameter('debug');
        if (!debug)
            // 加载资源失败将会重新加载很多次，近乎于无限加载
            // pc.app.loader.enableRetry(Number.MAX_SAFE_INTEGER);
            pc.app.loader.enableRetry();

        AssetPreloadManager.isPreloaded = false;

        var remoteAssetP = null;
        if (window.car.remoteScenePackages) {
            var remoteLabels = Object.keys(window.car.remoteScenePackages);
            if (remoteLabels.length > 0) {
                this._remoteAssets = new RemoteAssetManager(this);
                remoteAssetP = this._remoteAssets.load(window.car.remoteScenePackages);
            }
        }

        var preloadFn = function () {
            AssetPreloadManager.setPreload(function () {
                var pre_shader = window.precompile_shader[AssetPreloadManager.precomlieShader[window.car.PRELOAD_CAR_ID]];

                if (typeof (pre_shader) === 'function')
                    pre_shader();
                else {
                    AssetPreloadManager.isPrecompiled = true;
                    // console.error('precompile_shader not found');
                }

                AssetPreloadManager.preloadCallback = callback;

                AppClass.prototype._origin_preloadFunc.call(this, function () {
                    AssetPreloadManager.isPreloaded = true;
                    if (AssetPreloadManager.isPrecompiled) {
                        if (typeof (AssetPreloadManager.preloadCallback) == 'function') {
                            AssetPreloadManager.preloadCallback();
                            AssetPreloadManager.preloadCallback = null;
                        }
                    }
                });
            }, this);
        }.bind(this);

        var getConfigsFailFn = function (err) {
            // this.fire('remote:assets:config:fail', err);
            if (window.CunFan) {
                if (typeof window.CunFan.IsLoading == 'function') {
                    window.CunFan.IsLoading(err, '场景url文件未找到')
                }
            }
            // preloadFn();
        }.bind(this);

        // this.on("remote:assets:config:fail", function(err){
        //     console.log('llll')

        // }, this)

        if (remoteAssetP) {
            remoteAssetP.catch(getConfigsFailFn).finally(preloadFn);
        } else {
            preloadFn();
        }
    };

    // 这里添加了一组消息
    // precompile:start
    // precompile:progress
    // precompile:end
    // 主要是precompile:progress, 配合preload:progress计算正确的加载进度

    pc.ProgramLibrary.prototype._precompile = function* (cache) {
        AssetPreloadManager.isPrecompiled = false;
        pc.app.fire("precompile:start");
        if (cache) {
            var shaders = new Array(cache.length);
            for (var i = 0; i < cache.length; i++) {
                if (cache[i].name === "standard") {
                    var opt = cache[i].options;
                    var defaultMat = this._getDefaultStdMatOptions(opt.pass);
                    for (var p in defaultMat) {
                        if (defaultMat.hasOwnProperty(p) && opt[p] === undefined)
                            opt[p] = defaultMat[p];
                    }
                    // Patch device specific properties
                    opt.useTexCubeLod = this._device.useTexCubeLod;
                }
                shaders[i] = this.getProgram(cache[i].name, cache[i].options);
                // AssetPreloadManager.log('shader ' + cache[i].name + ' ' + (i + 1) + '/' + cache.length);
                pc.app.fire("precompile:progress", (i + 1) / cache.length);
                yield null;
            }
            // Uncomment to force finish linking after preload
            // var device = this._device;
            // var forceLink = function () {
            //     for (var i = 0; i < shaders.length; i++) {
            //         device.postLink(shaders[i]);
            //     }
            // };
            // pc.Application.getApplication().on("preload:end", forceLink);
        }
        pc.app.fire("precompile:end");
        AssetPreloadManager.isPrecompiled = true;
        if (AssetPreloadManager.isPreloaded) {
            if (typeof (AssetPreloadManager.preloadCallback) == 'function') {
                AssetPreloadManager.preloadCallback();
                AssetPreloadManager.preloadCallback = null;
            }
        }

        this._precached = true;
    };

    function nextStep(func) {
        // window.requestAnimationFrame(func);
        window.setTimeout(func, 0);
    }

    pc.ProgramLibrary.prototype.precompile = function (cache) {
        var enumrator = this._precompile(cache);

        function frame() {
            var result = enumrator.next();
            if (!result.done)
                nextStep(frame);
        }

        nextStep(frame);
    };
};

AssetPreloadManager.injectAssetLoad = function () {
    var load = pc.AssetRegistry.prototype.load;
    pc.AssetRegistry.prototype.load = function (asset) {
        var tag = AssetPreloadManager.tags[car.PRELOAD_CAR_ID];
        if (!asset.tags.has(tag) && asset.tags.has('lynk_05'))
            console.log(asset);
        load.call(this, asset);
    };
};


AssetPreloadManager.unloadCubemap = function (cubemap) {
    cubemap.unload();
    if (!(cubemap._resources instanceof Array)) return;
    for (var i = 0; i < cubemap._resources.length; ++i) {
        var tex = cubemap._resources[i];
        if (!tex) continue;
        if (!tex.name && !(tex.name.search(/(_prelitCubemap|_faces)/))) continue;
        tex.destroy();
    }
    cubemap._resources = [];
};

AssetPreloadManager.unloadAllAssets = function () {
    AssetPreloadManager.runUnloadProcedure();
    var app = pc.Application.getApplication();
    if (!app) return;
    var assets = app.assets;
    if (!assets) return;
    var assetArray = assets.list();
    if (!(assetArray instanceof Array)) return;
    for (var i = 0; i < assetArray.length; ++i) {
        var asset = assetArray[i];
        if (!asset || (!asset.loaded && !asset.loading)) continue;
        if (asset.id < 0) continue;
        switch (asset.type) {
            case 'script':
            case 'folder':
                continue;
            // case 'cubemap':
            //     AssetPreloadManager.unloadCubemap(asset);
            //     continue;
            //     break;
        }
        asset.unload();
    }
};

AssetPreloadManager.loadAllAssets = function (carIndex) {
    var app = pc.Application.getApplication();
    if (!app) return Promise.reject();
    var assets = app.assets;
    if (!assets) return Promise.reject();
    var tags = AssetPreloadManager.tags[carIndex];
    if (!tags) return Promise.reject();
    return AssetPreloadManager.loadAssetsByTag(tags);
};

AssetPreloadManager.addUnloadProcedure = function (procedure) {
    if (typeof procedure !== 'function') return;
    if (!this.__unloadProcedures)
        this.__unloadProcedures = [];
    this.__unloadProcedures.push(procedure);
};

AssetPreloadManager.runUnloadProcedure = function () {
    if (!this.__unloadProcedures) return;
    for (var i = 0; i < this.__unloadProcedures.length; ++i) {
        this.__unloadProcedures[i]();
    }
    this.__unloadProcedures = null;
};

AssetPreloadManager.cacheAppTick = function () {
    var app = pc.Application.getApplication();
    if (!app) return;
    app.__realTickFunc = app.tick;
};

AssetPreloadManager.stopAppTick = function () {
    var app = pc.Application.getApplication();
    if (!app) return;

    if (typeof app.__realTickFunc !== 'function')
        AssetPreloadManager.cacheAppTick();

    app.root.enabled = false;
    app.tick = function () { };
};

AssetPreloadManager.restartAppTick = function () {
    var app = pc.Application.getApplication();
    if (!app || typeof app.__realTickFunc !== 'function') return;
    app.tick = app.__realTickFunc;
    app.tick();
    app.root.enabled = true;
};

AssetPreloadManager.injectAppPreload();

function AssetPreloadSetting() {
    this.settings = new Map();
}

AssetPreloadSetting.prototype.getDimension = function (name) {
    var _d = this.settings.get(name);
    if (!_d) {
        _d = new AssetPreloadSetting.Dimension();
        this.settings.set(name, _d);
    }
    return _d;
};

AssetPreloadSetting.prototype.getSelectedAssetTags = function (vectorOption) {
    if (!vectorOption) return;
    var dSet = [];
    var vector = [];
    var ret = null;
    var arr;
    var _map = function (ai) { return dimension.get(ai); };
    var _filter = function (a) { return a; };
    for (var d in vectorOption) {
        if (!ret) ret = [];
        arr = vectorOption[d];
        if (typeof arr === 'number')
            arr = [arr];
        if (!(arr instanceof Array) || arr.length <= 0) continue;
        var dimension = this.settings.get(d);
        var attrs = arr.map(_map).filter(_filter);
        if (!(attrs instanceof Array) || attrs.length <= 0) continue;
        dSet.push(attrs);
        vector.push(0);
    }
    if (!ret) return null;

    var increase = function (s) {
        if (s < 0) return false;
        vector[s]++;
        if (vector[s] >= dSet[s].length) {
            vector[s] = 0;
            return increase(s - 1);
        }
        return true;
    };
    var go = true;
    var set = new Set();
    var item, i;
    var _aifdod = function (v) {
        set.add(dSet[i++][v]);
    };
    var _ausiabf = function (v) {
        if (v) item.push(v);
    };
    var _tagsCompare = function (b) { this.tagSetsAreSame(item, b); };
    while (go) {
        item = [];
        set.clear();
        i = 0;
        vector.forEach(_aifdod);
        set.forEach(_ausiabf);
        if (!ret.find(_tagsCompare, this))
            ret.push(item);
        go = increase(vector.length - 1);
    }
    set.clear();
    return ret;
};

AssetPreloadSetting.prototype.tagSetsAreSame = function (arrayA, arrayB) {
    if (!(arrayA instanceof Array) || !(arrayB instanceof Array)) return;
    if (arrayA.length !== arrayB.length) return false;
    var len = arrayA.length;
    var v = [];
    v[len - 1] = false;
    arrayB.forEach(function (b) {
        for (var i = 0; i < len; ++i) {
            if (v[i]) continue;
            if (b !== arrayA[i]) continue;
            v[i] = true;
            break;
        }
    });
    var has = v.filter(function (r) { return !r; });
    return (!has || !has.length);
};

AssetPreloadSetting.prototype.getAllAssetTags = function (dimension) {
    if (typeof dimension === 'string')
        dimension = [dimension];

    var set = new Set();
    var _ahsdghajd = function (i) { set.add(i); };
    if (!dimension || !dimension.length) {
        for (var d of this.settings) {
            d[1].data.forEach(_ahsdghajd);
        }
    } else {
        dimension.forEach(function (i) {
            this.settings(i).data.forEach(_ahsdghajd);
        }, this);
    }
    var ret = [];
    set.forEach(function (i) { ret.push(i); });
    set.clear();
    return ret;
};

AssetPreloadSetting.Dimension = function (data) {
    this.data = data || [];
};

AssetPreloadSetting.Dimension.prototype.get = function (index) {
    if (typeof index !== 'number' || index < 0 || index >= this.data.length) return;
    return this.data[index];
};

AssetPreloadSetting.Dimension.prototype.set = function (index, tag) {
    if (typeof tag !== 'string' || typeof index !== 'number' || index < 0 || index >= this.data.length) return;
    this.data[index] = tag;
};

AssetPreloadSetting.Dimension.prototype.add = function (tag) {
    if (typeof tag !== 'string') return;
    this.data.push(tag);
};

AssetPreloadSetting.assetSetSubtraction = function (arrayA) {
    if (arguments.length <= 0) return;
    if (!(arrayA instanceof Array) || arrayA.length <= 0) return;
    var setA = new Set();
    arrayA.forEach(function (a) { setA.add(a); });
    var ret = [];
    var setB = null;
    var _intoSetB = function (a) { setB.add(a); };
    var _intoArray = function (s) { if (!setB || !setB.has(s)) ret.push(s); };
    for (var i = 1; i < arguments.length; ++i) {
        var arr = arguments[i];
        if (!(arr instanceof Array) || arr.length <= 0) continue;
        if (!setB) setB = new Set();
        arr.forEach(_intoSetB);
    }
    setA.forEach(_intoArray);
    setA.clear();
    if (setB) setB.clear();
    return ret;
};

AssetPreloadSetting.assetSetUnion = function (arrayA) {
    if (arguments.length <= 0) return;
    var ret = null;
    var set = null;
    var _intoSet = function (a) { set.add(a); };
    var _intoArray = function (s) { ret.push(s); };
    for (var i = 0; i < arguments.length; ++i) {
        var arr = arguments[i];
        if (!(arr instanceof Array) || arr.length <= 0) continue;
        if (!ret) ret = [];
        if (!set) set = new Set();
        arr.forEach(_intoSet);
    }
    if (!ret) return;
    set.forEach(_intoArray);
    if (set) set.clear();
    return ret;
};

AssetPreloadSetting.assetSetIntersection = function (arrayA) { };

function VideoHandler() {
    this.retryRequests = false;
}

Object.assign(VideoHandler.prototype, {
    load: function (url, callback) {
        if (typeof url === 'string') {
            url = {
                load: url,
                original: url
            };
        }

        pc.http.get(url.load, {
            retry: this.retryRequests
        }, function (err, response) {
            if (!err) {
                callback(null, response);
            } else {
                callback("Error loading video resource: " + url.original + " [" + err + "]");
            }
        });
    },

    open: function (url, data) {
        return [];
    },

    patch: function (asset, assets) {
    }
});

var patchVideoLoad = {
    _ignoreAssetType: ['script'],
    pc_AssetTegistry_add: pc.AssetRegistry.prototype.add,
    inject: function () {
        pc.AssetRegistry.prototype.add = function (asset) {
            if (patchVideoLoad._ignoreAssetType.indexOf(asset.type) < 0 && asset.id >= 0)
                asset.preload = false;
            // else
            //     console.log(asset);
            if (pc.app && !pc.app._registeredVideoHandler) {
                pc.app.loader.addHandler('video', new VideoHandler());
                pc.app._registeredVideoHandler = true;
            }
            if (asset.type === 'audio' && pc.path.getExtension(asset.getFileUrl()).toLowerCase() === '.mp4') {
                asset.type = 'video';
            }
            patchVideoLoad.pc_AssetTegistry_add.call(this, asset);
        };
    }
};
patchVideoLoad.inject();

var RemoteAssetManager = (function () {
    function RemoteAssetManager(app) {
        this.app = app;
    };

    /**
     * config: {
     *      label: baseUrl
     * }
     */
    RemoteAssetManager.prototype.load = function load(config) {
        this.payload = this.payload || {};
        var ps = [];
        for (var label in config) {
            var baseUrl = config[label];
            if (baseUrl.endsWith('/')) {
                baseUrl = baseUrl.substring(0, baseUrl.length - 1);
            }
            this.payload[label] = {
                baseUrl: baseUrl,
                assetMap: null
            };
            var p = new Promise(function (resolve, reject) {
                var tmp_url = `${baseUrl}/config.json`;
                pc.http.get(tmp_url, {}, function (err, response) {
                    if (err) {
                        reject([tmp_url, err]);
                    }
                    if (response) {
                        resolve([label, response]);
                    }
                });
            });
            ps.push(p);
        }
        var payload = this.payload;
        var app = this.app;
        return Promise.all(ps).then(function (results) {
            for (var result of results) {
                if (!(result instanceof Array)) continue;
                var label = result[0];
                var response = result[1];
                var remote = payload[label];
                if (!remote) continue;
                remote.assetMap = addRemoteProjectAssets(app, remote.baseUrl, response);
                for (var pair of remote.assetMap) {
                    app.assets.get(pair[1])._remoteLabel = label;
                }
            }
        });
    };

    RemoteAssetManager.prototype.getAsset = function getAsset(remoteLabel, remoteAssetId) {
        if (!this.payload || !this.app) return null;
        var remote = this.payload[remoteLabel];
        if (!remote) return null;
        var map = remote.assetMap;
        if (!map) return null;
        if (!map.has(remoteAssetId)) return null;
        return this.app.assets.get(map.get(remoteAssetId));
    };

    RemoteAssetManager.prototype.findAssets = function findAssets(remoteLabel, remoteTages) {
        if (!this.payload || !this.app) return null;
        var remote = this.payload[remoteLabel];
        if (!remote) return null;
        var map = remote.assetMap;
        if (!map) return null;
        return this.app.assets.findByTag(remoteTages)
            .filter(function (a) {
                return a._remoteLabel === remoteLabel;
            });
    };

    return RemoteAssetManager;
})();

function getProjectAssets(projectId, authorization) {
    var url = `https://playcanvas.com/api/projects/${projectId}/assets?limit=30`;
    var option = {
        headers: {
            Authorization: `Bearer ${authorization}`
        }
    };
    var assets = [];
    var getAssetsFn = function (start, resolve, reject) {
        pc.http.get(`${url}/&skip=${start}`, option, function (err, response) {
            if (err) {
                reject(err);
            } else {
                var result = response.result;
                result = result || [];
                var pagination = response.pagination;
                var total = pagination.total;
                for (var a of result) {
                    assets.push(a);
                }
                var rest = total - assets.length;
                if (rest > 0) {
                    getAssetsFn(assets.length, resolve, reject);
                } else {
                    resolve(assets);
                }
            }
        });
    };
    return new Promise(function (resolve, reject) {
        getAssetsFn(0, resolve, reject);
    });
};

function getProjectScenes(projectId, authorization) {
    var url = `https://playcanvas.com/api/projects/${projectId}/scenes`;
    var option = {
        headers: {
            Authorization: `Bearer ${authorization}`
        }
    };
    var getScenesFn = function (resolve, reject) {
        pc.http.get(url, option, function (err, response) {
            if (err) {
                reject(err);
            } else {
                resolve(response.result);
            }
        });
    };
    return new Promise(function (resolve, reject) {
        getScenesFn(resolve, reject);
    });
};