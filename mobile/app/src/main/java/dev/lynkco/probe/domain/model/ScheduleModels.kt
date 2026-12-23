package dev.lynkco.probe.domain.model

data class DailyTaskSetting(
    val enabled: Boolean = false,
    val time: String = "08:30",
    val weekdaysOnly: Boolean = false,
    val jitterMinutes: Int = 30,
)

data class AcSchedule(
    val id: String,
    val accountId: String,
    val vehicleKey: String,
    val enabled: Boolean = true,
    val days: Set<Int> = setOf(1, 2, 3, 4, 5),
    val time: String = "07:45",
    val temperatureC: Double = 24.0,
    val seatHeatLevel: Int = 0,
    val wheelHeatLevel: Int = 0,
)

data class ScheduleSettings(
    val version: Int = 1,
    val signin: DailyTaskSetting = DailyTaskSetting(time = "08:30", jitterMinutes = 30),
    val share: DailyTaskSetting = DailyTaskSetting(time = "12:00", jitterMinutes = 60),
    val acSchedules: List<AcSchedule> = emptyList(),
)

data class ScheduleRunRecord(
    val taskKey: String,
    val businessDate: String,
    val status: String,
    val at: Long,
    val message: String = "",
)
