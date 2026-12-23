var AssetReferenceExtension = {
    inject: function(){
        var old = {
            // _onLoad: pc.AssetReference.prototype._onLoad,
            // _onAdd: pc.AssetReference.prototype._onAdd,
            // _onRemove: pc.AssetReference.prototype._onRemove,
            MaterialHandler_assignTexture: pc.MaterialHandler.prototype._assignTexture,
            MaterialHandler_onTextureLoad: pc.MaterialHandler.prototype._onTextureLoad,
            MaterialHandler_onTextureRemove: pc.MaterialHandler.prototype._onTextureRemove,
            GraphicDevice_uploadTexture: pc.GraphicsDevice.prototype.uploadTexture
        };
        
//         pc.AssetReference.prototype._onLoad = function () {
//             if(!this.parent || !this.parent.loaded) return;
//             old._onLoad.apply(this, arguments);
//         };

//         pc.AssetReference.prototype._onAdd = function (asset) {
//             if(!this.parent || !this.parent.loaded) return;
//             old._onAdd.apply(this, arguments);
//         };

//         pc.AssetReference.prototype._onRemove = function (asset) {
//             if(!this.parent || !this.parent.loaded) return;
//             old._onRemove.apply(this, arguments);
//         };

        pc.MaterialHandler.prototype._assignTexture = function(parameterName, materialAsset, texture){
            var data = materialAsset.data[parameterName];
            old.MaterialHandler_assignTexture.apply(this, arguments);
            materialAsset.data[parameterName] = data;
        };
        
        pc.MaterialHandler.prototype._onTextureLoad = function(parameterName, materialAsset){
            if(!materialAsset || !materialAsset.resource) return;
            old.MaterialHandler_onTextureLoad.apply(this, arguments);
        };
        
        pc.MaterialHandler.prototype._onTextureRemove = function(parameterName, materialAsset){
            if(!materialAsset || !materialAsset.resource) return;
            old.MaterialHandler_onTextureRemove.apply(this, arguments);
        };
        
        pc.GraphicsDevice.prototype.uploadTexture = function(texture){
            if(!(texture instanceof pc.Texture) || !texture.device || !texture._levels) return;
            
            old.GraphicDevice_uploadTexture.apply(this, arguments);
        };
    }
};

AssetReferenceExtension.inject();