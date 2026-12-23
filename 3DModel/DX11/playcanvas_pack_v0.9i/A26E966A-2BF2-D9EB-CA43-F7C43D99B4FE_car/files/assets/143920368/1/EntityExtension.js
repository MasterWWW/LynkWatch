var EntityExtension = {
    inject: function(){
        Object.defineProperty(pc.Entity.prototype, 'camera', {
            get: function(){
                if(this._cameraComponent)
                    return this._cameraComponent;
                
                if(this.tags.has('camera') && this.children)
                    for(var i=0;i<this.children.length;++i){
                        var node = this.children[i];
                        if(!node || !node.camera) continue;
                        
                        return node.camera;
                    }
                
                return null;
            },
            set: function(v){
                this._cameraComponent = v;
            }
        });
    }
};

EntityExtension.inject();