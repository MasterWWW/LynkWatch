var VehicleController = {};

VehicleController.initOptions = null;
VehicleController.initOptions = null;
VehicleController.inited = false;

VehicleController.init = function(){
    if(VehicleController.initOptions){
        VehicleController.switchCar(VehicleController.initOptions.carID, VehicleController.initOptions.exteriorID);
    }
};

VehicleController.init2 = function(){
    if(VehicleController.initOptions){
        VehicleController._switchVehicle(VehicleController.initOptions);
    }
};

VehicleController.switchCar = function (carID , exteriorID){
    if (typeof (carID) ==="number" && typeof (exteriorID) ==="number")
        if(!car.BANXINGJSON && !car.WAIGUANJSON){
            VehicleController.initOptions = VehicleController.initOptions || {};
            VehicleController.initOptions.carID = carID;
            VehicleController.initOptions.exteriorID = exteriorID;
            AssetPreloadManager.events.once('asset-config:load', VehicleController.init);
        }
    if(car.BANXINGJSON && car.WAIGUANJSON )
    {
        var init = !VehicleController.inited && VehicleController.initOptions;
        var record, vId, extId, c_vId, c_extId;
        for(record of car.BANXINGJSON){
            // vId = parseInt(record.car_configid);
            // c_vId = parseInt(record.car_model_index);

            vId = parseInt(record["版型ID"]);
            c_vId = parseInt(record["对照模型ID"]);
            if (vId === carID)
            {
                if(init){
                    car.PRELOAD_CAR_ID = c_vId;
                    car.CAR_MODEL_INDEX = c_vId;
                    window.car.INIT_CAR_ID = AssetPreloadManager.indeies[window.car.PRELOAD_CAR_ID];
                } else {
                    car.CAR_MODEL_INDEX = c_vId;
                }
                break;
            }
        }
        for(record of car.WAIGUANJSON){
            // extId = parseInt(record.car_exteriorid);
            // c_extId = parseInt(record.car_carexteriorid);
            extId = parseInt(record["外观ID"]);
            c_extId = parseInt(record["对照外观ID"]);
            if (extId === exteriorID)
            {
                car.CAR_EXTERIOR_ID = c_extId;
                car.CAR_INTERIOR_ID = c_extId;
                break;
            }


            //-----------------------------

        }

        // car.BANXINGJSON.forEach(function(record){
        //     if (parseInt(record.car_configid) === carID)
        //     {
        //         var vId = parseInt(record.car_model_index);
        //         if(init){
        //             car.PRELOAD_CAR_ID = vId;
        //             car.CAR_MODEL_INDEX = vId;
        //             window.car.INIT_CAR_ID = AssetPreloadManager.indeies[window.car.PRELOAD_CAR_ID];
        //         } else {
        //             car.CAR_MODEL_INDEX = vId;
        //         }
        //     }
        // });
        // car.WAIGUANJSON.forEach(function(record){
        //     if (parseInt(record.car_exteriorid) === exteriorID)
        //     {
        //         car.CAR_EXTERIOR_ID = parseInt(record.car_carexteriorid);
        //         car.CAR_INTERIOR_ID = parseInt(record.car_carexteriorid);
        //     }
        // });

        // car.BANXINGJSON.forEach(function(record){
        //     if (parseInt(record["版型ID"]) === carID)
        //     {
        //         car.CAR_MODEL_INDEX =  parseInt(record["对照模型ID"]);
        //     }
        // });
        // car.WAIGUANJSON.forEach(function(record){
        //     if (parseInt(record["外观ID"]) === exteriorID)
        //     {
        //         car.CAR_EXTERIOR_ID = parseInt(record["对照外观ID"]);
        //         car.CAR_INTERIOR_ID = parseInt(record["对照外观ID"]);
        //     }
        // });

        VehicleController.inited = true;
    }
};

VehicleController.switchCarColor = function (exteriorID){
    var record, extId, c_extId;
    if (car.WAIGUANJSON && typeof (exteriorID) ==="number")
    {
        for(record of car.WAIGUANJSON){
            extId =parseInt(record["外观ID"]);
            c_extId = parseInt(record["对照外观ID"]);
            if (extId === exteriorID)
            {
                car.CAR_EXTERIOR_ID = c_extId;
                car.CAR_INTERIOR_ID = c_extId;
                break;
            }
        }

        // car.WAIGUANJSON.forEach(function(record){
        //     extId = parseInt(record.car_exteriorid);
        //     c_extId = parseInt(record.car_carexteriorid);
        //     if (extId === exteriorID)
        //     {
        //         car.CAR_EXTERIOR_ID = c_extId;
        //         car.CAR_INTERIOR_ID = c_extId;
        //     }
        // });
    }
};

VehicleController.switchVehicle = function(CheXi_ID, CheXingID, BanXing_ID, PeiZhi_ID, DongLi_ID, WaiGuan_ID, NeiShi_ID, LunGu_ID, TianChuang_ID, CheDingYanSe_ID){
    var searchVector = [CheXi_ID, CheXingID, BanXing_ID, PeiZhi_ID, DongLi_ID, WaiGuan_ID, NeiShi_ID, LunGu_ID, TianChuang_ID, CheDingYanSe_ID];
    searchVector = searchVector.filter(function(c){return c || c === 0;});
    var searchStr = searchVector.join('-');
    if(car.VEHICLE_TABLE){
        VehicleController._switchVehicle(searchStr);
    } else {
        VehicleController.initOptions = VehicleController.initOptions || {};
        VehicleController.initOptions = searchStr;
        AssetPreloadManager.events.once('asset-config:load', VehicleController.init2);
    }
};

VehicleController._switchVehicle = function(searchStr){
    if(car.VEHICLE_TABLE){
        var record = car.VEHICLE_TABLE[searchStr];
        if(record){
            var init = !VehicleController.inited && VehicleController.initOptions;
            c_vId = record.config_id;
            c_extId = record.exterior_id;
            c_intId = (record.interior_id || record.interior_id === 0) ? record.exterior_id : c_extId;
            
            if(init){
                car.PRELOAD_CAR_ID = c_vId;
                car.CAR_MODEL_INDEX = c_vId;
                window.car.INIT_CAR_ID = AssetPreloadManager.indeies[window.car.PRELOAD_CAR_ID];
            } else {
                if(car.IS_INTERIOR && (c_vId !== car.CAR_MODEL_INDEX)){
                    return;
                }
                car.CAR_MODEL_INDEX = c_vId;
            }
            car.CAR_EXTERIOR_ID = c_extId;
            // car.CAR_INTERIOR_ID = c_extId;
            car.CAR_INTERIOR_ID = c_intId;
        }
        VehicleController.inited = true;
    }
};

VehicleController.switchVehicleBySku = function(sku){
    var searchStr = sku;
    if(car.VEHICLE_TABLE){
        VehicleController._switchVehicle(searchStr);
    } else {
        VehicleController.initOptions = VehicleController.initOptions || {};
        VehicleController.initOptions = searchStr;
        AssetPreloadManager.events.once('asset-config:load', VehicleController.init2);
    }
};

VehicleController.interiorAndExteriorTrimSwitch = function (bool)
{
    if (typeof(bool) === "boolean")
        car.IS_INTERIOR = bool;
};
