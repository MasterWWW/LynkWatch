// var CarInitialState = pc.createScript('carInitialState');

// // initialize code called once per entity
// CarInitialState.prototype.initialize = function() {

// };

// // update code called every frame
// CarInitialState.prototype.update = function(dt) {

// };

// swap method called for script hot-reloading
// inherit your script state here
// CarInitialState.prototype.swap = function(old) { };

// to learn more about script anatomy, please read:
// https://developer.playcanvas.com/en/user-manual/scripting/





// 记录车辆各种初始状态
window.carInitialState ={
    car_external_id:car.CAR_EXTERIOR_ID,
    // 四车门开关  车门暂时停止
    // 左前
    LFDoor:false,
    LFDoorBFB:0,
    // 右前
    RFDoor:false,
    RFDoorBFB:0,
    // 左后
    LBDoor:false,
    LBDoorBFB:0,
    // 右后
    RBDoor:false,
    RBDoorBFB:0,

    // 四车窗状态 车窗只监听开启以及全关闭的情况 0.5
    // 左前
    LFDoorWindow:false,
    LFDoorWindowBFB:0,
    // 右前
    RFDoorWindow:false,
    RFDoorWindowBFB:0,
    // 左后
    LBDoorWindow:false,
    LBDoorWindowBFB:0,
    // 右后
    RBDoorWindow:false,
    RBDoorWindowBFB:0,

    // 天窗 1
    Skylight:false,
    // 后备箱开关 1
    Trunk:false,
    // 引擎盖 1
    EngineHood:false,
    // 充电盖 1
    ChargingCover:false,
    // 油箱盖 1
    FuelTankCap:false,

    // 四轮胎异常 1
    // 左前
    LFTireWarn:false,
    // 右前
    RFTireWarn:false,
    // 左后
    LBTireWarn:false,
    // 右后
    RBTireWarn:false,

    // 四车窗异常+天窗 1
    // 左前
    LFWindowWarn:false,
    // 右前
    RFWindowWarn:false,
    // 左后
    LBWindowWarn:false,
    // 右后
    RBWindowWarn:false,
    // 天窗
    TopWindowWarn:false,

    // window.carInitialState
    // 四车门异常 1
    // 左前
    LFDoorWarn:false,
    // 右前
    RFDoorWarn:false,
    // 左后
    LBDoorWarn:false,
    // 右后
    RBDoorWarn:false,

    // 四车锁异常 1
    // 左前
    LFLockWarn:false,
    // 右前
    RFLockWarn:false,
    // 左后
    LBLockWarn:false,
    // 右后
    RBLockWarn:false,

    // 充电枪 1
    ChargingGun:false,
    ChargingGunIndex:0,
    // window.carInitialState.Charge
    // 充电 1
    Charge:false,
    // 放电 1
    Discharge:false, 

    // 是否关闭左后视镜
    RearviewL:false, 
    // 是否关闭右后视镜
    RearviewR:false, 

    // 车锁
    CarLock:false,
}

// 创建变量，记录每次功能开始运行前的车辆全局变量
// 用于功能完成后，来对全局变量进行对比，查看变动     方便与进行同步
// 初始值为全局变量
window.JiLuAnimQian = window.carInitialState;

// 对所有方法进行整理
window.IsInitEnd = false;
window.carmethod = {}

// 判定充电
window.DaiTiCD = false;


// 记录状态用于检查点击后对应动画状态是否同步
// window.CarUIZhuangTai = window.carInitialState;

// 是否停止渲染操作
window.romance = {};
window.romance.IsStopRendering = false;
window.romance.StopRendering = (isStop) =>{
    window.romance.IsStopRendering = isStop;
    // if(!window.IsInitEnd){
    //     return;
    // }
    LynkcoEightGongNengController.ISQY = !isStop;
    car.STOPRENDER = isStop;
    // if(!car.STOPRENDER){
    //     pc.app.renderNextFrame = true;
    // }
}

// 初始化
// 会自动调用 只给前端
window.carmethod.chushihua = () =>{
    if(!window.IsInitEnd){

        return;
    }
    LynkcoEightGongNengController.PlayInit()
}


// 后备箱动画    // ------------------------------------差无镜头动画---------------------------------
// true开 false关
// IsShot  true 不移动镜头  false 移动镜头
// IsSound  true 不播放声音  false 关闭声音
window.carmethod.hobeixiang = (bool,IsShot=false,IsSound=false, isChonDian = false) =>{
    const FF = ()=>{
        window.carInitialState.Trunk = bool;
    }
    
    if(!window.IsInitEnd){
        FF();
        return;
    }
    // window.CarUIZhuangTai.Trunk = bool;
    FF();
    // 如果是充电期间进行状态同步
    if(LynkcoEightGongNengController.IsChongDian){
        window.ChongDian.Trunk = window.carInitialState.Trunk;
    }
        
    LynkcoEightGongNengController.PlayHouBeiXiangAnmation(bool,IsShot,IsSound, isChonDian)
}

// 天窗动画     // ------------------------------------差无镜头动画---------------------------------
// true开 false关
window.carmethod.tianchuang = (bool,IsShot=false,IsSound=false, isChonDian = false) =>{
    const FF = ()=>{
        window.carInitialState.Skylight = bool;
    }
    if(!window.IsInitEnd){
        FF();
        return;
    }
    FF();
    // 如果是充电期间进行状态同步
    if(LynkcoEightGongNengController.IsChongDian){
        window.ChongDian.Skylight = window.carInitialState.Skylight;
    }
    LynkcoEightGongNengController.PlayTianChuangAnmation(bool,IsShot,IsSound, isChonDian)
}

// 车锁动画
// true开 false关
window.carmethod.chesuo = (bool,IsShot=false) =>{
    if(!window.IsInitEnd){
        window.carInitialState.CarLock = bool;
        return;
    }
    window.carInitialState.CarLock = bool;
    LynkcoEightGongNengController.PlaySuoCheAnmation(bool,IsShot);
}

