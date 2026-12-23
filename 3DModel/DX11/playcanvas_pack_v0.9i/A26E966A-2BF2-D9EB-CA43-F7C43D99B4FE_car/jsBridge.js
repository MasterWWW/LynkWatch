var jsBridge = (function () {
    let isAndroid =
        navigator.userAgent.indexOf('Android') > -1 ||
        navigator.userAgent.indexOf('Adr') > -1
    let isiOS = !!navigator.userAgent.match(/\(i[^;]+;( U;)? CPU.+Mac OS X/)

    // 这是必须要写的，用来创建一些设置
    function setupWebViewJavascriptBridge(callback) {
        // Android使用
        if (isAndroid) {
            if (window.WebViewJavascriptBridge) {
                callback(window.WebViewJavascriptBridge)
            } else {
                document.addEventListener(
                    'WebViewJavascriptBridgeReady',
                    () => {
                        callback(window.WebViewJavascriptBridge)
                    },
                    false
                )
            }
        }

        // iOS使用
        if (isiOS) {
            if (window.WebViewJavascriptBridge) {
                return callback(window.WebViewJavascriptBridge)
            }
            if (window.WVJBCallbacks) {
                return window.WVJBCallbacks.push(callback)
            }
            window.WVJBCallbacks = [callback];
            var WVJBIframe = document.createElement('iframe');
            WVJBIframe.style.display = 'none';
            WVJBIframe.src = 'https://__bridge_loaded__';
            document.documentElement.appendChild(WVJBIframe);
            setTimeout(function () {
                document.documentElement.removeChild(WVJBIframe)
            }, 0)
        }
    }
    // 注册回调函数，第一次连接时调用 初始化函数(android需要初始化,ios不用)
    setupWebViewJavascriptBridge(bridge => {
        if (isAndroid) {
            // 初始化
            bridge.init((message, responseCallback) => {
                var data = {
                    'Javascript Responds': 'Wee!',
                }
                responseCallback(data)
            })
        }
    })

    let ret = {
        // js调APP方法 （参数分别为:app提供的方法名  传给app的数据  回调）
        callHandler: function callHandler(name, data, callback) {
            if (isAndroid && typeof data === 'object') {
                data = JSON.stringify(data);
            }
            setupWebViewJavascriptBridge(bridge => {
                bridge.callHandler(name, data, callback)
            })
        },
        // APP调js方法 （参数分别为:js提供的方法名  回调）
        registerHandler: function registerHandler(name, callback) {
            setupWebViewJavascriptBridge(bridge => {
                bridge.registerHandler(name, (data, responseCallback) => {
                    if (isAndroid && typeof data === 'string') {
                        try {
                            data = JSON.parse(data);
                        } catch (e) {
                            // app调用失败
                            window.CunFan.Error(e,name,data)
                        }
                    }
                    callback(data, responseCallback)
                })
            })
        },
    }
    return ret;
})();




// 注册回调函数，这里的name为自定义的方法名'carmethod.chemen.callback'
// jsBridge.registerHandler('carmethod.chemen.callback', (data, responseCallback) => {
//     // 在回调函数中调用window.carmethod.chemen，并传入data中的参数

//     // window.carmethod.chemen('All', 1, false);
//     window.carmethod.chemen(data.select, data.index, data.bool);
//     // 执行responseCallback，以便通知APP，调用成功
//     responseCallback();
// });

// console.log(11)
// 调用window.carmethod.chemen方法，并传入参数，callback为调用成功的回调函数
// jsBridge.callHandler('carmethod.chemen', {
//     select: 'All',
//     index: 1,
//     bool: false
// }, () => {
//     console.log('调用成功')
// });


//  --------------------------------UI----------------------------------------
// 测试ul
// const jsBridgex = {};
// jsBridgex.csCC = (data)=>{
//     if (typeof data.indexLF == 'number') {
//         data.indexLF= data.indexLF*0.95;
//         window.carmethod.chechuang(false, data.indexLF, "LF",true);
//     }
//     if (typeof data.indexRF == 'number') {
//         data.indexRF= data.indexRF*0.95;
//         window.carmethod.chechuang(false, data.indexRF, "RF",true);
//     }
//     if (typeof data.indexLB == 'number') {
//         data.indexLB= data.indexLB*0.95;
//         window.carmethod.chechuang(false, data.indexLB, "LB",true);
//     }
//     if (typeof data.indexRB == 'number') {
//         data.indexRB= data.indexRB*0.95;
//         window.carmethod.chechuang(false, data.indexRB, "RB",true);
//     }
// }
// jsBridgex.csCCUI = (data)=>{
//     if (typeof data.indexLF == 'number') {
//         data.indexLF = data.indexLF*0.95;
//         window.carmethod.chechuang(false, data.indexLF, "LF");
//     }
//     if (typeof data.indexRF == 'number') {
//         data.indexRF = data.indexRF*0.95;
//         window.carmethod.chechuang(false, data.indexRF, "RF");
//     }
//     if (typeof data.indexLB == 'number') {
//         data.indexLB = data.indexLB*0.95;
//         window.carmethod.chechuang(false, data.indexLB, "LB");
//     }
//     if (typeof data.indexRB == 'number') {
//         data.indexRB = data.indexRB*0.95;
//         window.carmethod.chechuang(false, data.indexRB, "RB");
//     }
// }

// jsBridgex.csCSuo = (data)=>{
//     window.carmethod.chesuo(data.isLock)
// }


// jsBridgex.csCCUI({
//     indexLF:0.85,
//     indexRF:0.33,
//     indexLB:0.26,
//     indexRB:0.47,
// })
// jsBridgex.csCC({
//     indexLF:0.47,
//     indexRF:0.26,
//     indexLB:0.33,
//     indexRB:0.85,
// })

// jsBridgex.csCC({
//     indexLF:0,
//     indexRF:0,
//     indexLB:0,
//     indexRB:0,
// })
// jsBridgex.csCC({
//     indexLF:0.08,
//     indexRF:0.08,
//     indexLB:0.08,
//     indexRB:0.08,
// })
// jsBridgex.csCC({
//     indexLF:0.2,
//     indexRF:0.2,
//     indexLB:0.2,
//     indexRB:0.2,
// })
// jsBridgex.csCSuo({
//     isLock:true,
// })


// 车窗动画系数
const CheChuangXS = 0.94;
// 错误数量
window.CunFan.CuoWu = 0;
window.CunFan.CuoWuSZ = [];

// 车窗-ui 带镜头移动
jsBridge.registerHandler('carmethod_ui.chechuang', (data, responseCallback) => {
    if (typeof data.indexLF == 'number') {
        data.indexLF = data.indexLF*CheChuangXS;
        window.carmethod.chechuang(false, data.indexLF, "LF");
    }
    if (typeof data.indexRF == 'number') {
        data.indexRF = data.indexRF*CheChuangXS;
        window.carmethod.chechuang(false, data.indexRF, "RF");
    }
    if (typeof data.indexLB == 'number') {
        data.indexLB = data.indexLB*CheChuangXS;
        window.carmethod.chechuang(false, data.indexLB, "LB");
    }
    if (typeof data.indexRB == 'number') {
        data.indexRB = data.indexRB*CheChuangXS;
        window.carmethod.chechuang(false, data.indexRB, "RB");
    }
    responseCallback();
});

// 天窗-ui 带镜头移动
jsBridge.registerHandler('carmethod_ui.tianchuang', (data, responseCallback) => {
    window.carmethod.tianchuang(data.isOpen)
    responseCallback();
});

// 车锁-ui 带镜头移动
jsBridge.registerHandler('carmethod_ui.chesuo', (data, responseCallback) => {
    window.carmethod.chesuo(data.isLock)
    responseCallback();
});

// 寻车-ui 带镜头移动
jsBridge.registerHandler('carmethod_ui.xunche', (data, responseCallback) => {
    window.carmethod.xunche(data.index)
    responseCallback();
});

// 后备箱-ui 带镜头移动
jsBridge.registerHandler('carmethod_ui.hobeixiang', (data, responseCallback) => {
    window.carmethod.hobeixiang(data.isTrunk)
    responseCallback();
});



//  -----------------------------系统通知--------------------------------------
//充电
jsBridge.registerHandler('carmethod.chondianqiang', (data, responseCallback) => {
    // window.carmethod.chondianqiang(1);
    window.carmethod.chondianqiang(data.index);
    responseCallback();
});

// 车门
jsBridge.registerHandler('carmethod.chemen', (data, responseCallback) => {
    // window.carmethod.chemen("LF",0.5,true);
    // window.carmethod.chemen(data.select,data.index,true);

    if (typeof data.indexLF == 'number') {
        window.carmethod.chemen("LF", data.indexLF, true);
    }
    if (typeof data.indexRF == 'number') {
        window.carmethod.chemen("RF", data.indexRF, true);
    }
    if (typeof data.indexLB == 'number') {
        window.carmethod.chemen("LB", data.indexLB, true);
    }
    if (typeof data.indexRB == 'number') {
        window.carmethod.chemen("RB", data.indexRB, true);
    }
    responseCallback();
});
// 车窗
jsBridge.registerHandler('carmethod.chechuang', (data, responseCallback) => {
    // window.carmethod.chechuang(false,0.5,"LF",true);
    // window.carmethod.chechuang(false,data.index,data.select,true);

    if (typeof data.indexLF == 'number') {
        data.indexLF = data.indexLF*CheChuangXS;
        window.carmethod.chechuang(false, data.indexLF, "LF", true);
    }
    if (typeof data.indexRF == 'number') {
        data.indexRF = data.indexRF*CheChuangXS;
        window.carmethod.chechuang(false, data.indexRF, "RF", true);
    }
    if (typeof data.indexLB == 'number') {
        data.indexLB = data.indexLB*CheChuangXS;
        window.carmethod.chechuang(false, data.indexLB, "LB", true);
    }
    if (typeof data.indexRB == 'number') {
        data.indexRB = data.indexRB*CheChuangXS;
        window.carmethod.chechuang(false, data.indexRB, "RB", true);
    }
    responseCallback();
});
// 天窗
jsBridge.registerHandler('carmethod.tianchuang', (data, responseCallback) => {
    // window.carmethod.tianchuang(true,true,true);
    window.carmethod.tianchuang(data.isSkylight, true, true);
    responseCallback();
});
// 后备箱
jsBridge.registerHandler('carmethod.hobeixiang', (data, responseCallback) => {
    // window.carmethod.hobeixiang(true,true,true);
    window.carmethod.hobeixiang(data.isTrunk, true, true);
    responseCallback();
});
// 引擎盖
jsBridge.registerHandler('carmethod.yinqinggai', (data, responseCallback) => {
    // window.carmethod.yinqinggai(true,true);
    window.carmethod.yinqinggai(data.isEngineHood, true);
    responseCallback();
});
// 充电盖
jsBridge.registerHandler('carmethod.chondiangai', (data, responseCallback) => {
    // window.carmethod.chondiangai(true,true);
    window.carmethod.chondiangai(data.isChargingCover, true);
    responseCallback();
});
// 油箱盖
jsBridge.registerHandler('carmethod.youxianggai', (data, responseCallback) => {
    // window.carmethod.youxianggai(true,true);
    window.carmethod.youxianggai(data.isFuelCap, true);
    responseCallback();
});

// 轮胎异常
jsBridge.registerHandler('carmethod.luntaiyichang', (data, responseCallback) => {
    // window.carmethod.luntaiyichang(true,'LF');
    // window.carmethod.luntaiyichang(data.isTireWarn,data.position);

    if (typeof data.isTireWarnLF == 'boolean') {
        window.carmethod.luntaiyichang(data.isTireWarnLF, "LF");
    }
    if (typeof data.isTireWarnRF == 'boolean') {
        window.carmethod.luntaiyichang(data.isTireWarnRF, "RF");
    }
    if (typeof data.isTireWarnLB == 'boolean') {
        window.carmethod.luntaiyichang(data.isTireWarnLB, "LB");
    }
    if (typeof data.isTireWarnRB == 'boolean') {
        window.carmethod.luntaiyichang(data.isTireWarnRB, "RB");
    }
    responseCallback();
});

// 车窗异常
jsBridge.registerHandler('carmethod.chechuangyichang', (data, responseCallback) => {
    // window.carmethod.chechuangyichang(true,'LF');
    // window.carmethod.chechuangyichang(data.isWindowWarn,data.position);

    if (typeof data.isWindowWarnLF == 'boolean') {
        window.carmethod.chechuangyichang(data.isWindowWarnLF, "LF");
    }
    if (typeof data.isWindowWarnRF == 'boolean') {
        window.carmethod.chechuangyichang(data.isWindowWarnRF, "RF");
    }
    if (typeof data.isWindowWarnLB == 'boolean') {
        window.carmethod.chechuangyichang(data.isWindowWarnLB, "LB");
    }
    if (typeof data.isWindowWarnRB == 'boolean') {
        window.carmethod.chechuangyichang(data.isWindowWarnRB, "RB");
    }
    responseCallback();
});

// 车门异常
jsBridge.registerHandler('carmethod.chemenyichang', (data, responseCallback) => {
    // window.carmethod.chemenyichang(true,'LF');
    // const data = {
    //     isDoorWarnLF:false,
    //     isDoorWarnRF:true,
    //     // isDoorWarnLB:true,
    //     isDoorWarnRB:true,
    // }
    if (typeof data.isDoorWarnLF == 'boolean') {
        window.carmethod.chemenyichang(data.isDoorWarnLF, "LF");
    }
    if (typeof data.isDoorWarnRF == 'boolean') {
        window.carmethod.chemenyichang(data.isDoorWarnRF, "RF");
    }
    if (typeof data.isDoorWarnLB == 'boolean') {
        window.carmethod.chemenyichang(data.isDoorWarnLB, "LB");
    }
    if (typeof data.isDoorWarnRB == 'boolean') {
        window.carmethod.chemenyichang(data.isDoorWarnRB, "RB");
    }
    // window.carmethod.chemenyichang(data.isDoorWarn,data.position);
    responseCallback();
});

// 车锁异常
jsBridge.registerHandler('carmethod.chesuoyichang', (data, responseCallback) => {
    // window.carmethod.chesuoyichang(true,'LF');
    // window.carmethod.chesuoyichang(data.isLock,data.position);

    if (typeof data.isLockLF == 'boolean') {
        window.carmethod.chesuoyichang(data.isLockLF, "LF");
    }
    if (typeof data.isLockRF == 'boolean') {
        window.carmethod.chesuoyichang(data.isLockRF, "RF");
    }
    if (typeof data.isLockLB == 'boolean') {
        window.carmethod.chesuoyichang(data.isLockLB, "LB");
    }
    if (typeof data.isLockRB == 'boolean') {
        window.carmethod.chesuoyichang(data.isLockRB, "RB");
    }
    responseCallback();
});












// 通用接口
jsBridge.registerHandler('command', (data, responseCallback) => {

    // 车窗-ui 带镜头移动
    if (typeof data.carWindowLF_ui == 'number') {
        data.carWindowLF_ui = data.carWindowLF_ui*CheChuangXS;
        window.carmethod.chechuang(false, data.carWindowLF_ui, "LF");
    }
    if (typeof data.carWindowRF_ui == 'number') {
        data.carWindowRF_ui = data.carWindowRF_ui*CheChuangXS;
        window.carmethod.chechuang(false, data.carWindowRF_ui, "RF");
    }
    if (typeof data.carWindowLB_ui == 'number') {
        data.carWindowLB_ui = data.carWindowLB_ui*CheChuangXS;
        window.carmethod.chechuang(false, data.carWindowLB_ui, "LB");
    }
    if (typeof data.carWindowRB_ui == 'number') {
        data.carWindowRB_ui = data.carWindowRB_ui*CheChuangXS;
        window.carmethod.chechuang(false, data.carWindowRB_ui, "RB");
    }

    // 天窗-ui 带镜头移动
    if (typeof data.isOpen_ui == 'boolean') {
        window.carmethod.tianchuang(data.isOpen_ui)
    }

    // 车锁-ui 带镜头移动
    if (typeof data.isLock_ui == 'boolean') {
        window.carmethod.chesuo(data.isLock_ui)
    }

    // 寻车-ui 带镜头移动
    if (typeof data.carFinding_ui == 'number') {
        window.carmethod.xunche(data.carFinding_ui)
    }

    // 后备箱-ui 带镜头移动
    if (typeof data.isTrunk_ui == 'boolean') {
        window.carmethod.hobeixiang(data.isTrunk_ui)
    }


    //  -----------------------------系统通知--------------------------------------
    // 充电
    if (typeof data.charging == 'number') {
        window.carmethod.chondianqiang(data.charging)
    }

    // 车门
    if (typeof data.doorLF == 'number') {
        window.carmethod.chemen("LF", data.doorLF, true);
    }
    if (typeof data.doorRF == 'number') {
        window.carmethod.chemen("RF", data.doorRF, true);
    }
    if (typeof data.doorLB == 'number') {
        window.carmethod.chemen("LB", data.doorLB, true);
    }
    if (typeof data.doorRB == 'number') {
        window.carmethod.chemen("RB", data.doorRB, true);
    }

    // 车窗
    if (typeof data.carWindowLF == 'number') {
        data.carWindowLF = data.carWindowLF*CheChuangXS;
        window.carmethod.chechuang(false, data.carWindowLF, "LF", true);
    }
    if (typeof data.carWindowRF == 'number') {
        data.carWindowRF = data.carWindowRF*CheChuangXS;
        window.carmethod.chechuang(false, data.carWindowRF, "RF", true);
    }
    if (typeof data.carWindowLB == 'number') {
        data.carWindowLB = data.carWindowLB*CheChuangXS;
        window.carmethod.chechuang(false, data.carWindowLB, "LB", true);
    }
    if (typeof data.carWindowRB == 'number') {
        data.carWindowRB = data.carWindowRB*CheChuangXS;
        window.carmethod.chechuang(false, data.carWindowRB, "RB", true);
    }

    // 天窗
    if (typeof data.isSkylight == 'boolean') {
        window.carmethod.tianchuang(data.isSkylight, true, true);
    }

    // 后备箱
    if (typeof data.isTrunk == 'boolean') {
        window.carmethod.hobeixiang(data.isTrunk, true, true);
    }

    // 引擎盖
    if (typeof data.isEngineHood == 'boolean') {
        window.carmethod.yinqinggai(data.isEngineHood, true);
    }
    
    // 充电盖
    if (typeof data.isChargingCover == 'boolean') {
        window.carmethod.chondiangai(data.isChargingCover, true);
    }
    
    // 油箱盖
    if (typeof data.isFuelCap == 'boolean') {
        window.carmethod.youxianggai(data.isFuelCap, true);
    }

    // 轮胎异常
    if (typeof data.isTireWarnLF == 'boolean') {
        window.carmethod.luntaiyichang(data.isTireWarnLF, "LF");
    }
    if (typeof data.isTireWarnRF == 'boolean') {
        window.carmethod.luntaiyichang(data.isTireWarnRF, "RF");
    }
    if (typeof data.isTireWarnLB == 'boolean') {
        window.carmethod.luntaiyichang(data.isTireWarnLB, "LB");
    }
    if (typeof data.isTireWarnRB == 'boolean') {
        window.carmethod.luntaiyichang(data.isTireWarnRB, "RB");
    }

    // 车窗异常
    if (typeof data.isWindowWarnLF == 'boolean') {
        window.carmethod.chechuangyichang(data.isWindowWarnLF, "LF");
    }
    if (typeof data.isWindowWarnRF == 'boolean') {
        window.carmethod.chechuangyichang(data.isWindowWarnRF, "RF");
    }
    if (typeof data.isWindowWarnLB == 'boolean') {
        window.carmethod.chechuangyichang(data.isWindowWarnLB, "LB");
    }
    if (typeof data.isWindowWarnRB == 'boolean') {
        window.carmethod.chechuangyichang(data.isWindowWarnRB, "RB");
    }

    // 车门异常
    if (typeof data.isDoorWarnLF == 'boolean') {
        window.carmethod.chemenyichang(data.isDoorWarnLF, "LF");
    }
    if (typeof data.isDoorWarnRF == 'boolean') {
        window.carmethod.chemenyichang(data.isDoorWarnRF, "RF");
    }
    if (typeof data.isDoorWarnLB == 'boolean') {
        window.carmethod.chemenyichang(data.isDoorWarnLB, "LB");
    }
    if (typeof data.isDoorWarnRB == 'boolean') {
        window.carmethod.chemenyichang(data.isDoorWarnRB, "RB");
    }

    // 车锁异常
    if (typeof data.isLockLF == 'boolean') {
        window.carmethod.chesuoyichang(data.isLockLF, "LF");
    }
    if (typeof data.isLockRF == 'boolean') {
        window.carmethod.chesuoyichang(data.isLockRF, "RF");
    }
    if (typeof data.isLockLB == 'boolean') {
        window.carmethod.chesuoyichang(data.isLockLB, "LB");
    }
    if (typeof data.isLockRB == 'boolean') {
        window.carmethod.chesuoyichang(data.isLockRB, "RB");
    }

    // 是否停止渲染
    if(typeof data.isStopDrawing == 'boolean'){
        window.romance.StopRendering(data.isStopDrawing);
    }
    responseCallback();
});





// 初始化场景回调
window.CunFan.SceneLoading = (data,xx) => {
    if(data==false){
        window.CunFan.CuoWu++;
        window.CunFan.CuoWuSZ.push(xx);
    }
    console.log('CuoWuSZ',window.CunFan.CuoWuSZ);
    if(window.CunFan.CuoWu!=0){
        console.log('场景加载','fail');
        const xx = 'fail';
        jsBridge.callHandler('initialize.callScene', {
            init: xx,
            information:window.CunFan.CuoWuSZ
        }, function (result) {
            console.log('Call initialize.callScene，Return Results：' + result);
        });
    }else{
        // 无错误
        console.log('场景加载','success');
        const xx =  'success';
        jsBridge.callHandler('initialize.callScene', {
            init: xx,
            information:window.CunFan.CuoWuSZ
        }, function (result) {
            console.log('Call initialize.callScene，Return Results：' + result);
        });
    }
    
}
// 场景跟车 全部加载完成 初始化回调
window.CunFan.chushi = () => {
//     pc.app.scene.root.children[8].script.lynkcoEightGongNengController.TestFF.enabled = true;
// pc.app.scene.root.children[8].script.lynkcoEightGongNengController.TestFF.script.testExteriorId.enabled = true;
    // 如果加载成功
    window.IsLoading = true;
    jsBridge.callHandler('initialize.callback', {
        init: 'success'
    }, function (result) {
        console.log('Call initialize.callback，Return Results：' + result);

    });
}
// 单个模型加载失败
window.CunFan.WrongResource = (asset,err) => {
    let assetURL = '默认信息';
    if(asset == '跳过url'){
        assetURL = ''
    }else{
        assetURL = asset.getFileUrl()
    }
    const data = {
        description:'资源加载失败',
        information:err,
        url:assetURL
    }
    window.CunFan.CuoWu++;
    window.CunFan.CuoWuSZ.push(data);
    console.log(assetURL)
    console.log(err)
    jsBridge.callHandler('initialize.WrongResource', {
        init: 'success',
        information:err,
        url:assetURL
    }, function (result) {
        console.log('Call initialize.WrongResource Results：' + result);
    });
}

// 是否加载成功
window.IsLoading = false;
// 加载失败
window.CunFan.IsLoading = (err,XinXi) => {
    // console.log(111);
    // if(window.IsLoading) return;
    const data = {
        description:XinXi?XinXi:'加载失败',
        err
    }
    window.CunFan.CuoWu++;
    window.CunFan.CuoWuSZ.push(data);
    if(data.description=='场景url文件未找到'){
        // 提前结束加载资源场景
        window.CunFan.SceneLoading(true);
    }
    // fail = 'fail';
    jsBridge.callHandler('initialize.fail', {
        init: 'fail',
        information: err
    }, function (result) {
        console.log('Call initialize.fail，Return Results：' + result);
    });
    // 只调用一次
    window.IsLoading = true;
}
// 加载10还没加载成功调用
// setTimeout(() => {
//     // console.log('超过十秒加载成功')
//     if (!window.IsLoading) {
//         // 这个如果失败调用过了也将不会调用
//         // 如果十秒没有加载成功，默认失败
//         console.log('超过十秒加载是失败')
//         window.CunFan.IsLoading('Load timeout');
//     }
// }, 10000)


// 是否停止渲染
// window.romance.StopRendering(true);
jsBridge.registerHandler('carmethod.rendering', (data, responseCallback) => {
    // window.carmethod.chesuoyichang(true,'LF');
    // window.carmethod.chesuoyichang(data.isLock,data.position);
    if(typeof data.isStopRendering == 'boolean'){
        window.romance.StopRendering(data.isStopDrawing);
    }
    responseCallback();
});


// 加载车辆
jsBridge.registerHandler('carmethod.car', (data, responseCallback) => {
    // window.carmethod.chesuoyichang(true,'LF');
    // window.carmethod.chesuoyichang(data.isLock,data.position);
    if(typeof data.key == 'string'){
        switch (data.key) {
            case 'scene':
                car.CAR_MODEL_INDEX = 1;
                break;
            case 'lynkco08':
                // car.CAR_MODEL_INDEX = 0;
                // window.carmethod.Carpaint('gray')
                const urlParams = new URLSearchParams(window.location.search);
                // "112":"暮光紫", "111":"液态灰","036":"白色","039": "黑色", "109":"银色","182": "绿色"
                switch (urlParams.get('car_external_id')) {
                    // 紫色车漆
                    case 'purple':
                        car.CAR_MODEL_INDEX = 2;
                        break;
                    case '112':
                        car.CAR_MODEL_INDEX = 2;
                        break;
                    // 无任何匹配时
                    default:
                        car.CAR_MODEL_INDEX = 0;
                        break;
                }
                break;
            default:
                break;
        }
    }
    
    responseCallback();
});


// --------------------------------------------------------注意事项---------------------------------------------------

// 需要在加载中三个错误地方调用
//  __start__.js 中  186  209  215
// window.CunFan.IsLoading(err);

// 需要在 __start__.js 中的 183 行加入，用来处理资源错误
// // app.assets.on("add", function (asset) {
// //     console.log("New asset added: " + asset.name);
// // });
// // app.assets.on("load", function (asset) {
// //     // if(asset.getFileUrl() == null) return;
// //     // console.log(asset);
// //     // console.log(asset.getFileUrl());
// //     // if(typeof window.CunFan.WrongResource == 'function'){
// //     //     window.CunFan.WrongResource(asset)
// //     // }
// // });
// app.assets.on("error", function (err, asset) {
//     // console.log(err);
//     if(typeof window.CunFan.WrongResource == 'function'){
//         window.CunFan.WrongResource(asset,err)
//     }
// });


window.CunFan.Error = (err,name,data) => {
    // if(window.IsLoading) return;
    const dataZ = {
        description:'api调用出现问题',
        name: name,
        data: data,
        information: err,
    }
    window.CunFan.CuoWu++;
    window.CunFan.CuoWuSZ.push(dataZ);
    // fail = 'fail';
    jsBridge.callHandler('GeneralError', {
        init: 'fail',
        name: name,
        data: data,
        information: err,
    }, function (result) {
        console.log('Call GeneralError，Return Results：' + result);
    });
}


// 切换车辆车漆
jsBridge.registerHandler('carmethod.SwitchingPaint', (data, responseCallback) => {
    // window.carmethod.chesuoyichang(true,'LF');
    // window.carmethod.chesuoyichang(data.isLock,data.position);
    if(typeof data.key == 'string'){
        window.carmethod.Carpaint(data.key);
    }
    
    responseCallback();
});
// v1.0版本