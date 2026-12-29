package com.example.limbuszhcn.mods

import com.example.limbuszhcn.ui.theme.rowPress
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.example.limbuszhcn.*
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import kotlinx.coroutines.*
import java.nio.file.Path

internal enum class GameMusicSlot(val label: String, val description: String, val directory: String) {
    TITLE("启动页音乐","游戏启动时","title-music"),
    LOBBY("大厅音乐","进入大厅后","lobby-music")
}

/** Single preview owner across pages, slots, and Mod samples. */
@Stable internal class ListeningRoom {
    private var player:MediaPlayer?=null
    var playing by mutableStateOf<Path?>(null)
        private set
    var error by mutableStateOf<Path?>(null)
        private set
    fun stop() {
        val previous=player
        player=null;playing=null
        previous?.release()
    }
    fun play(file:Path,done:()->Unit={}) {
        val current=playing
        stop();error=null
        if(current==file)return
        try {
            val mp=MediaPlayer()
            player=mp;playing=file
            mp.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            mp.setDataSource(file.toString())
            mp.setOnPreparedListener { if(player===it)it.start() }
            mp.setOnCompletionListener { if(player===it){stop();done()} }
            mp.setOnErrorListener { p,_,_-> if(player===p){stop();error=file};true }
            mp.prepareAsync()
        } catch(_:Exception){stop();error=file}
    }
}
@Composable internal fun listenRoom(page:Int):ListeningRoom {
    val room=remember { ListeningRoom() }
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle,page) {
        val observer=LifecycleEventObserver{_,event->if(event==Lifecycle.Event.ON_PAUSE)room.stop()}
        lifecycle.addObserver(observer)
        onDispose {lifecycle.removeObserver(observer);room.stop()}
    }
    return room
}