// 寻车动画
// index 1：闪灯 2：单鸣笛 3：闪灯鸣笛
window.carmethod.xunche = (index) =>{
    if(!window.IsInitEnd){
        
        return;
    }
    switch (index) {
        case 1:
            index=1;
            break;
        case 2:
            index=3;
            break;
        case 3:
            index=2;
            break;

        default:
    }
    LynkcoEightGongNengController.PlayXunCheAnmation(index,2)
}

// 车窗动画
// bool  音效不同
// index  0-1  车窗开启的百分比    
// select 'All' 默认值操控全部车窗 其他还没实现功能
// "LF" 左前   "RF" 右前   
// "LB" 左后  "RB" 右后   "All" 全部
// isBJT 是否不移动相机
// IsSound 是否不播放音效
// transition true 是否过渡
window.carmethod.chechuang = (bool,index,select='All',isBJT=false,IsSound=false,transition=true) =>{
    const FF = ()=>{
        // 全局变量记录
        switch (select) {
            case "LF":
                
                window.carInitialState.LFDoorWindow = index===0?false:true;
                window.carInitialState.LFDoorWindowBFB = index;
                break;
            case "RF":
                window.carInitialState.RFDoorWindow = index===0?false:true;
                window.carInitialState.RFDoorWindowBFB = index;
                break;
            case "LB":
                window.carInitialState.LBDoorWindow = index===0?false:true;
                window.carInitialState.LBDoorWindowBFB = index;
                break;
            case "RB":
                window.carInitialState.RBDoorWindow = index===0?false:true;
                window.carInitialState.RBDoorWindowBFB = index;
                break;
            case "All":
                window.carInitialState.LFDoorWindow = index===0?false:true;
                window.carInitialState.RFDoorWindow = index===0?false:true;
                window.carInitialState.LBDoorWindow = index===0?false:true;
                window.carInitialState.RBDoorWindow = index===0?false:true;
                window.carInitialState.LFDoorWindowBFB = index;
                window.carInitialState.RFDoorWindowBFB = index;
                window.carInitialState.LBDoorWindowBFB = index;
                window.carInitialState.RBDoorWindowBFB = index;
                break;
            default:
                // 不等于任何一个 case 值时执行的代码块
        }
    }
    if(!window.IsInitEnd){
        FF();
        return;
    }
    FF();
    // 如果是充电期间进行状态同步
    if(LynkcoEightGongNengController.IsChongDian){
        switch (select) {
            case "LF":
                window.ChongDian.LFDoorWindow = window.carInitialState.LFDoorWindow;
                window.ChongDian.LFDoorWindowBFB = window.carInitialState.LFDoorWindowBFB;
                break;
            case "RF":
                window.ChongDian.RFDoorWindow = window.carInitialState.RFDoorWindow;
                window.ChongDian.RFDoorWindowBFB = window.carInitialState.RFDoorWindowBFB;
                break;
            case "LB":
                window.ChongDian.LBDoorWindow = window.carInitialState.LBDoorWindow;
                window.ChongDian.LBDoorWindowBFB = window.carInitialState.LBDoorWindowBFB;
                break;
            case "RB":
                window.ChongDian.RBDoorWindow = window.carInitialState.RBDoorWindow;
                window.ChongDian.RBDoorWindowBFB = window.carInitialState.RBDoorWindowBFB;
                break;
            case "All":
                window.ChongDian.LFDoorWindow = window.carInitialState.LFDoorWindow;
                window.ChongDian.RFDoorWindow = window.carInitialState.RFDoorWindow;
                window.ChongDian.LBDoorWindow = window.carInitialState.LBDoorWindow;
                window.ChongDian.RBDoorWindow = window.carInitialState.RBDoorWindow;
                window.ChongDian.LFDoorWindowBFB = window.carInitialState.LFDoorWindowBFB;
                window.ChongDian.RFDoorWindowBFB = window.carInitialState.RFDoorWindowBFB;
                window.ChongDian.LBDoorWindowBFB = window.carInitialState.LBDoorWindowBFB;
                window.ChongDian.RBDoorWindowBFB = window.carInitialState.RBDoorWindowBFB;
                break;
            default:
                // 不等于任何一个 case 值时执行的代码块
        }
    }
    // console.log(1111111111111111);
    LynkcoEightGongNengController.PlayCheChuangAnmation(bool,index,select,isBJT,IsSound,transition)
}

// 引擎盖动画     // ------------------------------------差无镜头动画---------------------------------
// true开 false关
window.carmethod.yinqinggai = (bool,IsShot=false,isChonDian=false) =>{
    if(!window.IsInitEnd){
        // 全局变量记录
        window.carInitialState.EngineHood = bool;
        return;
    }
    // 如果是充电期间进行状态同步
    if(LynkcoEightGongNengController.IsChongDian){
        window.ChongDian.EngineHood = window.carInitialState.EngineHood;
    }
    window.carInitialState.EngineHood = bool;
    LynkcoEightGongNengController.PlayYinQingGaiAnmation(bool,IsShot,isChonDian)
}

// 油箱盖     // ------------------------------------差无镜头动画---------------------------------
// true开 false关
window.carmethod.youxianggai = (bool,IsShot=false,isChonDian=false) =>{
    if(!window.IsInitEnd){
        // 全局变量记录
        window.carInitialState.FuelTankCap = bool;
        return;
    }
    // 如果是充电期间进行状态同步
    if(LynkcoEightGongNengController.IsChongDian){
        window.ChongDian.FuelTankCap = window.carInitialState.FuelTankCap;
    }
    window.carInitialState.FuelTankCap = bool;
    // console.log('油箱盖',window.carInitialState.FuelTankCap);
    LynkcoEightGongNengController.PlayYouXiangGaiAnmation(bool,IsShot,isChonDian)
}
// 充电盖     // ------------------------------------差无镜头动画---------------------------------
// true开 false关
window.carmethod.chondiangai = (bool,IsShot=false,isChonDian=false) =>{
    if(!window.IsInitEnd){
        // 全局变量记录
        window.carInitialState.ChargingCover = bool;
        return;
    }
    // 如果是充电期间进行状态同步
    // if(LynkcoEightGongNengController.IsChongDian){
    //     window.ChongDian.ChargingCover = window.carInitialState.ChargingCover;
    // }
    window.carInitialState.ChargingCover = bool;
    LynkcoEightGongNengController.PlayChongDianGaiAnmation(bool,IsShot,isChonDian)
}
// 充电枪
// index
// 0拔出充电
// 1(插入充电枪,但未充放电)
// 2(插入充电枪,充电)
// 3(插入充电枪,放电)

