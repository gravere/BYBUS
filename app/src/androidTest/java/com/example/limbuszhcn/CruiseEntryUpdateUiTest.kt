package com.example.limbuszhcn

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.example.limbuszhcn.automation.CruisePlanSettings
import com.example.limbuszhcn.automation.CruiseStartDialog
import com.example.limbuszhcn.container.ContainerStatus
import com.example.limbuszhcn.ui.theme.LimbusZhCNTheme
import com.example.limbuszhcn.update.GameChannelCheck
import com.example.limbuszhcn.update.GameOffer
import com.example.limbuszhcn.update.GameRelease
import com.example.limbuszhcn.update.IndependentArchive
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class CruiseEntryUpdateUiTest {
    @get:Rule val ui=createComposeRule()

    @Test fun gameOnlyDoesNotStartOrCancelAndTheGamePanelDoesNotOfferIt() {
        var ticket by mutableStateOf(true)
        var game=0
        var cruise=0
        var cancelled=0
        val plan=CruisePlanSettings(mirror=true,missions=true,rewardsBeforeMirror=true)
        ui.setContent {
            LimbusZhCNTheme {
                CruiseStartDialog(plan,null,null,{cancelled++},{cruise++},
                    gameOnly=if(ticket)({game++;ticket=false}) else null)
            }
        }
        ui.onNodeWithText("只进游戏，本次不巡航").performScrollTo().performClick()
        ui.onNodeWithText("只进游戏，本次不巡航").assertDoesNotExist()
        ui.onNodeWithText("确认开始").assertIsDisplayed()
        ui.runOnIdle { assertEquals(1,game);assertEquals(0,cruise);assertEquals(0,cancelled) }
        ui.onNodeWithText("取消").performClick()
        ui.runOnIdle {assertEquals(1,cancelled);assertEquals(0,cruise)}
    }

    @Test fun webFallbackNeverDownloadsOrInstallsWithoutTheUser() {
        val web=IndependentArchive("1.122.1","1259495671")
        val state=LauncherUiState(container=ContainerStatus(true,true,"ready",importedVersionCode=514,importSource="independent"),
            independent=true,installedVersionName="1.122.0",installedVersion=514,
            alternateGame=web,onlineIssue="直连渠道尚未同步")
        var page:String?=null
        var importer=0
        ui.setContent {
            LimbusZhCNTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    GameUpdatesPane(state,{},{},{page=it},{},{},{error("unexpected install")},{},
                        onImportPrivate={importer++},onDownloadIndependent={error("unexpected download")})
                }
            }
        }
        ui.runOnIdle {assertNull(page);assertEquals(0,importer)}
        ui.onNodeWithText("打开原包下载页").performScrollTo().performClick()
        ui.runOnIdle {assertEquals(web.page,page);assertEquals(0,importer)}
        ui.onNodeWithText("导入已下载的 XAPK").performScrollTo().performClick()
        ui.runOnIdle {assertEquals(1,importer)}
    }

    @Test fun missingDesktopAllowsAnIndependentCheckButNotAnOutdatedDownload(){
        val old=GameOffer(514,"1.122.0",12340,true)
        val release=GameRelease("1.122.1","Google Play")
        var result by mutableStateOf<GameChannelCheck?>(null)
        var attempts=0
        var download=0
        ui.setContent {
            LimbusZhCNTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    GameUpdatesPane(LauncherUiState(container=ContainerStatus(true,false,"ready"),onlineGame=result),
                        {},{},{},{},{},{},{},onCheckIndependent={
                            attempts++
                            val offer=if(attempts==1)old else old.copy(code=517,name="1.122.1")
                            result=GameChannelCheck(offer,offer,published=release)
                        },onDownloadIndependent={download++})
                }
            }
        }
        ui.onNodeWithText("查找原版安装包").performScrollTo().performClick()
        ui.onNodeWithText("Google Play 已列出 1.122.1",substring=true).performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("完整下载 ·",substring=true).assertDoesNotExist()
        ui.onNodeWithText("重新检查").performScrollTo().performClick()
        ui.onNodeWithText("完整下载 ·",substring=true).performScrollTo().performClick()
        ui.runOnIdle {assertEquals(2,attempts);assertEquals(1,download)}
    }
}