@Composable private fun Disc(highlight:Color,playing:Boolean) {
    val turn=remember { Animatable(0f) }
    LaunchedEffect(playing) {
        if(playing)while(isActive) {
            turn.animateTo(turn.value+360f,tween(6500,easing=LinearEasing))
            turn.snapTo(0f)
        }
    }
    Canvas(Modifier.size(102.dp).graphicsLayer{rotationZ=turn.value}) {
        val r=size.minDimension/2
        drawCircle(Color.Black.copy(alpha=.22f),r,center+Offset(0f,3.dp.toPx()))
        drawCircle(Brush.sweepGradient(listOf(Color(0xff111d20),Color(0xff445354),Color(0xff141b1d),
            Color(0xff151a1d),Color(0xff414746),Color(0xff111d20))),r)
        repeat(13){drawCircle(Color.White.copy(alpha=if(it%3==0).12f else .05f),r*(.47f+it*.041f),style=Stroke(.55.dp.toPx()))}
        drawCircle(highlight,r*.4f)
        drawCircle(Color(0xff162429),r*.075f)
        drawCircle(Color(0xff162429),r*.035f,center+Offset(r*.22f,-r*.12f))
        drawArc(Color.White.copy(alpha=.45f),190f,34f,false,style=Stroke(1.dp.toPx()))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun GameMusicSlotCard(slot:GameMusicSlot,room:ListeningRoom) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val store=remember(slot){LobbyMusicStore(context.filesDir.toPath().resolve(slot.directory))}
    val available=if(slot==GameMusicSlot.TITLE)BuildConfig.LOCAL_TITLE_MUSIC_QA else BuildConfig.LOCAL_LOBBY_MUSIC_QA
    var q by remember { mutableStateOf(LobbyMusicStore.Library()) }
    var busy by remember { mutableStateOf(true) }
    var notice by remember { mutableStateOf("") }
    var removing by remember { mutableStateOf<LobbyMusicStore.Track?>(null) }
    var editMode by rememberSaveable { mutableStateOf(false) }
    var visible by rememberSaveable { mutableIntStateOf(5) }
    val current=q.selected
    val colors=if(slot==GameMusicSlot.TITLE)listOf(Color(0xff163f39),Color(0xff396858),Color(0xffbbf1cd))
        else listOf(Color(0xff30344f),Color(0xff585881),Color(0xffe1d7ff))
    val listening=q.tracks.firstOrNull { it.file==room.playing }
    val lastQueue by rememberUpdatedState(q)
    fun preview(t:LobbyMusicStore.Track) {
        room.play(t.file) {
            val latest=lastQueue
            val i=latest.tracks.indexOf(t)
            if(latest.ordered && i>=0 && i<latest.tracks.lastIndex)preview(latest.tracks[i+1])
        }
    }
    fun update(block:()->Unit) {
        if(busy)return
        busy=true;notice=""
        scope.launch {
            try {q=withContext(Dispatchers.IO){block();store.list()}}
            catch(e:CancellationException){throw e}
            catch(_:Exception){notice="未能保存，请检查可用空间"}
            finally{busy=false}
        }
    }
    LaunchedEffect(store) {
        q=withContext(Dispatchers.IO){store.list()};busy=false
    }
    DisposableEffect(store) {
        onDispose { if(lastQueue.tracks.any{it.file==room.playing})room.stop() }
    }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris->
        if(uris.isNotEmpty()&&!busy){
            busy=true;notice="准备曲目"
            scope.launch {
                var failed=0;var existing=0;val before=q.tracks.size
                try {
                    for((i,uri) in uris.distinct().withIndex()){
                        notice="正在导入 ${i+1} / ${uris.distinct().size}"
                        try {
                            val track=runInterruptible(Dispatchers.IO) {
                                require(uri.scheme=="content")
                                val cr=context.contentResolver
                                val title=cr.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)
                                    ?.use { if(it.moveToFirst())it.getString(0) else null }.orEmpty()
                                store.append(requireNotNull(cr.openInputStream(uri)),title){f,out->MusicWavConverter.convert(f.toFile(),out.toFile())}
                            }
                            if(track in q.tracks)existing++
                            q=withContext(Dispatchers.IO){store.list()}
                        } catch(e:CancellationException){throw e}
                        catch(_:Exception){failed++}
                    }
                    notice=listOfNotNull("已添加 ${q.tracks.size-before} 首",if(existing>0)"$existing 首重复" else null,
                        if(failed>0)"$failed 首未导入，请检查格式和容量" else null).joinToString(" · ")
                } finally {busy=false}
            }
        }
    }
    Surface(shape=RoundedCornerShape(24.dp),color=C.Panel,modifier=Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(9.dp)) {
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Brush.linearGradient(colors.take(2)))) {
                Canvas(Modifier.matchParentSize()) {
                    val right=Offset(size.width-66.dp.toPx(),size.height*.5f)
                    repeat(6){drawCircle(colors[2].copy(alpha=.09f),(60+it*11).dp.toPx(),right,style=Stroke(1.dp.toPx()))}
                }
                Row(Modifier.padding(start=18.dp,end=14.dp,top=17.dp,bottom=17.dp),verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end=9.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        Text(slot.label,Modifier.guideTarget(slot.label),color=colors[2],fontSize=15.sp,fontWeight=FontWeight.SemiBold)
                        val caption=listening?.title?:current?.title
                        Crossfade(caption,label="曲名"){s->
                            Text(s?.substringBeforeLast('.')?: "原版配乐",color=Color.White,style=MaterialTheme.typography.titleLarge,
                                fontWeight=FontWeight.Bold,maxLines=2,overflow=TextOverflow.Ellipsis)
                        }
                        Text(when {
                            listening!=null->"试听中"
                            !available||!q.enabled->if(current==null)"未添加音乐" else "游戏使用原版"
                            q.ordered && q.tracks.size>1->"顺序循环中"
                            else->"已设为游戏音乐"
                        },color=Color.White.copy(alpha=.87f),style=MaterialTheme.typography.bodyMedium)
                    }
                    Disc(colors[2],listening!=null)
                }
            }
            if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
            if(current!=null) {
                Row(Modifier.fillMaxWidth().padding(horizontal=6.dp),verticalAlignment=Alignment.CenterVertically) {
                    Text(if(available)"在游戏中使用" else "本地试听",style=MaterialTheme.typography.titleSmall,modifier=Modifier.weight(1f))
                    if(available)Switch(checked=q.enabled,enabled=!busy,onCheckedChange={on->update{store.setEnabled(current,on)}})
                }
                if(q.tracks.size>1)Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.Background).padding(4.dp)){
                    listOf("单曲循环","顺序循环").forEachIndexed { i,label->
                        val chosen=q.ordered==(i==1)
                        Surface(onClick={update{store.sequence(current,i==1)}},enabled=!busy,shape=RoundedCornerShape(11.dp),
                            color=if(chosen)C.AccentSoft else Color.Transparent,modifier=Modifier.weight(1f)){
                            Box(Modifier.padding(vertical=10.dp),contentAlignment=Alignment.Center){
                                Text(label,color=if(chosen)C.OnAccentSoft else C.Muted,fontWeight=if(chosen)FontWeight.Bold else FontWeight.Normal)
                            }
                        }
                    }
                }
                Row(Modifier.padding(start=6.dp),verticalAlignment=Alignment.CenterVertically) {
                    Text("曲库 · ${q.tracks.size}",Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                    TextButton(onClick={editMode=!editMode},enabled=!busy){Text(if(editMode)"完成" else "管理")}
                }
                q.tracks.take(visible).forEachIndexed { i,t -> key(t.file) {
                    val selected=current==t
                    val playing=room.playing==t.file
                    val shade by animateColorAsState(if(selected)C.AccentSoft else Color.Transparent,label="当前曲目")
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(shade)
                        .rowPress(enabled=!busy&&!editMode){update{store.choose(t)}}.padding(start=10.dp,end=4.dp),
                        verticalAlignment=Alignment.CenterVertically){
                        if(selected)LauncherGlyph(Glyph.Check,C.OnAccentSoft,Modifier.size(20.dp),"已选用")
                        else Text("${i+1}".padStart(2,'0'),Modifier.width(20.dp),color=C.Muted,style=MaterialTheme.typography.labelMedium)
                        Text(t.title.substringBeforeLast('.'),Modifier.weight(1f).padding(horizontal=8.dp),maxLines=2,
                            overflow=TextOverflow.Ellipsis,color=if(selected)C.OnAccentSoft else C.Ink,style=MaterialTheme.typography.bodyMedium)
                        if(editMode) {
                            listOf(-1,1).forEach { step->
                                IconButton(onClick={update{store.move(t,step)}},enabled=!busy&&i+step in q.tracks.indices,modifier=Modifier.size(41.dp)) {
                                    LauncherGlyph(Glyph.Chevron,LocalContentColor.current,Modifier.size(18.dp).graphicsLayer{rotationZ=step*90f},
                                        if(step<0)"上移" else "下移")
                                }
                            }
                            IconButton(onClick={removing=t},enabled=!busy,modifier=Modifier.size(41.dp)){ LauncherGlyph(Glyph.Delete,C.Error,Modifier.size(18.dp),"删除") }
                        } else IconButton(onClick={preview(t)},enabled=!busy) {
                            LauncherGlyph(if(playing)Glyph.Stop else Glyph.Play,C.Accent,Modifier.size(20.dp),if(playing)"停止试听" else "试听")
                        }
                    }
                }}
                if(visible<q.tracks.size)TextButton({visible+=5}){Text("展开更多 · 余 ${q.tracks.size-visible} 首")}
            }
            if(notice.isNotEmpty())Text(notice,color=C.Muted,modifier=Modifier.padding(horizontal=6.dp),style=MaterialTheme.typography.bodyMedium)
            if(q.tracks.any { it.file==room.error })Text("此曲暂时无法试听",color=C.Error)
            FilledTonalButton(onClick={room.stop();picker.launch(arrayOf("audio/*","application/ogg","application/octet-stream"))},
                enabled=!busy,modifier=Modifier.fillMaxWidth().guideTarget(if(slot==GameMusicSlot.TITLE)"添加音乐" else "添加大厅音乐").heightIn(min=48.dp)) {
                LauncherGlyph(Glyph.Import,C.OnAccentSoft,Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp));Text("添加音乐 · 可多选")
            }
        }
    }
    removing?.let { t->
        BybusDialog(onDismissRequest={removing=null},title={Text("移除这首音乐？")},text={Text(t.title)},
            confirmButton={TextButton(onClick={removing=null;if(room.playing==t.file)room.stop();update{store.remove(t)}}){Text("移除",color=C.Error)}},
            dismissButton={TextButton(onClick={removing=null}){Text("取消")}})
    }
}