window.carmethod.chondianqiang = (index) =>{
    // console.log('充电',window.IsInitEnd)

    if(!window.IsInitEnd){
        // 全局变量记录
        if(index==0){
            window.carInitialState.ChargingGun = false;
            // window.DaiTiCD = false;
        }else{
            window.carInitialState.ChargingGun = true;
            // window.DaiTiCD = true;
        }
        window.carInitialState.ChargingGunIndex = index;
        return;
    }
    // console.log('充电',index)
    // window.carInitialState.ChargingGunIndex = index;
    LynkcoEightGongNengController.ChongDianIndex = index;
    // 
    if(window.csCD){
        window.csCD =false;
    }else{
        window.carmethod.CheLianWan(index) 
    }
    
    // console.log('充电',index)
    switch (index) {
        case 0:
            // 拔枪
            LynkcoEightGongNengController.PlayChongDianAnmation(false)
            break;
        case 1:
            if(window.DaiTiCD){
                LynkcoEightGongNengController.PlayDangChongDian(false)
                // LynkcoEightGongNengController.PlayDangChongDianTwo(false)
                LynkcoEightGongNengController.PlayDangFangDian(false)
                // LynkcoEightGongNengController.PlayDangFangDianTwo(false)
                return;
            }
            // 插枪
            LynkcoEightGongNengController.PlayChongDianAnmation(true,0)
            break;
        case 2:
            window.carInitialState.Charge = true;
            // 如果充电枪为插入转态
            if(window.DaiTiCD){
                LynkcoEightGongNengController.PlayDangChongDian(true)
                return;
            }
            // 插枪充电
            LynkcoEightGongNengController.PlayChongDianAnmation(true,1)
            break;
        case 3:
            window.carInitialState.Discharge = true;
            // 如果充电枪为插入转态
            if(window.DaiTiCD){
                LynkcoEightGongNengController.PlayDangFangDian(true)
                return;
            }
            // 插枪放电
            LynkcoEightGongNengController.PlayChongDianAnmation(true,2)
            break;
        // case 4:
        //     window.carInitialState.Discharge = true;
        //     // 如果充电枪为插入转态
        //     if(window.DaiTiCD){
        //         LynkcoEightGongNengController.PlayDangChongDianTwo(true)
        //         return;
        //     }
        //     // 插枪放电
        //     LynkcoEightGongNengController.PlayChongDianAnmation(true,3)
        //     break;
        // case 5:
        //     window.carInitialState.Discharge = true;
        //     // 如果充电枪为插入转态
        //     if(window.DaiTiCD){
        //         LynkcoEightGongNengController.PlayDangFangDianTwo(true)
        //         return;
        //     }
        //     // 插枪放电
        //     LynkcoEightGongNengController.PlayChongDianAnmation(true,4)
        //     break;
        default:
            //  不等于任何一个 case 值时执行的代码块
    }
}


