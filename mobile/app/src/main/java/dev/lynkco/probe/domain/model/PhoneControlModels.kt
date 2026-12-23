package dev.lynkco.probe.domain.model

/** 手机 USP 车控动作参数模型（第 6.5 节），纯领域类型，不依赖任何 data 实现。 */
enum class SeatSide(val code: Int) { DRIVER(1), PASSENGER(2) }
enum class WindowTarget(val code: Int) { ALL_WINDOWS(1), SUNROOF(2), CURTAIN(3), VENT(4) }
enum class FindMode(val code: Int) { HONK(1), FLASH(2), BOTH(3) }

enum class PhoneControlKind {
    AC_ON, AC_OFF, CLIMATE_SET, CABIN_VENT_ON, CABIN_VENT_OFF,
    WHEEL_HEAT_ON, WHEEL_HEAT_OFF, SEAT_HEAT_ON, SEAT_HEAT_OFF, SEAT_VENT_ON, SEAT_VENT_OFF,
    RAPID_COOL, RAPID_HEAT, DOOR_LOCK, DOOR_UNLOCK, TRUNK_OPEN,
    WINDOW_OPEN, WINDOW_CLOSE, FIND,
}

data class PhoneControlIntent(
    val kind: PhoneControlKind,
    val temperatureC: Double? = null,
    val level: Int? = null,
    val seat: SeatSide? = null,
    val window: WindowTarget? = null,
    val find: FindMode? = null,
)

