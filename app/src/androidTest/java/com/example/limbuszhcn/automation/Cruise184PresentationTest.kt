package com.example.limbuszhcn.automation

import android.graphics.Bitmap
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.example.limbuszhcn.ui.theme.LimbusZhCNTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

class Cruise184PresentationTest {
    @get:Rule val compose=createComposeRule()
    @Test fun firstTeamAndNameChoicesHaveUsableLayout() {
        check(android.os.Build.HARDWARE in setOf("ranchu","goldfish"))
        var stage by mutableIntStateOf(0)
        var selected by mutableStateOf(emptyList<FormationNamePart>())
        fun sample(id:String,name:String,size:Int):AutomationProfile {
            val code=FormationCode.write(Formation("bitset-553",(1..12).map{FormationMember(it,10000+it*100+1,if(it<=size)it else 0,List(5){0})}))
            return AutomationProfile(id,name,AalcImportKind.Team,0L,org.json.JSONObject().put("team_code",code).put("use_team_code",true).put("_gameFormationId",id.toInt()),emptyList())
        }
        val samples=listOf(sample("0","流血 · 呼吸",6),sample("1","良秀",1),sample("2","沉沦 · 浮士德",12))
        val catalog=FormationNameCatalog(2," · ",listOf(FormationNameGroup(0,"罪人",listOf(
            FormationNameChoice(FormationNamePart(0,101),"李箱"),FormationNameChoice(FormationNamePart(0,102),"浮士德"),
            FormationNameChoice(FormationNamePart(0,103),"唐吉诃德")))))
        compose.setContent {LimbusZhCNTheme {Surface(color=MaterialTheme.colorScheme.background) {BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
            if(stage==0)CruiseLibraryPage(CruiseLibraryIndex.empty,null,true,maxWidth>=840.dp&&maxWidth>maxHeight,
                canImport=true,importing=null,onSelect={},onDelete={},onImport={},onFile={},onCode={},onExport={},onEdit={},
                onGameSync={stage=1},onGameRefresh={},onClear={},onRemark={})
            else if(stage==2)CruiseLibraryPage(CruiseLibraryIndex.build(samples),"0",true,maxWidth>=840.dp&&maxWidth>maxHeight,
                canImport=true,importing=null,onSelect={},onDelete={},onImport={},onFile={},onCode={},onExport={},onEdit={},
                onGameSync={},onGameRefresh={},onClear={},onRemark={})
            else if(stage==3)com.example.limbuszhcn.BybusDialog({stage=2},
                title={Text("确认导入")},text={
                    val result=AalcImportResult(AalcImportKind.Team,samples[0].configuration,emptyList(),1)
                    CruiseImportPreview(result,AalcTeamTemplate.preparePreview(result))
                },
                confirmButton={TextButton({stage=2}){Text("导入")}},dismissButton={TextButton({stage=2}){Text("取消")}})
            else Column(Modifier.fillMaxWidth().padding(16.dp)) {
                CruiseStartSteps(false,true,{},{},{})
                Spacer(Modifier.height(16.dp))
                CruisePanel {CruiseNameChoices(catalog,selected){selected=it}}
            }
        }}}}
        fun capture(name:String) {
            val context=InstrumentationRegistry.getInstrumentation().targetContext
            val file=File(context.getExternalFilesDir(null),"cruise184/$name.png").apply{parentFile!!.mkdirs()}
            if(name=="import-preview")Thread.sleep(400) // Android window animation is outside Compose's test clock.
            val bitmap=if(name=="import-preview")InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
                else compose.onRoot().captureToImage().asAndroidBitmap()
            file.outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
        }
        compose.onNodeWithText("从游戏同步，或新建第一支队伍。").assertIsDisplayed()
        compose.onNodeWithText("游戏内第 1 队").assertDoesNotExist()
        compose.onNodeWithText("导入").assertIsDisplayed();capture("empty-library")
        compose.onNodeWithText("同步").performClick()
        compose.onNodeWithText("开始巡航").assertIsNotEnabled()
        capture("start-steps")
        listOf("选择队伍","配置任务","开始巡航").forEach {label->
            compose.onNodeWithText(label,useUnmergedTree=true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) {action->
                val layouts=mutableListOf<TextLayoutResult>();action(layouts)
                assertTrue(label+layouts.joinToString{"lines=${it.lineCount} width=${it.didOverflowWidth} height=${it.didOverflowHeight} size=${it.size}"},layouts.isNotEmpty()&&layouts.all{it.lineCount==1&&!it.hasVisualOverflow})
            }
        }
        compose.onNodeWithText("李箱").performClick();compose.onNodeWithText("浮士德").performClick()
        assertEquals(2,selected.size)
        compose.onNodeWithText("唐吉诃德").assertIsNotEnabled()
        compose.onNodeWithText("李箱 · 浮士德").assertIsDisplayed();capture("name-choices")
        compose.runOnIdle{stage=2}
        compose.onNodeWithText("流血 · 呼吸").assertIsDisplayed()
        compose.onNodeWithContentDescription("导出流血 · 呼吸").assertIsDisplayed()
        capture("team-library")
        compose.runOnIdle{stage=3}
        compose.onNodeWithText("6 人编队").assertIsDisplayed();capture("import-preview")
    }
}