// 轮胎异常
// bool  true开 false关
// positionL:string类型
// positionL 值包含：
// "LF" 左前   "RF" 右前   
// "LB" 左后  "RB" 右后   "All" 全部
window.carmethod.luntaiyichang = (bool,position) =>{
    const FF = ()=>{
        // 全局变量记录
        switch (position) {
            case "LF":
                window.carInitialState.LFTireWarn = bool;
                break;
            case "RF":
                window.carInitialState.RFTireWarn = bool;
                break;
            case "LB":
                window.carInitialState.LBTireWarn = bool;
                break;
            case "RB":
                window.carInitialState.RBTireWarn = bool;
                break;
            case "All":
                window.carInitialState.LFTireWarn = bool;
                window.carInitialState.RFTireWarn = bool;
                window.carInitialState.LBTireWarn = bool;
                window.carInitialState.RBTireWarn = bool;
                break;
            default:
                //  不等于任何一个 case 值时执行的代码块
        }
    }
    if(!window.IsInitEnd){
        FF();
        return;
    }
    FF();
    // 如果是充电期间进行状态同步
    if(LynkcoEightGongNengController.IsChongDian){
        switch (position) {
            case "LF":
                window.ChongDian.LFTireWarn = window.carInitialState.LFTireWarn;
                break;
            case "RF":
                window.ChongDian.RFTireWarn = window.carInitialState.RFTireWarn;
                break;
            case "LB":
                window.ChongDian.LBTireWarn = window.carInitialState.LBTireWarn;
                break;
            case "RB":
                window.ChongDian.RBTireWarn = window.carInitialState.RBTireWarn;
                break;
            case "All":
                window.ChongDian.LFTireWarn = window.carInitialState.LFTireWarn;
                window.ChongDian.RFTireWarn = window.carInitialState.RFTireWarn;
                window.ChongDian.LBTireWarn = window.carInitialState.LBTireWarn;
                window.ChongDian.RBTireWarn = window.carInitialState.RBTireWarn;
                break;
            default:
                //  不等于任何一个 case 值时执行的代码块
        }
    }
    LynkcoEightGongNengController.PlayLunTaiWarn(bool,position)
    LynkcoEightGongNengController.PlayLunTaiWarn(bool,position,2)
}
// 车窗异常
// bool  true开 false关
// positionL:string类型
// positionL 值包含：
// "LF" 左前   "RF" 右前   
// "LB" 左后  "RB" 右后   "All" 全部
//  "Top"  天窗异常,不算入'All'全部之中
window.carmethod.chechuangyichang = (bool,position) =>{
    const FF = () =>{
        // 全局变量记录
        switch (position) {
            case "LF":
                window.carInitialState.LFWindowWarn = bool;
                break;
            case "RF":
                window.carInitialState.RFWindowWarn = bool;
                break;
            case "LB":
                window.carInitialState.LBWindowWarn = bool;
                break;
            case "RB":
                window.carInitialState.RBWindowWarn = bool;
                break;
            case "Top":
                window.carInitialState.TopWindowWarn = bool;
                break;
            case "All":
                window.carInitialState.LFWindowWarn = bool;
                window.carInitialState.RFWindowWarn = bool;
                window.carInitialState.LBWindowWarn = bool;
                window.carInitialState.RBWindowWarn = bool;
                break;
            default:
                //  不等于任何一个 case 值时执行的代码块
        }
    }
    if(!window.IsInitEnd){
        FF();
        return;
    }
    FF();
    // 如果是充电期间进行状态同步
    if(LynkcoEightGongNengController.IsChongDian){
        switch (position) {
            case "LF":
                window.ChongDian.LFWindowWarn = window.carInitialState.LFWindowWarn;
                break;
            case "RF":
                window.ChongDian.RFWindowWarn = window.carInitialState.RFWindowWarn;
                break;
            case "LB":
                window.ChongDian.LBWindowWarn = window.carInitialState.LBWindowWarn;
                break;
            case "RB":
                window.ChongDian.RBWindowWarn = window.carInitialState.RBWindowWarn;
                break;
            case "All":
                window.ChongDian.LFWindowWarn = window.carInitialState.LFWindowWarn;
                window.ChongDian.RFWindowWarn = window.carInitialState.RFWindowWarn;
                window.ChongDian.LBWindowWarn = window.carInitialState.LBWindowWarn;
                window.ChongDian.RBWindowWarn = window.carInitialState.RBWindowWarn;
                break;
            default:
                //  不等于任何一个 case 值时执行的代码块
        }
    }
    LynkcoEightGongNengController.PlayCheChuangWarn(bool,position)
}
// 车门异常
// bool  true开 false关
// positionL:string类型
// positionL 值包含：
// "LF" 左前   "RF" 右前   
// "LB" 左后  "RB" 右后   "All" 全部
window.carmethod.chemenyichang = (bool,position) =>{
    const FF = () =>{
        // 全局变量记录
        switch (position) {
            case "LF":
                window.carInitialState.LFDoorWarn = bool;
                break;
            case "RF":
                window.carInitialState.RFDoorWarn = bool;
                break;
            case "LB":
                window.carInitialState.LBDoorWarn = bool;
                break;
            case "RB":
                window.carInitialState.RBDoorWarn = bool;
                break;
            case "All":
                window.carInitialState.LFDoorWarn = bool;
                window.carInitialState.RFDoorWarn = bool;
                window.carInitialState.LBDoorWarn = bool;
                window.carInitialState.RBDoorWarn = bool;
                break;
            default:
                //  不等于任何一个 case 值时执行的代码块
        }
    }
    if(!window.IsInitEnd){
        FF();
        return;
    }
    FF();
    // 如果是充电期间进行状态同步
    if(LynkcoEightGongNengController.IsChongDian){
        switch (position) {
            case "LF":
                window.ChongDian.LFDoorWarn = window.carInitialState.LFDoorWarn;
                break;
            case "RF":
                window.ChongDian.RFDoorWarn = window.carInitialState.RFDoorWarn;
                break;
            case "LB":
                window.ChongDian.LBDoorWarn = window.carInitialState.LBDoorWarn;
                break;
            case "RB":
                window.ChongDian.RBDoorWarn = window.carInitialState.RBDoorWarn;
                break;
            case "All":
                window.ChongDian.LFDoorWarn = window.carInitialState.LFDoorWarn;
                window.ChongDian.RFDoorWarn = window.carInitialState.RFDoorWarn;
                window.ChongDian.LBDoorWarn = window.carInitialState.LBDoorWarn;
                window.ChongDian.RBDoorWarn = window.carInitialState.RBDoorWarn;
                break;
            default:
                //  不等于任何一个 case 值时执行的代码块
        }
    }
    LynkcoEightGongNengController.PlayCheMenWarn(bool,position)
}
// 车锁异常
// bool  true开 false关
// positionL:string类型
// positionL 值包含：
// "LF" 左前   "RF" 右前   
// "LB" 左后  "RB" 右后   "All" 全部
window.carmethod.chesuoyichang = (bool,position) =>{
    const FF = () =>{
        // 全局变量记录
        switch (position) {
            case "LF":
                window.carInitialState.LFLockWarn = bool;
                break;
            case "RF":
                window.carInitialState.RFLockWarn = bool;
                break;
            case "LB":
                window.carInitialState.LBLockWarn = bool;
                break;
            case "RB":
                window.carInitialState.RBLockWarn = bool;
                break;
            case "All":
                window.carInitialState.LFLockWarn = bool;
                window.carInitialState.RFLockWarn = bool;
                window.carInitialState.LBLockWarn = bool;
                window.carInitialState.RBLockWarn = bool;
                break;
            default:
                //  不等于任何一个 case 值时执行的代码块
        }
    }
    if(!window.IsInitEnd){
        FF();
        return;
    }
    FF();
    // 如果是充电期间进行状态同步
    if(LynkcoEightGongNengController.IsChongDian){
        switch (position) {
            case "LF":
                window.ChongDian.LFLockWarn = window.carInitialState.LFLockWarn;
                break;
            case "RF":
                window.ChongDian.RFLockWarn = window.carInitialState.RFLockWarn;
                break;
            case "LB":
                window.ChongDian.LBLockWarn = window.carInitialState.LBLockWarn;
                break;
            case "RB":
                window.ChongDian.RBLockWarn = window.carInitialState.RBLockWarn;
                break;
            case "All":
                window.ChongDian.LFLockWarn = window.carInitialState.LFLockWarn;
                window.ChongDian.RFLockWarn = window.carInitialState.RFLockWarn;
                window.ChongDian.LBLockWarn = window.carInitialState.LBLockWarn;
                window.ChongDian.RBLockWarn = window.carInitialState.RBLockWarn;
                break;
            default:
                //  不等于任何一个 case 值时执行的代码块
        }
    }
    LynkcoEightGongNengController.PlayCheSuoWarn(bool,position)
}


