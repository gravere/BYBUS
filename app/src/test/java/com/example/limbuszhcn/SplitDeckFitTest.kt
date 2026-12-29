package com.example.limbuszhcn

import org.junit.Assert.*
import org.junit.Test

class SplitDeckFitTest {
    @Test fun phoneTabletAndWideDisplaysKeepBothRowsInsideTheWindow() {
        for ((w,h) in listOf(580 to 300,600 to 320,640 to 320,720 to 360,768 to 358,
            800 to 360,852 to 392,1024 to 600,1280 to 800,1366 to 768)) {
            for(font in listOf(1f,1.15f,1.3f,1.6f,2f))for((sw,sh)in listOf(1280 to 576,1280 to 720,1024 to 600)){
                val f=SplitDeckFit.measure(w.toFloat(),h.toFloat(),font,sw,sh)
                assertEquals(w.toFloat(),f.left+f.gutter+f.right+2*f.edge,.01f)
                assertTrue(f.right>=250)
                assertTrue(f.row>=48f)
                assertTrue(f.screen+f.gap+2*f.row+18+2*f.edge<=h+.01f)
                if(font>1.24f)assertTrue(f.compact)
                if(w>=720 && h>=360)assertEquals(f.left*sh/sw,f.screen,.01f)
            }
        }
    }
    @Test fun resizingDoesNotLoseToolbarOrChangeTheSourceRatio() {
        for ((w,h) in listOf(776 to 360,800 to 360,1280 to 800)) {
            var previous=0f
            for(i in -1..21) {
                val fit=SplitDeckFit.measure(w.toFloat(),h.toFloat(),1f,1280,576,i/10f)
                assertTrue(fit.left>=previous)
                assertTrue(fit.left>=324)
                assertTrue(fit.right>=286)
                assertEquals(fit.left*576/1280,fit.screen,.01f)
                assertEquals(w.toFloat(),fit.left+fit.gutter+fit.right+2*fit.edge,.01f)
                assertTrue(fit.screen+fit.gap+2*fit.row+18+2*fit.edge<=h+.01f)
                previous=fit.left
            }
        }
    }
    @Test fun livePhonePreservesTheVideoRatioAndHasNoTinyTapTargets(){
        val f=SplitDeckFit.measure(800f,360f,1f,1280,576)
        assertEquals(f.left*576/1280,f.screen,.01f)
        assertTrue(f.left in 430f..460f)
        assertTrue(f.right in 310f..345f)
        assertFalse(f.compact)
        assertTrue((f.left-14-15)/6>=48)
        assertTrue((f.left-14-20)/5.94f>=48)
    }
}
