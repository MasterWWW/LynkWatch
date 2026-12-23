window.car = window.car || {};

car.bindKey = function (key, changeCallback) {
    var desc = Object.getOwnPropertyDescriptor(car, key);

    var vkey = '_' + key;
    var cKey = key + 'ChangeCallbacks';

    if (desc && !desc.configurable) {
        if (car[cKey] && typeof car[cKey].add === 'function')
            car[cKey].add(changeCallback);
        return;
    }

    car[cKey] = new (function () {
        this._list = new Set();
        this.add = function (func) {
            if (typeof func !== 'function' || this._list.has(func)) return;

            this._list.add(func);
        };
        this.remove = function (func) {
            this._list.delete(func);
        };
        this.emit = function (newValue) {
            this._list.forEach(function (func) {
                if (typeof func !== 'function') return;

                func(newValue);
            }, this);
        };
    })();
    car[vkey] = car[key];
    Object.defineProperty(car, key, {
        configurable: false,
        get: function () {
            return this[vkey];
        },
        set: function (v) {
            if (this[vkey] === v) return;
            var ov = this[vkey];
            this[vkey] = v;
            this[cKey].emit(v, ov);
        }
    });

    car[cKey].add(changeCallback);
};
car.removeBindKey = function (key, changeCallback) {
    var cKey = key + 'ChangeCallbacks';
    if (car[cKey])
        car[cKey].remove(changeCallback);
};

car.UIMODE = 0;
car.CAR_IsShow = 0;
car.CAR_ShowCarToPaint = 0;
car.STATEMODEL = 1;//1.首页,2 运动.3空间
car.SPACEMODEL = 0;//1 氛围灯,2 超大空间

car.__CAMERA_STATE = 1; // 14: 静态图视角；5: 普通视角 1: 进入;
Object.defineProperty(car, 'CAMERA_STATE', {
    get: function () {
        return car.__CAMERA_STATE;
    },
    set: function (v) {
        car.__CAMERA_STATE = v;
    }
});

car.ENTER_MAGAZINE = false;

car.SPACECOLORID = 0;
car.CAR_SEAT = -1;

car.CAR_EXTERIOR_ID = 4;
car.CAR_INTERIOR_ID = 4;
car.CAMERA_POS = 0;
car.POINTMODEL = 0;

car.__MAGAZINE_VIEW_READY = false;
Object.defineProperty(car, 'MAGAZINE_VIEW_READY', {
    get: function () {
        return car.__READY;
    },
    set: function (v) {
        car.__READY = v;
    }
});

car.__CAR_RUN_STATE = false;
Object.defineProperty(car, 'CAR_RUN_STATE', {
    get: function () {
        return car.__CAR_RUN_STATE;
    },
    set: function (v) {
        car.__CAR_RUN_STATE = v;
        if (v)
            car.__CAR_RUN_SCENE = true;
    }
});

car.__CAR_RUN_SCENE = false;
Object.defineProperty(car, 'CAR_RUN_SCENE', {
    get: function () {
        return car.__CAR_RUN_SCENE;
    },
    set: function (v) {
        car.__CAR_RUN_SCENE = v;
        if (!v)
            car.__CAR_RUN_STATE = 0;
    }
});

car.CAR_RUN_SPEED_NOMAL = 0;
car.CAR_RUN_SPEED = 0;
car.CAR_RUN_TIME = 0;
car.CAR_RUN_DISTANCE = 0;
car.CAR_RUN_SPEED_KMPH = 0;

car.RUNMODEL = 0;
car.RUNSHOW = true;

car.WEIGHTID = 0;
car.HEIGHTID = 0;

car.SCENEID = 0;

car.SELLPOINTMODEL = 0;

car.__IS_INTERIOR = false;//切换内饰外饰
Object.defineProperty(car, 'IS_INTERIOR', {
    get: function () {
        return car.__IS_INTERIOR;
    },
    set: function (v) {
        v = !!v;
        car.__IS_INTERIOR = v;
    }
});

// car.CAR_ASSETS_LOADING=0;
car._CAR_MODEL_INDEX = -1;

Object.defineProperty(car, 'CAR_MODEL_INDEX', {
    get: function () {
        return car._CAR_MODEL_INDEX;
    },
    set: function (v) {
        car._CAR_MODEL_INDEX = v;
    }
});


// car.ISPORTRAIT = false;

car.PORTRAIT_OFFSET = car.ISPORTRAIT ? 1 : 0;

car.ISSELLPOINTPLAYING = false;

car.CAR_ISCLOSEDOORING = false;

car.CAMERA_SELF_ROTATE = false;

car.MASKEDENDINESELLPOINT = false;

car.MASKEDIMAGESELLPOINT = false;

car.CLEAR_SHADER = true;

car.ISPLAYING = false;

Object.defineProperty(car, 'BANXINGJSON', {
    get: function () {
        if (this._v_BANXINGJSON) return this._v_BANXINGJSON;
        if (AssetPreloadSetting && AssetPreloadManager.options && AssetPreloadManager.options.banxing instanceof Array)
            return AssetPreloadManager.options.banxing;
        return null;
    },
    set: function (v) {
        this._v_BANXINGJSON = v;
    }
});
Object.defineProperty(car, 'WAIGUANJSON', {
    get: function () {
        if (this._v_WAIGUANJSON) return this._v_WAIGUANJSON;
        if (AssetPreloadSetting && AssetPreloadManager.options && AssetPreloadManager.options.moxingwaiguan instanceof Array)
            return AssetPreloadManager.options.moxingwaiguan;
        return null;
    },
    set: function (v) {
        this._v_WAIGUANJSON = v;
    }
});
Object.defineProperty(car, 'VEHICLE_TABLE', {
    get: function () {
        if (this._v_VEHICLE_TABLE) return this._v_VEHICLE_TABLE;
        if (AssetPreloadSetting && AssetPreloadManager.options && AssetPreloadManager.options.vehicle_table)
            return AssetPreloadManager.options.vehicle_table;
        return null;
    },
    set: function (v) {
        this._v_VEHICLE_TABLE = v;
    }
});

car.CAR_MODEL_CONFIG_TIRE = "gr01";

car.remoteScenePackages = {
    // scene: 'https://s3-eu-west-1.amazonaws.com/apps.playcanvas.com/87c1e761'
};

car.setRemoteScenePackage = function (baseUrl) {
    car.remoteScenePackages = {
        scene: `${baseUrl}`
    };
};