// 车门  
// "LF" 左前   "RF" 右前   
// "LB" 左后  "RB" 右后   "All" 全部
// index 百分比
// bool是否不移动相机
window.carmethod.chemen = (select='All',index=1,bool=false) =>{
    const FF = () =>{
        // 全局变量记录
        switch (select) {
            case "LF":
                window.carInitialState.LFDoor = index==0?false:true;
                window.carInitialState.LFDoorBFB = index;
                break;
            case "RF":
                window.carInitialState.RFDoor = index==0?false:true;
                window.carInitialState.RFDoorBFB = index;
                break;
            case "LB":
                window.carInitialState.LBDoor = index==0?false:true;
                window.carInitialState.LBDoorBFB = index;
                break;
            case "RB":
                window.carInitialState.RBDoor =index==0?false:true;
                window.carInitialState.RBDoorBFB = index;
                break;
            case "All":
                window.carInitialState.LFDoor = index==0?false:true;
                window.carInitialState.RFDoor = index==0?false:true;
                window.carInitialState.LBDoor = index==0?false:true;
                window.carInitialState.RBDoor = index==0?false:true;
                window.carInitialState.LFDoorBFB = index;
                window.carInitialState.RFDoorBFB = index;
                window.carInitialState.LBDoorBFB = index;
                window.carInitialState.RBDoorBFB = index;
                break;
            default:
                //  不等于任何一个 case 值时执行的代码块
        }
    }
    if(!window.IsInitEnd){
        FF();
        return;
    }
    //  因为车门只有开关 是去反所以不重复调用
    FF();
    // 如果是充电期间进行状态同步
    if(LynkcoEightGongNengController.IsChongDian){
        switch (select) {
            case "LF":
                window.ChongDian.LFDoor = index==0?false:true;
                window.ChongDian.LFDoorBFB = index;
                break;
            case "RF":
                window.ChongDian.RFDoor = index==0?false:true;
                window.ChongDian.RFDoorBFB = index;
                break;
            case "LB":
                window.ChongDian.LBDoor = index==0?false:true;
                window.ChongDian.LBDoorBFB = index;
                break;
            case "RB":
                window.ChongDian.RBDoor =index==0?false:true;
                window.ChongDian.RBDoorBFB = index;
                break;
            case "All":
                window.ChongDian.LFDoor = index==0?false:true;
                window.ChongDian.RFDoor = index==0?false:true;
                window.ChongDian.LBDoor = index==0?false:true;
                window.ChongDian.RBDoor = index==0?false:true;
                window.ChongDian.LFDoorBFB = index;
                window.ChongDian.RFDoorBFB = index;
                window.ChongDian.LBDoorBFB = index;
                window.ChongDian.RBDoorBFB = index;
                break;
            default:
                //  不等于任何一个 case 值时执行的代码块
        }
    }
    // console.log('')
    LynkcoEightGongNengController.KCM(select,index,bool)
}

// 场景切换
window.carmethod.changjingScene = (index)=>{
    // if(!window.IsInitEnd){
        
    //     return;
    // }
    pc.app.fire("Change:Scene", index)
}

// 后视镜 
// bool 开关后视镜
// "LF" 左前   "RF" 右前   "All" 全部
// IsShot是否不移动相机
window.carmethod.hoshijing = (bool,Isharge=false,IsShot=true,select='All') =>{
    const FF = () =>{
        // 全局变量记录
        switch (select) {
            case "LF":
                window.carInitialState.RearviewL = bool;
                break;
            case "RF":
                window.carInitialState.RearviewR = bool;
                break;
                break;
            case "All":
                window.carInitialState.RearviewL = bool;
                window.carInitialState.RearviewR = bool;
                break;
            default:
                //  不等于任何一个 case 值时执行的代码块
        }
    }
    if(!window.IsInitEnd){
        FF();
        return;
    }
    
    // 如果是充电期间进行状态同步
    if(LynkcoEightGongNengController.IsChongDian){
        // 全局变量记录
        switch (select) {
            case "LF":
                window.ChongDian.RearviewL = bool;
                break;
            case "RF":
                window.ChongDian.RearviewR = bool;
                break;
                break;
            case "All":
                window.ChongDian.RearviewL = bool;
                window.ChongDian.RearviewR = bool;
                break;
            default:
                //  不等于任何一个 case 值时执行的代码块
        }
    }
    //  因为车门只有开关 是去反所以不重复调用
    FF();
    // 全局变量记录
    switch (select) {
        case "LF":
            LynkcoEightGongNengController.PlayHoShiJingAnmationL(bool,IsShot,Isharge)
            break;
        case "RF":
            LynkcoEightGongNengController.PlayHoShiJingAnmationR(bool,IsShot,Isharge)
            break;
        case "All":
            LynkcoEightGongNengController.PlayHoShiJingAnmationL(bool,IsShot,Isharge)
            LynkcoEightGongNengController.PlayHoShiJingAnmationR(bool,IsShot,Isharge)
            break;
        default:
            //  不等于任何一个 case 值时执行的代码块
    }
}



// 车连接网测试
window.ChongDian = {};
window.CSZT = window.carInitialState;
window.ISJLChongDian = true;
// 记录状态
window.carmethod.CheLianWan = (index)=>{
    // console.log('记录充电前原始值',window.JiLuAnimQian)
    // 充电需记录状态
    const QZhuangTai = window.carInitialState;

    // 初始
    // console.log('实时记录值',QZhuangTai)
    for (var key in QZhuangTai) {
        // console.log(key + ": " + QZhuangTai[key]);
        if (key == "Charge" || key == "ChargingCover" ||
            key == "Discharge" || key == "ChargingGun") {
            continue; // 当遍历到 充电 属性时，跳过本次循环
        }
        if(QZhuangTai[key]){
            // console.log(window.ChongDian[key])
            // console.log(QZhuangTai[key])
            window.ChongDian[key] = QZhuangTai[key];
        }

    }
}


