(function () {
    var origin_TextureHandler_open = pc.TextureHandler.prototype.open;
    var origin_ImgParser_open = null;
    /**
     * pc.PIXELFORMAT_R8_G8_B8 : RGB, jpg, jpeg
     * pc.PIXELFORMAT_R8_G8_B8_A8 : RGBA, png
     * pc.PIXELFORMAT_L8（Grayscale）
     * pc.PIXELFORMAT_L8_A8（GrayscaleAlpha、Bilevel）
     */
    var glFormat = null;
    pc.TextureHandler.prototype.open = function (url, data, asset) {

        if (!origin_ImgParser_open && this.imgParser) {
            origin_ImgParser_open = this.imgParser.open;
            this.imgParser.open = function (url, data, device) {
                var texture = origin_ImgParser_open.call(this, url, data, device);
                if (glFormat != null)
                    texture._format = glFormat;
                return texture;
            };
        }

        glFormat = null;
        if (asset && asset.tags) {
            if (asset.tags.has('Grayscale')) {
                glFormat = pc.PIXELFORMAT_L8;
            } else if (asset.tags.has('GrayscaleAlpha')) {
                glFormat = pc.PIXELFORMAT_L8_A8;
            } if (asset.tags.has('Bilevel')) {
                glFormat = pc.PIXELFORMAT_L8_A8;
            }
        }
        return origin_TextureHandler_open.call(this, url, data, asset);
    };
})();