function patchResolution() {
    var rate = 1;
    EVENT_RESIZE = 'resizecanvas';
    function resizeCanvas(width, height) {
        this._width = width;
        this._height = height;
        var ratio = Math.min(this._maxPixelRatio, pc.platform.browser ? window.devicePixelRatio : 1);
        ratio *= rate;
        width = Math.floor(width * ratio);
        height = Math.floor(height * ratio);

        if (this.canvas.width !== width || this.canvas.height !== height) {
            this.canvas.width = width;
            this.canvas.height = height;
            this.fire(EVENT_RESIZE, width, height);
        }
    };

    Object.defineProperty(pc.GraphicsDevice.prototype, 'resolutionRate', {
        get: function () {
            return rate;
        },
        set: function (v) {
            if (typeof v !== 'number')
                v = 1;
            rate = v;
        }
    });

    if (typeof pc.GraphicsDevice.prototype._origin_resizeCanvas !== 'function') {
        pc.GraphicsDevice.prototype._origin_resizeCanvas = pc.GraphicsDevice.prototype.resizeCanvas;

        pc.GraphicsDevice.prototype.resizeCanvas = resizeCanvas;
    }
}

patchResolution();

pc.screenShoot = function screenShoot(resolutionRate, waitBefore, watAfter) {
    if (typeof waitBefore !== 'number')
        waitBefore = 1;
    if (typeof watAfter !== 'number')
        watAfter = 1;
    var osr = pc.app.graphicsDevice.resolutionRate;
    pc.app.graphicsDevice.resolutionRate = resolutionRate;
    pc.app.renderNextFrame = true;
    pc.app.renderNextFrame = true;
    pc.app.once('postrender', function () {
        pc.app.graphicsDevice.canvas.toBlob(function (blob) {
            pc.app.graphicsDevice.resolutionRate = osr;
            pc.app.renderNextFrame = true;
            var url = URL.createObjectURL(blob);
            var a = document.createElement('a');
            a.href = url;
            a.download = 'screenshoot.png';
            a.click();
        }, 'image/png', 1);
    });
};

pc.screenShootHigh = function screenShootHigh(targetResolution) {
    if (targetResolution >= 8192) targetResolution = 8192;
    else if (targetResolution >= 4096) targetResolution = 4096;
    else if (targetResolution >= 2048) targetResolution = 2048;
    var l = Math.max(pc.app.graphicsDevice.width, pc.app.graphicsDevice.height);
    var _d = 1.0 / l;
    var rate = Math.floor(targetResolution * _d);
    rate = Math.max(1, rate);
    pc.screenShoot(rate);
};