// 恢复充电状态  充电状态相关重置信息  充电前充电后调用
// IsCharge  true重置为初始状态   false重置为充电前状态
window.carmethod.HuiFuCDZT = (IsCharge)=>{
    // 拔出充电需要恢复的状态
    const QZhuangTai = window.ChongDian;
    // console.log(QZhuangTai);
    for (var key in QZhuangTai) {
        // console.log(key)
        switch (key) {
            // 四大车门
            case "LFDoor":
                window.carmethod.chemen('LF',IsCharge?0:QZhuangTai['LFDoorBFB'],true)
                break;
            case "RFDoor":
                window.carmethod.chemen('RF',IsCharge?0:QZhuangTai['RFDoorBFB'],true)
                break;
            case "LBDoor":
                window.carmethod.chemen('LB',IsCharge?0:QZhuangTai['LBDoorBFB'],true)
                break;
            case "RBDoor":
                window.carmethod.chemen('RB',IsCharge?0:QZhuangTai['RBDoorBFB'],true)
                break;

            // 四大车窗
            case "LFDoorWindow":
                // console.log(1)
                window.carmethod.chechuang(false,IsCharge?0:QZhuangTai['LFDoorWindowBFB'],'LF',true,true)
                break;
            case "RFDoorWindow":
                // console.log(2)
                window.carmethod.chechuang(false,IsCharge?0:QZhuangTai['RFDoorWindowBFB'],'RF',true,true)
                break;
            case "LBDoorWindow":
                // console.log(3)
                window.carmethod.chechuang(false,IsCharge?0:QZhuangTai['LBDoorWindowBFB'],'LB',true,true)
                break;
            case "RBDoorWindow":
                // console.log(4)
                window.carmethod.chechuang(false,IsCharge?0:QZhuangTai['RBDoorWindowBFB'],'RB',true,true)
                break;
            
            // 后备箱
            case "Trunk":
                // 后备箱开关
                window.carmethod.hobeixiang(IsCharge?false:QZhuangTai['Trunk'],true,true,IsCharge)
                break;
            case "Skylight":
                // 天窗
                window.carmethod.tianchuang(IsCharge?false:QZhuangTai['Skylight'],true,true,IsCharge)
                break;
            case "EngineHood":
                // 引擎盖
                window.carmethod.yinqinggai(IsCharge?false:QZhuangTai['EngineHood'],true)
                break;
            case "FuelTankCap":
                // 油箱盖
                window.carmethod.youxianggai(IsCharge?false:QZhuangTai['FuelTankCap'],true)
                break;
            case "ChargingCover":
                // 充电盖
                // console.log('充电盖状态',QZhuangTai['ChargingCover']);
                break;
            
            // 四轮胎异常
            case "LFTireWarn":
                // 左前
                window.carmethod.luntaiyichang(IsCharge?false:QZhuangTai['LFTireWarn'],'LF')
                break;
            case "RFTireWarn":
                // 右前
                window.carmethod.luntaiyichang(IsCharge?false:QZhuangTai['RFTireWarn'],'RF')
                break;
            case "LBTireWarn":
                // 左后
                window.carmethod.luntaiyichang(IsCharge?false:QZhuangTai['LBTireWarn'],'LB')
                break;
            case "RBTireWarn":
                // 右后
                window.carmethod.luntaiyichang(IsCharge?false:QZhuangTai['RBTireWarn'],'RB')
                break;
            
            // 四车窗异常
            case "LFWindowWarn":
                // 左前
                window.carmethod.chechuangyichang(IsCharge?false:QZhuangTai['LFWindowWarn'],'LF')
                break;
            case "RFWindowWarn":
                // 右前
                window.carmethod.chechuangyichang(IsCharge?false:QZhuangTai['RFWindowWarn'],'RF')
                break;
            case "LBWindowWarn":
                // 左后
                window.carmethod.chechuangyichang(IsCharge?false:QZhuangTai['LBWindowWarn'],'LB')
                break;
            case "RBWindowWarn":
                // 右后
                window.carmethod.chechuangyichang(IsCharge?false:QZhuangTai['RBWindowWarn'],'RB')
                break;
                
            // 四车门异常
            case "LFDoorWarn":
                // 左前
                window.carmethod.chemenyichang(IsCharge?false:QZhuangTai['LFDoorWarn'],'LF')
                break;
            case "RFDoorWarn":
                // 右前
                window.carmethod.chemenyichang(IsCharge?false:QZhuangTai['RFDoorWarn'],'RF')
                break;
            case "LBDoorWarn":
                // 左后
                window.carmethod.chemenyichang(IsCharge?false:QZhuangTai['LBDoorWarn'],'LB')
                break;
            case "RBDoorWarn":
                // 右后
                window.carmethod.chemenyichang(IsCharge?false:QZhuangTai['RBDoorWarn'],'RB')
                break;

            // 四车锁异常
            case "LFLockWarn":
                // 左前
                window.carmethod.chesuoyichang(IsCharge?false:QZhuangTai['LFLockWarn'],'LF')
                break;
            case "RFLockWarn":
                // 右前
                window.carmethod.chesuoyichang(IsCharge?false:QZhuangTai['RFLockWarn'],'RF')
                break;
            case "LBLockWarn":
                // 左后
                window.carmethod.chesuoyichang(IsCharge?false:QZhuangTai['LBLockWarn'],'LB')
                break;
            case "RBLockWarn":
                // 右后
                window.carmethod.chesuoyichang(IsCharge?false:QZhuangTai['RBLockWarn'],'RB')
                break;

            // 车锁
            case "CarLock":
                // 右后
                window.carmethod.chesuo(IsCharge?false:QZhuangTai['CarLock'],true)
                break;

            // 车锁
            // case "RearviewR":
            //     // 右后
            //     window.carmethod.hoshijing(IsCharge?!false:QZhuangTai['RearviewR'],true,)
            //     break;
            // // 车锁
            // case "RearviewL":
            //     // 右后
            //     window.carmethod.hoshijing(IsCharge?!false:QZhuangTai['RearviewL'],true)
            //     break;
            
            default:
                //  不等于任何一个 key 值时执行的代码块
        }
    }

    if(!IsCharge){
        // 清空
        window.ChongDian = {};
    }
}





// 应该没人使用
// window.CheQi = (data='white')=>{
//     // 车漆id  取值范围1-6
//     var car_external_id; 
//     switch (data) {
//         // 紫色车漆
//         case 'purple':
//             car_external_id = 1;
//             break;
//         // 灰色车漆
//         case 'gray':
//             car_external_id = 2;
//             break;
//         // 白色车漆
//         case 'white':
//             car_external_id = 3;
//             break;
//         // 黑色车漆
//         case 'black':
//             car_external_id = 4;
//             break;
//         // 绿色车漆
//         case 'green':
//             car_external_id = 5;
//             break;
//         // 银色车漆
//         case 'silver':
//             car_external_id = 6;
//             break;
//         default:
//             break;
//     }
//     car.CAR_EXTERIOR_ID = car_external_id;
// }

