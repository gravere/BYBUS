package com.example.limbuszhcn.mods
import org.junit.Test
import org.junit.Assert.*
class ModEffectsReceiptTest {
    @Test fun sixNumberLegacyReceiptDoesNotClaimExactSuccess(){assertTrue(ModEffectsReceipt.valid("1,2,3,4,5,6"));assertNull(ModEffectsReceipt.exactStatus("1,2,3,4,5,6"))}
    @Test fun zeroRejectsWithUnseenNodesIsWaitingNotSuccess(){assertTrue(ModEffectsReceipt.exactStatus("1,2,1,0,0,0,46,1,0,0")!!.contains("等待其余场景"))}
    @Test fun everyObservedParameterStillDoesNotProvePixelsOrPackage(){assertTrue(ModEffectsReceipt.exactStatus("1,46,46,0,0,0,46,46,0,0")!!.contains("仍需场景核对"))}
    @Test fun rejectedNodeAndPendingRollbackAreExplicit(){assertTrue(ModEffectsReceipt.exactStatus("1,2,1,0,0,0,46,1,1,0")!!.contains("不完整"));assertTrue(ModEffectsReceipt.exactStatus("0,0,0,0,0,0,0,0,0,1")!!.contains("不能确认已关闭"))}
    @Test fun exactEvidenceCannotBeRestampedOntoAnotherSelection(){
        val p="1,2,1,0,0,0,46,1,0,0"
        assertNull(ModEffectsReceipt.currentPayload(p,"b:2"))
        assertNull(ModEffectsReceipt.currentPayload("a:1|$p","b:2"))
        assertEquals(p,ModEffectsReceipt.currentPayload("b:2|$p","b:2"))
    }
    @Test fun malformedOrContradictoryReceiptsReject(){for(w in listOf("1,2,3","1,2,3,4,5,6,1,2,0,0","1,2,3,4,5,6,1,0,2,0","1,2,3,4,5,6,1,0,-1,0"))assertFalse(w,ModEffectsReceipt.valid(w))}
}
