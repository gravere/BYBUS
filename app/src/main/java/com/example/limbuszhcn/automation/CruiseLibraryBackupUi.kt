package com.example.limbuszhcn.automation

import com.example.limbuszhcn.guideTarget

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.BybusDialog
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private fun Context.librarySnapshot(store:AutomationStore)=CruiseLibraryBackup.capture(
    store,CruisePresetSelection.load(this),HelmDefaults.read(this))

private fun Context.restoreTeams(store:AutomationStore,backup:CruiseLibraryBackup.Snapshot) {
    val prefs=CruiseSettings(this).preferences
    val previous=CruisePresetSelection.load(this)
    val previousHelm=prefs.getString(HelmDefaults.KEY,null)
    store.replaceLibrary(backup.library,backup.presets) {
        if(!CruisePresetSelection.stage(prefs,backup.draft)
                .putString(HelmDefaults.KEY,backup.helm?.json()?.toString()).commit()) {
            CruisePresetSelection.stage(prefs,previous).putString(HelmDefaults.KEY,previousHelm).commit()
            error("无法保存设置，请检查可用空间")
        }
    }
}

/** Keep both file pickers registered while the pager or host activity is recreated. */
@Composable internal fun LibraryBackupPicker(
    store:AutomationStore,count:Int,enabled:Boolean,choose:Boolean,dismiss:()->Unit,
    onBusy:(Boolean)->Unit,onError:(String)->Unit,onSaved:(String)->Unit,refresh:suspend ()->Unit
) {
    val app=LocalContext.current.applicationContext
    val scope=rememberCoroutineScope()
    var preview by remember {mutableStateOf<CruiseLibraryBackup.Snapshot?>(null)}
    fun run(success:String?,block:()->Unit) {
        if(!enabled){onError("请先结束当前巡航或等待操作完成");return}
        onBusy(true)
        scope.launch {
            try {
                withContext(Dispatchers.IO){block()}
                if(success!=null)onSaved(success)
            } catch(e:Exception) {
                onError(if(e is IllegalArgumentException)e.message?:"无法读取队伍备份" else "无法读写备份，请检查文件和存储空间")
            } finally {onBusy(false)}
        }
    }
    val export=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")){uri->
        if(uri!=null)run("队伍备份已保存"){
            val bytes=CruiseLibraryBackup.encode(app.librarySnapshot(store))
            // Check that what we are about to hand out can actually be restored.
            CruiseLibraryBackup.decode(store,bytes)
            requireNotNull(app.contentResolver.openOutputStream(uri,"wt")){"无法写入所选文件"}.use{it.write(bytes)}
        }
    }
    val restore=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null && enabled) {
            onBusy(true)
            scope.launch {
                try {
                    preview=withContext(Dispatchers.IO) {
                        requireNotNull(app.contentResolver.openInputStream(uri)){"无法读取备份"}.use{
                            CruiseLibraryBackup.decode(store,CruiseLibraryBackup.read(it))
                        }
                    }
                } catch(e:Exception) {
                    onError(if(e is IllegalArgumentException)e.message?:"备份无效" else "无法读取备份，原队伍已保留")
                } finally {onBusy(false)}
            }
        }
    }
    if(choose)LibraryBackupOptions(count,enabled,dismiss,{
        dismiss()
        export.launch("BYBUS-队伍-"+LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))+".bybus")
    },{dismiss();restore.launch(arrayOf("*/*"))})
    preview?.let{backup->
        BybusDialog(guide="backup", onDismissRequest={preview=null},title={Text("还原本地备份")},text={
            Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
                Surface(shape=RoundedCornerShape(16.dp),color=C.AccentSoft) {
                    Row(Modifier.fillMaxWidth().padding(16.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                        CruiseGlyph(CruiseIcon.Crew,C.Accent)
                        Text("${backup.teams} 支队伍 · ${backup.tasks} 份任务配置",style=MaterialTheme.typography.titleSmall,color=C.Accent)
                    }
                }
                Text(if(count>0)"将替换本机 $count 支队伍、任务配置和领航规则。建议先导出当前备份。" else
                    "将还原队伍、任务配置和领航规则。",style=MaterialTheme.typography.bodyMedium)
                Text("仅还原 BYBUS 配置。游戏编队会在同步时重新核对，不会自动开始任务。",style=MaterialTheme.typography.bodySmall,color=C.Muted)
            }
        },confirmButton={Button(enabled=enabled,onClick={
            preview=null
            onBusy(true)
            scope.launch {
                try {
                    val changed=withContext(Dispatchers.IO) {
                        CruiseService.restoreLibrary(app){
                            val same=runCatching{ CruiseLibraryBackup.encode(app.librarySnapshot(store))
                                .contentEquals(CruiseLibraryBackup.encode(backup)) }.getOrDefault(false)
                            if(!same)app.restoreTeams(store,backup)
                            !same
                        }
                    }
                    if(changed)refresh()
                    onSaved(if(changed)"已还原 ${backup.teams} 支队伍" else "备份与本机一致，无需重复还原")
                }catch(e:Exception){onError("队伍未能还原，请检查任务状态和可用空间")}
                finally{onBusy(false)}
            }
        }){Text(if(count>0)"替换并还原" else "还原队伍")}},
            dismissButton={TextButton({preview=null}){Text("取消")}})
    }
}

@Composable private fun BackupAction(icon:CruiseIcon,title:String,detail:String,enabled:Boolean,click:()->Unit) {
    Surface(onClick=click,enabled=enabled,modifier=Modifier.guideTarget(title),shape=RoundedCornerShape(16.dp),color=C.AccentSoft) {
        Row(Modifier.fillMaxWidth().padding(16.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)){
            CruiseGlyph(icon,if(enabled)C.Accent else C.Muted)
            Column(Modifier.weight(1f)){
                Text(title,style=MaterialTheme.typography.titleSmall,color=if(enabled)C.Ink else C.Muted)
                Text(detail,style=MaterialTheme.typography.bodySmall,color=C.Muted)
            }
        }
    }
}

@Composable internal fun LibraryBackupOptions(count:Int,enabled:Boolean,dismiss:()->Unit,doExport:()->Unit,doImport:()->Unit) {
    BybusDialog(guide="backup", onDismissRequest=dismiss,title={Text("本地备份",Modifier.guideTarget("本地备份"))},text={
        Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Text("保存队伍、替补、任务配置和领航规则。卸载前请把文件存到「下载」等应用外目录。",style=MaterialTheme.typography.bodyMedium)
            BackupAction(CruiseIcon.Export,"导出本地备份","全部 $count 支队伍 · .bybus",enabled && count>0) {doExport()}
            BackupAction(CruiseIcon.Import,"从备份还原","选择文件后先预览",enabled){doImport()}
        }
    },confirmButton={TextButton(dismiss){Text("取消")}})
}
