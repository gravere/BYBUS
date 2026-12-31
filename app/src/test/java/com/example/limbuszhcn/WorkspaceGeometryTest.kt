package com.example.limbuszhcn

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs
import kotlin.math.roundToInt

class WorkspaceGeometryTest {
    @Test fun aSingleCoordinateSpaceAcrossWindowSizes() {
        for(w in listOf(250,280,320,340,360,390,412,480,580,600,650,810,900,1256,1900))
            for(h in listOf(175,300,380,582,752,880))
                for(font in listOf(1f,1.15f,1.45f,1.9f)){
                    val ui=WorkspaceGeometry.forWindow(w.toFloat(),h.toFloat(),font)
                    assertTrue(ui.width<=w && ui.width>2*ui.margin)
                    assertTrue(ui.scale in .92f..1f)
                    if(font>1.1f)assertEquals(1f,ui.scale,0f)
                    for(density in listOf(1.5f,2.625f,4f))for((bw,bh) in listOf(1280 to 576,1280 to 720,1200 to 900,1242 to 572)){
                        val width=((ui.width-2*ui.margin)*density).roundToInt()
                        val height=(h*density).roundToInt()
                        val fit=PlayerFit.measure(width,height,density*ui.scale,font,bw,bh)
                        assertTrue(fit.width in 1..width && fit.height in 1..height)
                        assertTrue(abs(fit.width.toDouble()*bh/bw-fit.height)<=1)
                        if(fit.sideBySide)assertTrue(width-fit.width-fit.gutter>=density*ui.scale*277)
                        else assertTrue(fit.height<height-48*density*ui.scale)
                    }
                }
    }

    @Test fun embeddedSurfaceStaysInStreamPixelsAndTouchRoundTripsAfterResize() {
        val boxes=listOf(1328 to 598,1260 to 2800,2800 to 1260,800 to 360,1584 to 713,640 to 288,1328 to 598)
        for((sw,sh) in listOf(1280 to 576,1280 to 720,1242 to 572)) {
            for((w,h) in boxes){
                val fit=VideoProjection(sw,sh,w,h)
                assertEquals(w.toFloat(),sw*fit.scale+fit.left*2,.001f)
                assertEquals(h.toFloat(),sh*fit.scale+fit.top*2,.001f)
                assertTrue(abs(fit.left)<.001f || abs(fit.top)<.001f)
                assertTrue(fit.left>=-.001f && fit.top>=-.001f)
                if(fit.top>=1)assertFalse(fit.contains(w*.5f,0f))
                if(fit.left>=1)assertFalse(fit.contains(0f,h*.5f))
                for((x,y) in listOf(0f to 0f,sw*.5f to sh*.5f,(sw-1f) to (sh-1f))){
                    val screenX=fit.left+x*fit.scale
                    val screenY=fit.top+y*fit.scale
                    assertTrue(fit.contains(screenX,screenY))
                    assertEquals(x,fit.streamX(screenX),.001f)
                    assertEquals(y,fit.streamY(screenY),.001f)
                }
            }
        }
    }

    @Test fun largePhoneFillsTheUsableWidthAndTabletReservesAReadablePanel() {
        val handset=PlayerFit.measure(1328,2400,4f,1f,1280,576)
        assertFalse(handset.sideBySide)
        assertEquals(1328,handset.width)
        assertEquals(598,handset.height)
        val tablet=PlayerFit.measure(1590,810,1.5f,1.45f,1280,576)
        assertTrue(tablet.sideBySide)
        assertTrue(tablet.width in 850..990)
        assertTrue(1590-tablet.width-tablet.gutter>=470)
    }

    @Test fun threeByTwoTabletGivesTheGameItsSpareWidthWithoutStretching() {
        val ui=WorkspaceGeometry.forWindow(1238f,776f,1f)
        assertTrue(ui.ticketScale in 1.3f..1.4f && ui.panelScale>1f)
        val span=((ui.width-2*ui.margin)*2.5f).roundToInt()
        val game=PlayerFit.measure(span,1640,2.5f,1f,3096,2064)
        assertTrue(game.sideBySide && game.width>=2000)
        assertTrue(abs(game.width*2.0/3-game.height)<=1)
        assertTrue(span-game.width-game.gutter>=800)
        val dock=SplitDeckFit.measure(1238f,826f,1f,3096,2064)
        assertTrue(dock.left>=820 && dock.right>=340)
        assertTrue(dock.height-2*dock.edge-dock.screen-dock.gap-2*dock.row-18 in 0f..64f)
        for ((w,h) in listOf(390f to 822f, 822f to 390f, 630f to 700f)) {
            val phone=WorkspaceGeometry.forWindow(w,h,1f)
            assertEquals(1f,phone.ticketScale,0f)
            assertEquals(1f,phone.panelScale,0f)
        }
    }
}
