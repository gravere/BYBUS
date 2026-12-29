package com.example.limbuszhcn

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.example.limbuszhcn.mods.*
import com.example.limbuszhcn.ui.theme.LimbusZhCNTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

class ModCardDeviceTest {
    @get:Rule val ui=createComposeRule()
    private val long="旧剧场特别档案 资料室调查员 (10901) → 雨夜归来的巡航使者 · 追加动作、语音与立绘 Ver.2.6"
    private val latin="abcDEF_".repeat(12)+"ULTRA_Final_2026"
    private val code="abcdef01".repeat(8)
    private fun sample(name:String,enabled:Boolean)=ModStore.Package(code,name,
        listOf(ModStore.Asset(ModStore.Kind.TEXT,"人格名称","no-file.txt","0".repeat(64),532442)),
        enabled=enabled,format="Mod Spec 2")
    private fun checkName(expected:String) {
        val layout=mutableListOf<TextLayoutResult>()
        ui.onNodeWithTag("mod-name-$code",useUnmergedTree=true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult){it(layout)}
        assertEquals(expected,layout.single().layoutInput.text.text)
        assertFalse("Name clipped",layout.single().hasVisualOverflow)
        assertEquals(expected.length,layout.single().getLineEnd(layout.single().lineCount-1))
    }
    @Test fun fullNamesSurviveFontScaleAndExpansionAndControlsAreIndependent(){
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        var width by mutableIntStateOf(304)
        var size by mutableFloatStateOf(1f)
        var title by mutableStateOf(long)
        var expanded by mutableStateOf(false)
        var toggles=0
        var moves=0
        ui.setContent {LimbusZhCNTheme {
            val local=LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(local.density,size)) {
                Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())){
                    Box(Modifier.widthIn(max=width.dp).fillMaxWidth().padding(8.dp)){
                        val mod=remember(title){sample(title,true)}
                        ModCard(mod,1,2,false,expanded,ModCategory.All,
                            remember{ModStore(File(context.cacheDir,"empty-card-test").toPath())},
                            remember{ListeningRoom()},{expanded=!expanded},{},{},{toggles++},{moves+=it},
                            {error("unexpected export")},{error("unexpected removal")},overlaps=2,sameName=true)
                    }
                }
            }
        }}
        for(name in listOf(long,latin,"廻る歯車🛠️".repeat(26),"A".repeat(300))){
            for(pair in listOf(276 to 1f,312 to 1.45f,346 to 1.85f,560 to 1f)){
                ui.runOnIdle{title=name;width=pair.first;size=pair.second}
                ui.waitForIdle()
                checkName(name)
            }
        }
        ui.runOnIdle{title=long;size=1.15f;width=336}
        ui.onNodeWithText("已选用").assertExists()
        ui.onNodeWithText("有 2 处资源与其他已选模组重叠").assertExists()
        ui.onNodeWithText("abcdef01",substring=true).assertExists()
        ui.onNodeWithText("管理").performScrollTo().performClick()
        ui.onNodeWithText("上移").performScrollTo().performClick()
        assertEquals(-1,moves)
        checkName(long)
        ui.onNodeWithText("收起").performScrollTo().performClick()
        ui.runOnIdle {assertFalse(expanded);assertEquals(0,toggles)}
        ui.onNodeWithContentDescription(long).performScrollTo().performClick()
        ui.runOnIdle {assertFalse(expanded);assertEquals(1,toggles)}
    }

    @Test fun aReplacementBreakRespectsTheNameAndRetainsTheExactText() {
        var name by mutableStateOf("特别事务所代表 管理员 (10028) → 测试角色 (Sample)")
        val tag="test-title"
        var scale by mutableFloatStateOf(1f)
        ui.setContent { LimbusZhCNTheme {
            val local=LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(local.density,scale)) {
                Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                    Box(Modifier.widthIn(max=276.dp).fillMaxWidth()){
                        ModCardTitle(name,Modifier.fillMaxWidth().testTag(tag))
                    }
                }
            }
        }}
        val titles=listOf(name,"城南调查事务所代理 管理员 （10028） ⇒ 巡航向导","甲 → 乙")
        for(fontScale in listOf(1f,1.45f,1.85f))for(value in titles) {
            ui.runOnIdle {name=value;scale=fontScale}
            val lines=mutableListOf<TextLayoutResult>()
            ui.onNodeWithTag(tag,useUnmergedTree=true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult){it(lines)}
            val r=lines.single()
            assertEquals(value,r.layoutInput.text.text)
            assertFalse(r.hasVisualOverflow)
            if(value.length<10)assertEquals(1,r.lineCount) else {
                val starts=(1 until r.lineCount).map {r.getLineStart(it)}
                if(fontScale==1f)assertEquals(value,2,r.lineCount)
                assertTrue("$value, starts $starts",starts.any{value[it] in "→⇒（("})
                if(fontScale==1f || (fontScale==1.45f && value==titles.first()))
                    assertTrue(value[starts.first()] in "→⇒（(")
                assertEquals(value.length,r.getLineEnd(r.lineCount-1))
                repeat(r.lineCount){assertFalse(r.isLineEllipsized(it))}
            }
        }
    }

    @Test fun previewLabelsAndCountsAreReachableInTwoRowsAtMost(){
        val counts=linkedMapOf(ModStore.Kind.PORTRAIT to 4, ModStore.Kind.FRAME to 149,
            ModStore.Kind.SPINE to 2, ModStore.Kind.VOICE to 56, ModStore.Kind.FX to 20, ModStore.Kind.WAVE to 2)
        var chosen by mutableStateOf(ModStore.Kind.PORTRAIT)
        var size by mutableFloatStateOf(1f)
        var total by mutableIntStateOf(4)
        ui.setContent { LimbusZhCNTheme {
            val local=LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(local.density,size)) {
                Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())) {
                    Box(Modifier.widthIn(max=284.dp).fillMaxWidth()){
                        SampleTypes(counts.entries.take(total).associate{it.key to it.value},chosen){chosen=it}
                    }
                }
            }
        }}
        for(n in 1..6)for(scale in listOf(1f,1.7f)){
            ui.runOnIdle{size=scale;total=n}
            ui.waitForIdle()
            val rows=mutableMapOf<Int,Int>()
            for(kind in counts.keys.take(n)) {
                val key="sample-${kind.name}"
                val tab=ui.onNodeWithTag(key)
                tab.assertIsDisplayed().performClick()
                ui.runOnIdle {assertEquals(kind,chosen)}
                val area=tab.fetchSemanticsNode().boundsInRoot
                val adjacent=rows.put(area.top.toInt(),area.height.toInt())
                if(adjacent!=null)assertEquals("uneven tab row",adjacent,area.height.toInt())
                val label=if(kind==ModStore.Kind.SPINE)"待机动画" else kind.label
                val text=mutableListOf<TextLayoutResult>()
                ui.onNode(hasText(label,substring=true) and hasAnyAncestor(hasTestTag(key)),useUnmergedTree=true)
                    .assertIsDisplayed()
                    .performSemanticsAction(SemanticsActions.GetTextLayoutResult){it(text)}
                val r=text.single()
                assertEquals("$label ${counts.getValue(kind)}",r.layoutInput.text.text.replace('\n',' '))
                val sizes="$kind $scale ${r.size} $area ${r.layoutInput.constraints}"
                assertTrue(sizes,r.size.width<=area.width+1 && r.size.height<=area.height+1)
                assertEquals(sizes,r.layoutInput.text.length,r.getLineEnd(r.lineCount-1))
                if(label.length==4 && r.lineCount==3)assertEquals(sizes,2,r.getLineStart(1))
                repeat(r.lineCount){ i->
                    val bounds="$sizes line $i, ${r.getLineLeft(i)} to ${r.getLineRight(i)}"
                    assertFalse(bounds,r.isLineEllipsized(i))
                    assertTrue(bounds,r.getLineRight(i)<=r.size.width+1f && r.getLineLeft(i)>=-1f)
                    assertTrue(bounds,r.getLineBottom(i)<=r.size.height+1f)
                }
            }
            assertTrue("$rows",rows.size<=2)
        }
    }

    @Test fun everyCategoryIsReachableWithoutClippedLabels(){
        var category by mutableStateOf(ModCategory.All)
        val rows=(1..16).map{sample("标题$it",false)}
        ui.setContent {LimbusZhCNTheme {
            Box(Modifier.fillMaxWidth().safeDrawingPadding().padding(16.dp)){
                ModCategories(rows,category){category=it}
            }
        }}
        for(c in ModCategory.entries){
            val key="category-${c.name}"
            ui.onNodeWithTag(key).performScrollTo().performClick()
            ui.waitForIdle()
            ui.runOnIdle{assertEquals(c,category)}
            // A single-line Compose layout can retain the full constraint width for
            // its paragraph even when the measured label is only two characters.
            // Check the rendered run, each glyph and the clipped viewport together.
            fun checkRun(value:String):androidx.compose.ui.geometry.Rect {
                val text=mutableListOf<TextLayoutResult>()
                val item=ui.onNode(hasText(value) and hasAnyAncestor(hasTestTag(key)),useUnmergedTree=true)
                item.assertIsDisplayed().performSemanticsAction(SemanticsActions.GetTextLayoutResult){it(text)}
                val r=text.single()
                val node=item.fetchSemanticsNode()
                val viewport=node.boundsInRoot
                val visible="$c $value, bounds=$viewport, size=${r.size}, paragraph=${r.multiParagraph.width}, " +
                    "run=${r.getLineLeft(0)}..${r.getLineRight(0)}"
                assertEquals(visible,value,r.layoutInput.text.text)
                assertEquals(visible,1,r.lineCount)
                assertEquals(visible,value.length,r.getLineEnd(0))
                assertFalse(visible,r.isLineEllipsized(0))
                assertTrue(visible,viewport.width+1f>=node.size.width && viewport.height+1f>=node.size.height)
                assertTrue(visible,r.getLineLeft(0)>=-1f && r.getLineRight(0)<=r.size.width+1f)
                for(i in value.indices){
                    val box=r.getBoundingBox(i)
                    assertTrue(visible,box.left>=-1f && box.right<=r.size.width+1f && box.width>0)
                    assertTrue(visible,box.top>=-1f && box.bottom<=r.size.height+1f)
                }
                android.util.Log.i("BybusGuideTest",visible)
                return viewport
            }
            val left=checkRun(c.caption)
            val right=checkRun(rows.count(c::includes).toString())
            assertTrue("$c $left, $right",left.right<=right.left || left.bottom<=right.top)
        }
    }
}