pc.screenShoot_P = function screenShoot2(upsample, subX, subY) {

    var nearestPOT = pc.math.nextPowerOfTwo;

    if (typeof upsample !== 'number')
        upsample = 1;
    else if (!Number.isInteger(upsample))
        upsample = floor(upsample);

    if (typeof subX !== 'number')
        subX = 0;

    if (typeof subY !== 'number')
        subY = 0;

    var num = 1 << upsample;

    var scale = num;

    // var width = pc.app.graphicsDevice.width;
    // var height = pc.app.graphicsDevice.height;

    // var potWidth = nearestPOT(width);
    // var potHeight = nearestPOT(height);

    // var viewWidth = potWidth >> upsample;
    // var viewHeight = potHeight >> upsample;

    // var scaleWidth = width / viewWidth;
    // var scaleHeight = height / viewHeight;

    var offsets = [];

    for (var x = 0; x < num; ++x)
        for (var y = 0; y < num; ++y) {
            offsets.push({
                x: x,
                y: y
            });
        }

    function _origin_cullComposition() {
        return pc.app.renderer.constructor.prototype.cullComposition;
    }

    function _origin_evaluateProjectionMatrix() {
        return pc.Camera.prototype._evaluateProjectionMatrix;
    }

    var arg_offset_x = -(subX * 2);
    var arg_offset_y = subY * 2;
    var arg_base_offset_x = (num - 1);
    var arg_base_offset_y = -(num - 1);
    function _new_evaluateProjectionMatrix() {
        this._projMatDirty = true;
        _origin_evaluateProjectionMatrix().call(this);
        this.tmps || (this.tmps = [new pc.Vec3, new pc.Quat, new pc.Vec3, new pc.Mat4]);
        var T = this.tmps[0],
            R = this.tmps[1],
            S = this.tmps[2],
            tras = this.tmps[3];
        T.set(arg_base_offset_x + arg_offset_x, arg_base_offset_y + arg_offset_y, 0);
        R.copy(pc.Quat.IDENTITY);
        S.set(scale, scale, 1);
        tras.setTRS(T, R, S);
        tras.mul(this._projMat);
        this._projMat.copy(tras);
    }

    function _hack() {
        for (var camC of pc.app.systems.camera.cameras) {
            camC.camera._evaluateProjectionMatrix = _new_evaluateProjectionMatrix;
            camC.camera.frustumCulling = false;
        }
    }

    function _reset() {
        for (var camC of pc.app.systems.camera.cameras) {
            camC.camera._evaluateProjectionMatrix = _origin_evaluateProjectionMatrix();
            camC.camera._projMatDirty = true;
        }
    }

    pc.app.renderer.cullComposition = function (comp) {
        _reset();
        _origin_cullComposition().call(this, comp);
        _hack();
    };

    return new Promise(function (resolve, reject) {
        _hack();
        pc.app.renderNextFrame = true;
        pc.app.once('postrender', function () {
            pc.app.graphicsDevice.canvas.toBlob(function (blob) {
                _reset();
                pc.app.renderer.cullComposition = _origin_evaluateProjectionMatrix();
                pc.app.renderNextFrame = true;
                resolve(blob);
            }, 'image/png', 1);
        });
    });

};

pc.saveBlob = function (blob, name) {
    var url = URL.createObjectURL(blob);
    var a = document.createElement('a');
    a.href = url;
    a.download = name;
    a.click();
};

pc.screenShoot2 = function (upsample, subX, subY) {
    if (typeof upsample !== 'number')
        upsample = 1;
    else if (!Number.isInteger(upsample))
        upsample = floor(upsample);

    if (typeof subX !== 'number')
        subX = 0;

    if (typeof subY !== 'number')
        subY = 0;

    var num = 1 << upsample;

    pc.screenShoot_P(upsample, subX, subY).then(function (blob) {
        pc.saveBlob(blob, `s${num}-${subX}-${subY}.png`);
    });
};

pc.screenShoot_M = function (upsample) {
    if (typeof upsample !== 'number')
        upsample = 1;
    else if (!Number.isInteger(upsample))
        upsample = floor(upsample);

    var num = 1 << upsample;

    var parts = [];

    for (var x = 0; x < num; ++x)
        for (var y = 0; y < num; ++y) {
            parts.push({
                subX: x,
                subY: y
            });
        }

    function saveBlob(blob, name) {
        var url = URL.createObjectURL(blob);
        var a = document.createElement('a');
        a.href = url;
        a.download = name;
        a.click();
        return url;
    };

    var blobs = [];
    var lastUrl = null;
    function shoot() {
        if (typeof lastUrl === 'string')
            URL.revokeObjectURL(lastUrl);
        if (parts.length > 0) {
            var p = parts[0];
            parts.shift();
            var subX = p.subX;
            var subY = p.subY;
            pc.screenShoot_P(upsample, subX, subY).then(function (blob) {
                lastUrl = saveBlob(blob, `s${num}-${subX}-${subY}.png`);
                // blobs.push({
                //     name: `s${num}-${subX}-${subY}.png`,
                //     blob: blob
                // });
                shoot();
            });
        } else {
            // if (blobs.length > 0) {
            //     for (var b of blobs) {
            //         saveBlob(b.blob, b.name);
            //     }
            // }
        }
    }

    shoot();
};