// 调用一次
// window.JZWC = false;

// 初始化的一系列操作

// 获取url 根据url中的信息进行同步
// "112":"暮光紫", "111":"液态灰","036":"白色","039": "黑色", "109":"银色","182": "绿色"
window.HQURL = ()=>{
    var urlParams = new URLSearchParams(window.location.search);
    // 车漆id  取值范围1-6  试验其他方法，暂时注释
    var car_external_id; 
    switch (urlParams.get('car_external_id')) {
        // 紫色车漆
        case 'purple':
        case "112":
            car_external_id = 1;
            // car.CAR_MODEL_INDEX = 2;
            break;
        // 灰色车漆
        case 'gray':
        case "111":
            car_external_id = 2;
            break;
        // 白色车漆
        case 'white':
        case "036":
            car_external_id = 3;
            break;
        // 黑色车漆
        case 'black':
        case "039":
            car_external_id = 4;
            break;
        // 绿色车漆
        case 'green':
        case "109":
            car_external_id = 5;
            break;
        // 银色车漆
        case 'silver':
        case "182":
            car_external_id = 6;
            break;
        // 蓝色车漆
        case 'blue':
        case "-1":
            car_external_id = 7;
            break;
        default:
            // car.CAR_MODEL_INDEX = 2;
            break;
    }

    // var age = urlParams.get('debug');
    if(car_external_id){
        window.carInitialState.car_external_id = car_external_id;
    }
    car.CAR_EXTERIOR_ID = window.carInitialState.car_external_id;
    window.Carpaint.defaultValue = car.CAR_EXTERIOR_ID==1?0:window.Carpaint.defaultValue;

    // window.carmethod.Carpaint(urlParams.get('car_external_id'),false)
    
}

// 引擎加载完成调用  回调函数
window.CunFan = {};
window.CunFan.chushi;
// window.JiaZaiHD = (callback)=>{
//     // console.log('callback是不是方法',typeof callback == 'function')
//     if(typeof callback == 'function'){
//         // 加载完成进行调用
//         window.CunFan.chushi = callback;
//     }else{
//         // console.log('初始化回调请传入方法');
//         console.error('初始化回调请传入方法');
//     }

// }

const csdm = ()=>{
    console.log('加载完成，可以开始调用方法')
}

// 回调函数  放入参数
// window.JiaZaiHD(csdm)



// 测试调用
// window.carmethod.chechuang(true,1,'LF',true,true)
// window.carmethod.chechuang(true,0.5,'LB',true,true)
// window.carmethod.chechuang(true,0.75,'RF',true,true)
// window.carmethod.chechuang(true,0,'RB',true,true)

// window.carmethod.chemen('LF',1,true)
// window.carmethod.chemen('RF',1,true)
// window.carmethod.chemen('LB',1,true)
// window.carmethod.chemen('RB',0.35,true)

// window.carmethod.hobeixiang(true,true,true)
// window.carmethod.yinqinggai(true,true)
// window.carmethod.youxianggai(true,true)
// window.carmethod.chondiangai(true,true)
// window.carmethod.luntaiyichang(true,'All')
// window.carmethod.chechuangyichang(true,'All')
// window.carmethod.chemenyichang(true,'LF')
// window.carmethod.chemenyichang(true,'RB')
// window.carmethod.chesuoyichang(true,'All')

