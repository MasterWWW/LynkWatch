package dev.lynkco.probe.data.repository

import dev.lynkco.probe.core.common.LynkCoResult
import dev.lynkco.probe.domain.model.TripDetailData
import dev.lynkco.probe.domain.model.TripDetailResult
import dev.lynkco.probe.domain.model.TripListPage
import dev.lynkco.probe.domain.model.TripWindow
import dev.lynkco.probe.domain.repository.GatewayQueryResult
import dev.lynkco.probe.domain.repository.TripDetailResult2
import dev.lynkco.probe.domain.repository.TripGateway
import dev.lynkco.probe.domain.repository.TripListResult
import dev.lynkco.probe.domain.repository.TripRepository
import dev.lynkco.probe.domain.usecase.TripDetail
import dev.lynkco.probe.domain.usecase.TripPaging

/** 行车仓库（第 6.7 节）：固定近 30 天窗口、页码从 1 起、按 ID 去重、末页停止、10 分钟内存缓存。 */
class TripRepositoryImpl(
    private val gateway: TripGateway,
    private val cache: TripCache,
    private val vehicleSession: PhoneVehicleSession,
    private val accountId: () -> String?,
    private val sessionVersion: () -> Long,
    private val tokenForRequest: suspend () -> LynkCoResult<String>,
    private val deviceId: () -> String?,
    private val clock: () -> Long = System::currentTimeMillis,
) : TripRepository {
    private var startMs = 0L
    private var endMs = 0L
    private var page = 0
    private var pageSize = TripPaging.DEFAULT_PAGE_SIZE
    private var seen = ArrayList<String>()
    private var finished = false

    override fun reset() { startMs = 0L; endMs = 0L; page = 0; seen = ArrayList(); finished = false }

    private suspend fun context(): Pair<String, String>? {
        val acc = accountId() ?: return null
        val vk = vehicleSession.selectedKey() ?: return null
        return acc to vk
    }

    private suspend fun query(pageIndex: Int, size: Int): TripListResult {
        val (acc, vk) = context() ?: return TripListResult.Fail("VEHICLE_REQUIRED", "请先选车")
        val snap = vehicleSession.snapshot(sessionVersion()) ?: return TripListResult.Fail("VEHICLE_REQUIRED", "请先选车")
        val vin = vehicleSession.selected()?.vin ?: return TripListResult.Fail("VEHICLE_REQUIRED", "未选车")
        if (startMs == 0L) { val w = TripWindow.firstWindow(clock()); startMs = w.first; endMs = w.second }
        val token = when (val t = tokenForRequest()) {
            is LynkCoResult.Ok -> t.value
            is LynkCoResult.Err -> return TripListResult.Fail(t.error.code, t.error.hint)
        }
        val r = gateway.queryTripList(vin, startMs, endMs, pageIndex, size, token, deviceId() ?: "")
        if (!vehicleSession.stillCurrent(snap, sessionVersion())) return TripListResult.Fail("CANCELLED", "车辆已变化，已丢弃结果")
        return when (r) {
            is GatewayQueryResult.Ok -> {
                val parsed = TripPaging.parse(r.data ?: org.json.JSONObject(), pageIndex, size)
                val merged = TripPaging.merge(seen, parsed)
                val last = TripPaging.isLastPage(parsed, merged.size) || TripPaging.isDuplicatePage(parsed, seen)
                seen = merged as ArrayList<String>
                cache.put(cache.key(acc, vk, "list", "p" + pageIndex), parsed)
                TripListResult.Ok(seen, parsed, last)
            }
            is GatewayQueryResult.Fail -> TripListResult.Fail(r.code, r.hint)
        }
    }

    override suspend fun firstPage(size: Int): TripListResult {
        reset()
        pageSize = TripPaging.normalizePageSize(size)
        page = 1
        return query(1, pageSize)
    }

    override suspend fun nextPage(size: Int): TripListResult {
        if (page == 0) return firstPage(size)
        if (finished) return TripListResult.Ok(seen, TripListPage(emptyList(), pageIndex = page, pageSize = pageSize, empty = true), true)
        pageSize = TripPaging.normalizePageSize(size)
        page += 1
        val r = query(page, pageSize)
        if (r is TripListResult.Ok) finished = r.lastPage
        return r
    }

    override suspend fun detail(id: String): TripDetailResult2 {
        val (acc, vk) = context() ?: return TripDetailResult2.Fail("VEHICLE_REQUIRED", "请先选车")
        val key = cache.key(acc, vk, "detail", id)
        (cache.get(key) as? dev.lynkco.probe.domain.model.TripDetailData)?.let { return TripDetailResult2.Ok(it) }
        val snap = vehicleSession.snapshot(sessionVersion()) ?: return TripDetailResult2.Fail("VEHICLE_REQUIRED", "请先选车")
        val vin = vehicleSession.selected()?.vin ?: return TripDetailResult2.Fail("VEHICLE_REQUIRED", "未选车")
        val token = when (val t = tokenForRequest()) {
            is LynkCoResult.Ok -> t.value
            is LynkCoResult.Err -> return TripDetailResult2.Fail(t.error.code, t.error.hint)
        }
        val r = gateway.queryTripDetail(vin, id, token, deviceId() ?: "")
        if (!vehicleSession.stillCurrent(snap, sessionVersion())) return TripDetailResult2.Fail("CANCELLED", "车辆已变化，已丢弃结果")
        return when (r) {
            is GatewayQueryResult.Ok -> {
                val d = TripDetail.parseDetail(r.data ?: org.json.JSONObject())
                if (d.result == dev.lynkco.probe.domain.model.TripDetailResult.QUERY_FAILED) TripDetailResult2.Fail("QUERY_FAILED", "行程详情查询失败")
                else { cache.put(key, d); TripDetailResult2.Ok(d) }
            }
            is GatewayQueryResult.Fail -> TripDetailResult2.Fail(r.code, r.hint)
        }
    }
}