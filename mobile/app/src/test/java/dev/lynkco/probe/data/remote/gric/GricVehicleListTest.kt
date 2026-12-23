package dev.lynkco.probe.data.remote.gric

import dev.lynkco.probe.core.common.LynkCoErrorKind
import dev.lynkco.probe.core.common.LynkCoResult
import dev.lynkco.probe.core.network.HttpRequest
import dev.lynkco.probe.core.network.HttpResponse
import dev.lynkco.probe.core.network.HttpTransport
import dev.lynkco.probe.domain.model.LynkCoVehicle
import dev.lynkco.probe.domain.model.PhoneVehicleListResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GricVehicleListTest {
    private class Q(var n: Int = 0) : HttpTransport {
        val seen = ArrayList<HttpRequest>()
        override fun execute(request: HttpRequest): HttpResponse {
            seen += request
            n++
            return when (n) {
                1 -> HttpResponse(200, "{\"code\":\"0\",\"data\":{\"accessCode\":\"ac-1\"}}")
                2 -> HttpResponse(200, "{\"code\":\"0\",\"data\":{\"token\":\"jwt-1\"}}")
                else -> HttpResponse(200, "{\"code\":\"0\",\"data\":[{\"vin\":\"lsvaa4187n2188881\",\"seriesName\":\"X300\",\"defaultCarFlag\":true},{\"vin\":\"LSVAA4187N2188882\",\"seriesName\":\"X300\"}]}")
            }
        }
    }

    private val gricSecrets = GricSecrets(gricSecret = "svg", lynkcoAppsecret = "", appId = "app", appVersion = "4.2.6")
    private val appSecrets = dev.lynkco.probe.data.remote.lynkco.LynkCoSecrets("k", "s", "c", "lc")

    @Test fun phoneListUsesAccessCodeThenJwtThenFavoriteVehicles() = runBlocking {
        val q = Q()
        val api = GricApi(secrets = { gricSecrets }, transport = q, appSecrets = { appSecrets }, phoneListMode = true)
        val ac = api.getAccessCode("tok")
        assertTrue(ac is LynkCoResult.Ok)
        assertEquals("ac-1", (ac as LynkCoResult.Ok).value)
        assertTrue(q.seen[0].url.contains("access-code"))
        assertEquals("", q.seen[0].headers["appsecret"])
        val jwt = api.getGricJwt(ac.value, "dev-1")
        assertTrue(jwt is LynkCoResult.Ok)
        val list = api.phoneFavoriteVehicles((jwt as LynkCoResult.Ok).value, "dev-1")
        assertTrue(list is LynkCoResult.Ok)
        val res = (list as LynkCoResult.Ok).value as PhoneVehicleListResult.Ok
        assertEquals(2, res.vehicles.size)
        assertEquals("LSVAA4187N2188881", res.vehicles[0].vin)
        assertTrue(res.vehicles[0].isDefault)
        assertTrue(q.seen[2].url.contains("favorite-vehicles"))
    }

    @Test fun missingPhoneConfigStopsBeforeTransport() = runBlocking {
        val q = Q()
        val api = GricApi(secrets = { null }, transport = q, phoneListMode = true)
        val r = api.getAccessCode("tok")
        assertTrue(r is LynkCoResult.Err)
        assertEquals(LynkCoErrorKind.INPUT, (r as LynkCoResult.Err).error.kind)
        assertEquals(0, q.seen.size)
    }

    @Test fun missingWatchBindingFieldsStillAllowsPhoneList() = runBlocking {
        val q = Q()
        val api = GricApi(secrets = { gricSecrets.copy(vehicleAesKey = "", vehicleAesIv = "") }, transport = q,
            appSecrets = { appSecrets }, phoneListMode = true)
        val ac = api.getAccessCode("tok") as LynkCoResult.Ok
        val jwt = api.getGricJwt(ac.value, "dev-1") as LynkCoResult.Ok
        val listed = api.phoneFavoriteVehicles(jwt.value, "dev-1")
        assertTrue(listed is LynkCoResult.Ok)
    }

    @Test fun watchPathStillRequiresLynkcoAppsecret() = runBlocking {
        val q = Q()
        val api = GricApi(secrets = { gricSecrets }, transport = q, appSecrets = { appSecrets })
        val r = api.getAccessCode("tok")
        assertTrue(r is LynkCoResult.Err)
        assertEquals(LynkCoErrorKind.INPUT, (r as LynkCoResult.Err).error.kind)
    }
}
