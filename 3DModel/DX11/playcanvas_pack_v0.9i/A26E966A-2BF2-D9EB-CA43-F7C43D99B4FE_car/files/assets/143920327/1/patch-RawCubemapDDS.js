var patchRawCubemapDDS = {
    inject: function () {
        var origin_TextureHandler_getParser = pc.TextureHandler.prototype._getParser;
        var origin_AssetRegistry_load = pc.AssetRegistry.prototype.load;

        var replace_TextureHandler_getParser = function getParser(url) {
            return origin_TextureHandler_getParser.call(this, url.replace(/\.[bB][iI][nN]/, '.dds'));
        };

        pc.TextureHandler.prototype._getParser = replace_TextureHandler_getParser;
        pc.AssetRegistry.prototype.load = function load(asset) {
            if (asset.type === 'binary' && asset.tags.has('asset:cubemap')) {
                var isRGBM = !!asset.tags.has('asset:rgbm');
                asset.type = 'cubemap';
                asset._data = { rgbm: isRGBM, minFilter: 5, magFilter: 1, anisotropy: 1, textures: [0, 0, 0, 0, 0, 0] };
            }
            return origin_AssetRegistry_load.apply(this, arguments);
        };
    }
};
patchRawCubemapDDS.inject();