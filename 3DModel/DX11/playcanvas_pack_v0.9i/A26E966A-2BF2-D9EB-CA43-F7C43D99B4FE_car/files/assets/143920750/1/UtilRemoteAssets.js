function addRemoteProjectAssets(app, baseUrl, configJson) {

    if (baseUrl.endsWith('/')) {
        baseUrl = baseUrl.substring(0, baseUrl.length - 1);
    }

    // configJson.application_properties.layers
    // configJson.application_properties.layerOrder
    (function () {
        var layers = configJson.application_properties.layers;
        var layerOrder = configJson.application_properties.layerOrder;
        var layerList = [];
        var layerMap = new Map();
        var layerNameLocalIdMap = {};
        var remoteId2Local = new Map();
        var sublayerSet = new Set();
        var maxId = 0;
        var l, i, r, o, lid, rid;
        for (i = 0; i < app.scene.layers.layerList.length; ++i) {
            l = app.scene.layers.layerList[i];
            if (!layerMap.has(l.id)) {
                layerMap.set(l.id, l);
                layerNameLocalIdMap[l.name] = l.id;
            }
            if (l.id > maxId)
                maxId = l.id;
            sublayerSet.add(`${l.name};${app.scene.layers.subLayerList[i]}`);
            layerList.push({
                localId: l.id,
                remoteId: null,
                name: l.name,
                isTransparent: app.scene.layers.subLayerList[i],
                enabled: app.scene.layers.subLayerEnabled[i]
            });
        }

        for (i = 0; i < layerOrder.length; ++i) {
            o = layerOrder[i];
            //o.transparent
            //o.enabled
            //o.layer
            r = layers[o.layer];
            //r.name
            //r.opaqueSortMode
            //r.transparentSortMode
            rid = o.layer;
            if (layerNameLocalIdMap.hasOwnProperty(r.name)) {
                if (!remoteId2Local.has(rid)) {
                    lid = layerNameLocalIdMap[r.name];
                    remoteId2Local.set(rid, lid);
                }
            }
        }

        var assetsJson = configJson.assets;
        for (var assetId in assetsJson) {
            var assetData = assetsJson[assetId];
            if (!assetData || !assetData.data || !assetData.data.entities) continue;
            var entities = assetData.data.entities;
            for (var uuid in entities) {
                var e = entities[uuid];
                if (!e || !e.components) continue;
                var comps = [e.components.camera,
                e.components.light,
                e.components.model,
                e.components.render]
                    .filter(function (c) { return c && c.layers; });
                for (var comp of comps) {
                    comp.layers = comp.layers.map(function (layer) { return remoteId2Local.get(layer); })
                        .filter(function (l) { return l || l === 0; });
                }
            }
        }

        // console.log(layerList);
        layerMap.clear();
    })();
    // configJson.application_properties.batchGroups
    (function () {
        var batchId, batchGroup, batchData, maxBatchId;
        var bgName2LocalId = {};
        var bgRemote2Local = new Map();
        maxBatchId = 0;
        for (batchId in app.batcher._batchGroups) {
            batchGroup = app.batcher._batchGroups;
            bgName2LocalId[batchGroup.name] = batchGroup.id;
            if (batchGroup.id > maxBatchId)
                maxBatchId = batchGroup.id;
        }
        var batchGroups = configJson.application_properties.batchGroups;
        for (batchData of batchGroups) {
            batchId = null;
            if (bgName2LocalId.hasOwnProperty(batchData.name)) {
                batchId = bgName2LocalId[batchData.name];
                bgRemote2Local.set(batchData.id, batchId);
            }
            if (batchId === null) {
                maxBatchId++;
                batchId = maxBatchId;
                bgRemote2Local.set(batchData.id, batchId);
                app.batcher.addGroup(batchData.name, batchData.dynamic, batchData.maxAabbSize, batchId, batchData.layers);
            }
        }
        var assetsJson = configJson.assets;
        for (var assetId in assetsJson) {
            var assetData = assetsJson[assetId];
            if (!assetData || !assetData.data || !assetData.data.entities) continue;
            var entities = assetData.data.entities;
            for (var uuid in entities) {
                var e = entities[uuid];
                if (!e || !e.components) continue;
                var comps = [
                    e.components.model,
                    e.components.render]
                    .filter(function (c) { return c; });
                for (var comp of comps) {
                    if (bgRemote2Local.has(comp.batchGroupId)) {
                        comp.batchGroupId = bgRemote2Local.get(comp.batchGroupId);
                    } else {
                        comp.batchGroupId = null;
                    }
                }
            }
        }
    })();
    var assetsJson = configJson.assets;
    var scripts = configJson.application_properties.scripts;
    var assetRegistry = app.assets;
    var maxAssetId = -999;
    for (var _a of assetRegistry._assets) {
        var id = _a.id;
        if (typeof id === 'string')
            id = parseInt(id);
        if (id > maxAssetId)
            maxAssetId = id;
    }
    // deleted max assets may be used
    maxAssetId += 999;
    var keys = Object.keys(assetsJson);
    var assetMap = new Map();
    for (var k of keys) {
        var ik = parseInt(k);
        assetMap.set(ik, ++maxAssetId);
    }
    var outAssetsJson = {};
    for (var id in assetsJson) {
        var assetData = assetsJson[id];
        if (!assetData) continue;
        // if (assetData.type !== 'script')
        //     assetData.preload = false;
        var objs = [assetData];
        assetData.id = `${assetMap.get(parseInt(id))}`;
        assetsJson[id] = null;
        outAssetsJson[assetData.id] = assetData;
        while (objs.length > 0) {
            var o = objs.shift();
            for (var attr in o) {
                var v = o[attr];
                if (v === '__game-scripts.js' || typeof v === 'string' && v.startsWith('files/assets')) {
                    o[attr] = `${baseUrl}/${v}`;
                } else if (assetMap.has(v)) {
                    o[attr] = assetMap.get(v);
                } else if (typeof v === 'object') {
                    objs.push(v);
                }
            }
        }
    }
    scripts = scripts.map(function (a) { return assetMap.get(a); }).filter(function (a) { return a; });
    scripts.filter(function (a) { return !outAssetsJson[a].data.loadingType && outAssetsJson[a].preload; });
    for (var s of scripts) {
        app.scriptsOrder.push(s);
    }
    app._parseAssets(outAssetsJson);
    return assetMap;
}

