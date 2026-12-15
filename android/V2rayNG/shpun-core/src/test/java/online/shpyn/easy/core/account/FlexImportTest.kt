package online.shpyn.easy.core.account

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import online.shpyn.easy.core.slots.SlotId

class FlexImportTest {
    private val grant = "A".repeat(43)
    private val id = "0b1c2d3e-4f50-4a61-8b72-93a4b5c6d7e8"

    @Test fun grantNeedsTokenAndShortLife() {
        assertEquals(grant, FlexImport.parseGrant("""{"grant":"$grant","expiresIn":60}"""))
        assertNull(FlexImport.parseGrant("""{"grant":"$grant","expiresIn":61}"""))
        assertNull(FlexImport.parseGrant("""{"grant":"$grant","expiresIn":0}"""))
        assertNull(FlexImport.parseGrant("""{"grant":"short","expiresIn":60}"""))
        assertNull(FlexImport.parseGrant("""{"expiresIn":60}"""))
        assertNull(FlexImport.parseGrant("not json"))
    }

    @Test fun addedNeedsUuidAndBoolean() {
        assertEquals(FlexImport.Added(id, false), FlexImport.parseAdded("""{"bundleId":"$id","active":false}"""))
        assertEquals(FlexImport.Added(id, true), FlexImport.parseAdded("""{"bundleId":"${id.uppercase()}","active":true}"""))
        assertNull(FlexImport.parseAdded("""{"bundleId":"$id","active":"true"}"""))
        assertNull(FlexImport.parseAdded("""{"bundleId":"$id"}"""))
        assertNull(FlexImport.parseAdded("""{"bundleId":"x","active":true}"""))
    }

    @Test fun failuresMapToActions() {
        assertEquals(FlexImport.Redeem.EXPIRED, FlexImport.redeemFailure(409, """{"error":"import_expired"}"""))
        assertEquals(FlexImport.Redeem.CHANGED, FlexImport.redeemFailure(409, """{"error":"device_changed"}"""))
        assertEquals(FlexImport.Redeem.CHANGED, FlexImport.redeemFailure(401, ""))
        assertEquals(FlexImport.Redeem.REFUSED, FlexImport.redeemFailure(404, """{"error":"unavailable"}"""))
        assertEquals(FlexImport.Redeem.REFUSED, FlexImport.redeemFailure(400, ""))
        assertEquals(FlexImport.Redeem.UNKNOWN, FlexImport.redeemFailure(null, ""))
        assertEquals(FlexImport.Redeem.UNKNOWN, FlexImport.redeemFailure(503, ""))
        assertEquals(FlexImport.Redeem.UNKNOWN, FlexImport.redeemFailure(429, ""))
    }

    @Test fun successRequiresBothSelectedSlots() {
        val pair = SlotId.entries.associateWith { it.name }
        val first = SlotId.entries.first()
        assertEquals(true, FlexImport.saved(pair, pair))
        assertEquals(false, FlexImport.saved(pair, emptyMap()))
        assertEquals(false, FlexImport.saved(pair, pair + (first to "another")))
        assertEquals(false, FlexImport.saved(pair - first, pair))
        assertEquals(false, FlexImport.saved(pair, pair - first))
    }
}
