var patchEnvAtlas = {
    inject: function (useUranus) {
        var EnvLighting = pc.EnvLighting;
        if (!EnvLighting) return;
        var origin = EnvLighting._origin = {};
        if (typeof EnvLighting.generateSkyboxCubemap === 'function') {
            origin.generateSkyboxCubemap = EnvLighting.generateSkyboxCubemap;
            EnvLighting.generateSkyboxCubemap = function (source, size) {
                if (!source) return;
                if (!source._envAtlas_SkyboxCubemap) {
                    source._envAtlas_SkyboxCubemap = {};
                    source._clear_envAtlas = function () {
                        if (this._envAtlas_SkyboxCubemap) {
                            for (var k in this._envAtlas_SkyboxCubemap) {
                                var _t = this._envAtlas_SkyboxCubemap[k];
                                if (_t && typeof _t.destroy === 'function')
                                    _t.destroy();
                                this._envAtlas_SkyboxCubemap[k] = null;
                            }
                        }
                        this._envAtlas_SkyboxCubemap = null;
                    };
                    source.destroy = function () {
                        if (this.device) {
                            this._clear_envAtlas();
                            this.constructor.prototype.destroy.call(this);
                        }
                    };
                    source._recreate_envAtlas = function () {
                        if (this._envAtlas_SkyboxCubemap) {
                            for (var k in this._envAtlas_SkyboxCubemap) {
                                var _t = this._envAtlas_SkyboxCubemap[k];
                                if (_t) {
                                    // origin.generateSkyboxCubemap(this, _t._arg_size);
                                    pc.reprojectTexture(this, this._envAtlas_SkyboxCubemap, {
                                        numSamples: 1024
                                    });
                                }
                            }
                        }
                    };
                }
                size = size || 0;
                var key = `${size}`;
                if (source._envAtlas_SkyboxCubemap[key] && source._envAtlas_SkyboxCubemap[key].device)
                    return source._envAtlas_SkyboxCubemap[key];
                source._envAtlas_SkyboxCubemap[key] = origin.generateSkyboxCubemap(source, size);
                source._envAtlas_SkyboxCubemap[key]._arg_size = size;
                return source._envAtlas_SkyboxCubemap[key];
            }
        }
        if (typeof EnvLighting.generateLightingSource === 'function') {
            origin.generateLightingSource = EnvLighting.generateLightingSource;
            EnvLighting.generateLightingSource = function (source, options) {
                if (!source) return;
                if (!options)
                    options = {};
                var key = `s_${options.size || 0}`;
                if (!source._envAtlas_LightingSource) {
                    source._envAtlas_LightingSource = {};
                    source._clear_envAtlas = function () {
                        for (var _k in this._envAtlas_LightingSource) {
                            var _t = this._envAtlas_LightingSource[_k];
                            if (_t && _t.destroy === 'function') {
                                _t.destroy();
                            }
                        }
                        this._envAtlas_LightingSource = null;
                    };
                    source.destroy = function () {
                        if (this.device) {
                            this._clear_envAtlas();
                            this.constructor.prototype.destroy.call(this);
                        }
                    };
                    source._recreate_envAtlas = function () {
                        for (var _k in this._envAtlas_LightingSource) {
                            var _t = this._envAtlas_LightingSource[_k];
                            if (_t && _t.destroy === 'function') {
                                _t.destroy();
                            }
                            origin.generateLightingSource(this, _t._arg_options);
                        }
                    };
                }
                if (source._envAtlas_LightingSource[key] && source._envAtlas_LightingSource[key].device)
                    return source._envAtlas_LightingSource[key];
                source._envAtlas_LightingSource[key] = origin.generateLightingSource(source, options);
                options.target = source._envAtlas_LightingSource[key];
                source._envAtlas_LightingSource[key]._arg_options = Object.assign({}, options);
                return source._envAtlas_LightingSource[key];
            }
        }
        if (!useUranus && typeof EnvLighting.generateAtlas === 'function') {
            origin.generateAtlas = EnvLighting.generateAtlas;
            EnvLighting.generateAtlas = function (source, options) {
                if (!source) return;
                if (!source._envAtlas_Atlas) {
                    source._envAtlas_Atlas = {};
                    source._clear_envAtlas = function () {
                        if (this._envAtlas_Atlas) {
                            for (var k in this._envAtlas_Atlas) {
                                var _t = this._envAtlas_Atlas[k];
                                if (_t && typeof _t.destroy === 'function')
                                    _t.destroy();
                                _t._arg_options = null;
                            }
                        }
                        this._envAtlas_Atlas = null;
                    };
                    source.destroy = function () {
                        if (this.device) {
                            this._clear_envAtlas();
                            this.constructor.prototype.destroy.call(this);
                        }
                    };
                    source._recreate_envAtlas = function () {
                        if (this._envAtlas_Atlas) {
                            for (var k in this._envAtlas_Atlas) {
                                var _t = this._envAtlas_Atlas[k];
                                if (_t) {
                                    origin.generateAtlas(this, _t._arg_options);
                                }
                            }
                        }
                    };
                }
                var key = '';
                if (options) {
                    key = `${options.numSamples || 0};${options.distribution || 0}`;
                }
                if (source._envAtlas_Atlas[key] && source._envAtlas_Atlas[key].device) {
                    // options.target = source._envAtlas_Atlas[key];
                    return source._envAtlas_Atlas[key];
                }
                source._envAtlas_Atlas[key] = origin.generateAtlas(source, options);
                options.target = source._envAtlas_Atlas[key];
                source._envAtlas_Atlas[key]._arg_options = Object.assign({}, options);
                return source._envAtlas_Atlas[key];
            }
        }
        if (typeof EnvLighting.generatePrefilteredAtlas === 'function') {
            origin.generatePrefilteredAtlas = EnvLighting.generatePrefilteredAtlas;
            EnvLighting.generatePrefilteredAtlas = function (source, options) {
                if (!source && source.length <= 0) return;
                var _src = source[0];
                if (!_src._envAtlas_PrefilteredAtlas) {
                    _src._envAtlas_PrefilteredAtlas = {};
                    _src._clear_envAtlas = function () {
                        if (this._envAtlas_PrefilteredAtlas) {
                            for (var k in this._envAtlas_PrefilteredAtlas) {
                                var _t = this._envAtlas_PrefilteredAtlas[k];
                                if (_t && typeof _t.destroy === 'function')
                                    _t.destroy();
                                _t._arg_options = null;
                            }
                            if (this._arg_source)
                                this._arg_source.length = 0;
                            this._arg_source = null;
                        }
                        this._envAtlas_PrefilteredAtlas = null;
                    };
                    _src.destroy = function () {
                        if (this.device) {
                            this._clear_envAtlas();
                            this.constructor.prototype.destroy.call(this);
                        }
                    };
                    _src._recreate_envAtlas = function () {
                        if (this._envAtlas_PrefilteredAtlas) {
                            for (var k in this._envAtlas_PrefilteredAtlas) {
                                var _t = this._envAtlas_PrefilteredAtlas[k];
                                if (_t) {
                                    origin.generatePrefilteredAtlas(this._arg_source, _t._arg_options);
                                }
                            }
                        }
                    };
                }
                var key = '';
                if (options) {
                    key = `${options.legacyAmbient || false};${options.numSamples || 0}`;
                }
                if (_src._envAtlas_PrefilteredAtlas[key] && _src._envAtlas_PrefilteredAtlas[key].device) {
                    // options.target = _src._envAtlas_PrefilteredAtlas[key];
                    return _src._envAtlas_PrefilteredAtlas[key];
                }
                _src._envAtlas_PrefilteredAtlas[key] = origin.generatePrefilteredAtlas(source, options);
                options.target = _src._envAtlas_PrefilteredAtlas[key];
                _src._envAtlas_PrefilteredAtlas[key]._arg_options = Object.assign({}, options);
                _src._arg_source = _src._arg_source || source.slice();
                return _src._envAtlas_PrefilteredAtlas[key];
            }
        }

        if (typeof pc.WebglGraphicsDevice === 'function') {
            var origin_restoreContext = pc.WebglGraphicsDevice.prototype.restoreContext;
            if (typeof origin_restoreContext === 'function') {
                pc.WebglGraphicsDevice.prototype.restoreContext = function restoreContext() {
                    var ret = origin_restoreContext.apply(this, arguments);
                    if (this.textures)
                        for (var t of this.textures) {
                            if (typeof t._clear_envAtlas === 'function') {
                                t._recreate_envAtlas();
                            }
                        }
                    return ret;
                };
            }
        }

    }
};
patchEnvAtlas.inject(window.useUranus);