// var l, ll, ls, ldata, arrLeft, arrRight, i, j, r, o, lid, rid, prelName, prelTransparent, preo, prer, prelkey, key, insertI;
//
// for (i = 0; i < layerOrder.length; ++i) {
//     o = layerOrder[i];
//     //o.transparent
//     //o.enabled
//     //o.layer
//     r = layers[o.layer];
//     //r.name
//     //r.opaqueSortMode
//     //r.transparentSortMode
//     rid = o.layer;
//     if (!layerNameLocalIdMap.hasOwnProperty(r.name)) {
//         // new layer
//         if (!remoteId2Local.has(rid)) {
//             lid = ++maxId;
//             remoteId2Local.set(rid, lid);
//             l = new pc.Layer({
//                 name: r.name,
//                 id: lid,
//                 opaqueSortMode: r.opaqueSortMode,
//                 transparentSortMode: r.transparentSortMode
//             });
//             layerMap.set(l.id, l);
//             layerNameLocalIdMap[l.name] = l.id;
//         }
//     } else {
//         if (!remoteId2Local.has(rid)) {
//             lid = layerNameLocalIdMap[r.name];
//             remoteId2Local.set(rid, lid);
//         }
//     }
//     if (!l) {
//         l = layerMap.get(layerNameLocalIdMap[r.name]);
//     }
//     // insert sublayer
//     prelName = null;
//     prelTransparent = false;
//     preo = null;
//     prer = null;
//     j = i;
//     key = `${r.name};${o.transparent}`;
//     if (sublayerSet.has(key)) continue;
//     do {
//         if (j <= 0) break;
//         preo = layerOrder[j];
//         prer = layers[o.layer];
//         prelkey = `${prer.name};${preo.transparent}`;
//         j--;
//     }
//     while (!sublayerSet.has(prelkey));
//     if (prer) {
//         prelName = prer.name;
//         prelTransparent = preo.transparent;
//     }
//     if (prelName === null) {
//         insertI = 0;
//     } else {
//         for (j = 0; j < app.scene.layers.layerList.length; ++j) {
//             ll = app.scene.layers.layerList[j];
//             ls = app.scene.layers.subLayerList[j];
//             if (ll.name === prelName && ls === prelTransparent) {
//                 break;
//             }
//         }
//         j++;
//         insertI = j;
//     }
//     // insert before insertI;
//     ldata = {
//         localId: l.id,
//         remoteId: null,
//         name: l.name,
//         isTransparent: o.transparent,
//         enabled: o.enabled
//     };
//     console.log(ldata);
//     sublayerSet.add(key);
//     if (insertI === 0) {
//         layerList.unshift(ldata);
//     } else if (insertI >= layerList.length) {
//         layerList.push(ldata);
//     } else {
//         arrLeft = layerList.slice(0, insertI);
//         arrRight = layerList.slice(insertI);
//         arrLeft.push(ldata);
//         layerList = arrLeft.concat(arrRight);
//         arrLeft = null;
//         arrRight = null;
//     }
// }