// 初始车辆状态状态同步  入场动画结束时调用
//  开关同步未完成----功能已完成，但跟充电冲突，需要加无视充电运行方法。暂定，后面有时间在改
window.carmethod.ChuShiZTTB = ()=>{

    // 拔出充电需要恢复的状态
    const QZhuangTai = window.carInitialState;
    // console.log('1111')
    // console.log(QZhuangTai)
    // 准备进行状态同步  充电
    if(QZhuangTai.ChargingGun){
        // 如果插入了充电枪
        // console.log(QZhuangTai.ChargingGunIndex)

        window.carmethod.chondianqiang(QZhuangTai.ChargingGunIndex)
        return;
    }
    
    for (var key in QZhuangTai) {
        if (key == "Charge" ||
            key == "Discharge" || key == "ChargingGun") {
            continue; // 当遍历到 充电 属性时，跳过本次循环
        }
        // 不为true跳出
        if(!QZhuangTai[key]){
            continue;
        }

        switch (key) {
            // 四大车门
            case "LFDoor":
                window.carmethod.chemen('LF',QZhuangTai['LFDoorBFB'],true)
                break;
            case "RFDoor":
                window.carmethod.chemen('RF',QZhuangTai['RFDoorBFB'],true)
                break;
            case "LBDoor":
                window.carmethod.chemen('LB',QZhuangTai['LBDoorBFB'],true)
                break;
            case "RBDoor":
                window.carmethod.chemen('RB',QZhuangTai['RBDoorBFB'],true)
                break;

            // 四大车窗
            case "LFDoorWindow":
                // console.log(1)
                window.carmethod.chechuang(false,QZhuangTai['LFDoorWindowBFB'],'LF',true,true)
                break;
            case "RFDoorWindow":
                // console.log(2)
                window.carmethod.chechuang(false,QZhuangTai['RFDoorWindowBFB'],'RF',true,true)
                break;
            case "LBDoorWindow":
                // console.log(3)
                window.carmethod.chechuang(false,QZhuangTai['LBDoorWindowBFB'],'LB',true,true)
                break;
            case "RBDoorWindow":
                // console.log(4)
                window.carmethod.chechuang(false,QZhuangTai['RBDoorWindowBFB'],'RB',true,true)
                break;

            // 后备箱
            case "Trunk":
                // 后备箱开关
                window.carmethod.hobeixiang(QZhuangTai['Trunk'],true,true)
                break;
            case "Skylight":
                // 天窗
                window.carmethod.tianchuang(QZhuangTai['Skylight'],true,true)
                break;
            case "EngineHood":
                // 引擎盖
                window.carmethod.yinqinggai(QZhuangTai['EngineHood'],true)
                break;
            case "FuelTankCap":
                // 油箱盖
                window.carmethod.youxianggai(QZhuangTai['FuelTankCap'],true)
                break;
            case "ChargingCover":
                // 充电盖
                window.carmethod.chondiangai(QZhuangTai['ChargingCover'],true)
                // console.log('充电盖状态',QZhuangTai['ChargingCover']);
                break;

            // 四轮胎异常
            case "LFTireWarn":
                // 左前
                window.carmethod.luntaiyichang(QZhuangTai['LFTireWarn'],'LF')
                break;
            case "RFTireWarn":
                // 右前
                window.carmethod.luntaiyichang(QZhuangTai['RFTireWarn'],'RF')
                break;
            case "LBTireWarn":
                // 左后
                window.carmethod.luntaiyichang(QZhuangTai['LBTireWarn'],'LB')
                break;
            case "RBTireWarn":
                // 右后
                window.carmethod.luntaiyichang(QZhuangTai['RBTireWarn'],'RB')
                break;
            
            // 四车窗异常
            case "LFWindowWarn":
                // 左前
                window.carmethod.chechuangyichang(QZhuangTai['LFWindowWarn'],'LF')
                break;
            case "RFWindowWarn":
                // 右前
                window.carmethod.chechuangyichang(QZhuangTai['RFWindowWarn'],'RF')
                break;
            case "LBWindowWarn":
                // 左后
                window.carmethod.chechuangyichang(QZhuangTai['LBWindowWarn'],'LB')
                break;
            case "RBWindowWarn":
                // 右后
                window.carmethod.chechuangyichang(QZhuangTai['RBWindowWarn'],'RB')
                break;
                
            // 四车门异常
            case "LFDoorWarn":
                // 左前
                window.carmethod.chemenyichang(QZhuangTai['LFDoorWarn'],'LF')
                break;
            case "RFDoorWarn":
                // 右前
                window.carmethod.chemenyichang(QZhuangTai['RFDoorWarn'],'RF')
                break;
            case "LBDoorWarn":
                // 左后
                window.carmethod.chemenyichang(QZhuangTai['LBDoorWarn'],'LB')
                break;
            case "RBDoorWarn":
                // 右后
                window.carmethod.chemenyichang(QZhuangTai['RBDoorWarn'],'RB')
                break;

            // 四车锁异常
            case "LFLockWarn":
                // 左前
                window.carmethod.chesuoyichang(QZhuangTai['LFLockWarn'],'LF')
                break;
            case "RFLockWarn":
                // 右前
                window.carmethod.chesuoyichang(QZhuangTai['RFLockWarn'],'RF')
                break;
            case "LBLockWarn":
                // 左后
                window.carmethod.chesuoyichang(QZhuangTai['LBLockWarn'],'LB')
                break;
            case "RBLockWarn":
                // 右后
                window.carmethod.chesuoyichang(QZhuangTai['RBLockWarn'],'RB')
                break;
            default:
                //  不等于任何一个 key 值时执行的代码块
        }
        
    }
 
}





// 加载失败
// window.Is
// remote:assets:config:fail
// pc.app()
// 加载图片相关
// window.picture ={};
// window.picture.disappear = ()=>{
//     console.log('11111')
// };

// 车漆切换
window.Carpaint = {
    init:true,
    // 默认车漆，当前车漆  的下标
    defaultValue:3,
    // 是否为配置切换
    disposition:false,
    colorName: ["暮光紫", "液态灰", "白", "黑", "绿", "银",'蓝'],
    toggleName: ["purple", "gray", "white", "black", "green", "silver" ,'blue'],
    toggleNameindex: ["112", "111", "036", "039", "182", "109" ,'-1'],
    ids: [1, 2, 3, 4, 5, 6,7], 
}
// data 车漆数据
// IsStopRendering 是否停止渲染
window.carmethod.Carpaint = (data,IsStopRendering=true)=>{
    
    
    // 两次判断是否存在值 都不存在返回-1
    let index = window.Carpaint.toggleName.indexOf(data)>=0?window.Carpaint.toggleName.indexOf(data):
        window.Carpaint.toggleNameindex.indexOf(data)>=0?window.Carpaint.toggleNameindex.indexOf(data):-1;
    if(!window.IsInitEnd){
        window.carInitialState.car_external_id = index<0?window.carInitialState.car_external_id:window.Carpaint.ids[index];
        return;
    }
    console.log('index测试',index)
    // 如果小于零未找到信息 返回
    if(index<0) return;
    const id =  window.Carpaint.ids[index];
    // 车辆在入场动画的时候不允许切换 但需要记录数值在入场动画过后进行切换  初始切换
    
    // 车漆切换
    car.CAR_EXTERIOR_ID = id;
    car.CAR_INTERIOR_ID = id;

    if(window.Carpaint.defaultValue!=index){
        console.log('不是同车漆，进入车漆切换判断，是否需要切换配置')
        if(id==1 || window.Carpaint.defaultValue==0){
            // 其他车漆切换紫色
            console.log('其他车漆切换紫色 或者 紫色车漆发生改变，切换为其他车漆')
            // 停止渲染
            if(IsStopRendering){
                // 设置为配置切换
                window.Carpaint.disposition = true;
                window.romance.StopRendering(true)
            }
            // 配置切换
            car.CAR_MODEL_INDEX = window.Carpaint.defaultValue==0?0:2;
        }else{
            // 普通车漆同类型切换
            console.log('普通车漆同类型切换')
            window.Carpaint.disposition = true;
            
            // 配置切换
            car.CAR_MODEL_INDEX = 0;
        }
        // 状态同步
        window.Carpaint.defaultValue = index;
    }

    // 车漆信息同步
    window.carInitialState.car_external_id = id;
}


//加载车辆
// const urlParams = new URLSearchParams(window.location.search);
// switch (urlParams.get('car_external_id')) {
//     // 紫色车漆
//     case 'purple':
//     case '112':
//         car.CAR_MODEL_INDEX = 2;
//         break;
//     // 无任何匹配时
//     default:
//         car.CAR_MODEL_INDEX = 0;
//         break;
// }