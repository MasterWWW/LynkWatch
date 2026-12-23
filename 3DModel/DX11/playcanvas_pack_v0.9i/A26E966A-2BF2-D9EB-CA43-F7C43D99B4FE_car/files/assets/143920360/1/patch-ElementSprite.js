var PatchElementSprite = {
    injection: function(){
        var origin_ImageElement_onSpriteAssetLoad = pc.ImageElement.prototype._onSpriteAssetLoad;
        pc.ImageElement.prototype._onSpriteAssetLoad = function(asset){
            var spriteAsset = this.spriteAsset;
            origin_ImageElement_onSpriteAssetLoad.call(this, asset);
            if(asset){
                this.spriteAsset = spriteAsset;
            }
        };
    }
};
PatchElementSprite.injection();