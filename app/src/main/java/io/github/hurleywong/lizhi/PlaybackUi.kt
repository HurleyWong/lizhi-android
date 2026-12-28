package io.github.hurleywong.lizhi

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*

@Composable
fun AlbumDetail(a: Album, split: Boolean, state: LazyListState, back: () -> Unit, play: (Track, List<Track>) -> Unit, add: () -> Unit, scan: () -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth().padding(start = if (split) 20.dp else 4.dp, top = 6.dp, end = 14.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (!split) Tool(Icons.AutoMirrored.Rounded.ArrowBack, "返回", click = back)
            Title(if (a.kind == "live") "演出现场" else "专辑详情", Modifier.weight(1f), 18)
            Tool(Icons.Rounded.AddCircleOutline, "添加音频", click = add)
        }
        LazyColumn(state = state, contentPadding = PaddingValues(bottom=18.dp)) {
            item {
                Column(Modifier.padding(horizontal=20.dp, vertical=8.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment=Alignment.CenterVertically) {
                        Cover(a.title,Modifier.fillMaxWidth(.41f).aspectRatio(1f).clip(Shape))
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(a.title, color = Paper, fontSize = 21.sp, lineHeight=28.sp, fontWeight=FontWeight.Bold)
                            Spacer(Modifier.height(8.dp))
                            Muted(listOf("李志",a.year).filter { it.isNotBlank() }.joinToString("  ·  "))
                            Muted("${a.tracks.size} 首" + if (a.available > 0) "  ·  可播 ${a.available} 首" else "")
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                    if (a.available > 0) PlayListButton(a.tracks, play)
                    else Button(scan, Modifier.fillMaxWidth().height(46.dp)) {
                        Icon(Icons.Rounded.PlayArrow, null)
                        Spacer(Modifier.width(7.dp))
                        Text("查找并播放这张专辑",fontWeight = FontWeight.Bold)
                    }
                }
            }
            list(a.tracks, play)
        }
    }
}

@Composable
fun Songs(title: String, tracks: List<Track>, play: (Track, List<Track>) -> Unit,
          add: (() -> Unit)? = null, remove: ((Track) -> Unit)? = null, empty: String) {
    LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Title(title, Modifier.weight(1f))
                    Muted("${tracks.size} 首")
                }
                Spacer(Modifier.height(10.dp))
                if (tracks.any { it.playable }) PlayListButton(tracks,play)
                if (tracks.isEmpty()) {
                    Column(Modifier.fillMaxWidth().padding(vertical = 48.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(if (add != null) Icons.Rounded.FolderOpen else Icons.Rounded.LibraryMusic,
                            null, Modifier.size(60.dp), tint = Ember)
                        Spacer(Modifier.height(16.dp))
                        Text(empty,color=Dusk)
                        if (add != null) {
                            Spacer(Modifier.height(16.dp))
                            Button(add) { Text("查找手机音乐") }
                        }
                    }
                }
            }
        }
        list(tracks,play,true,remove)
    }
}

@Composable
private fun PlayListButton(tracks: List<Track>, play: (Track,List<Track>)->Unit) {
    val ready = tracks.filter { it.playable }
    Button({ play(ready.first(),ready) }, Modifier.fillMaxWidth().height(46.dp)) {
        Icon(Icons.Rounded.PlayArrow,null)
        Text("播放全部  ·  ${ready.size} 首",fontWeight = FontWeight.Bold)
    }
}

private fun LazyListScope.list(tracks: List<Track>, play: (Track,List<Track>) -> Unit,
                              album: Boolean = false, remove: ((Track) -> Unit)? = null) {
    itemsIndexed(tracks) { i, t ->
        val lib = LocalLibrary.current
        val current by lib.current.collectAsState()
        val selected = current?.uri == t.uri
        Row(Modifier.fillMaxWidth().clickable { play(t,tracks) }.padding(start=17.dp, end=7.dp)
            .heightIn(min = 60.dp),verticalAlignment=Alignment.CenterVertically) {
            if (album) {
                Cover(t.album,Modifier.size(41.dp).clip(Shape))
                Spacer(Modifier.width(11.dp))
            } else {
                Box(Modifier.width(36.dp)) {
                    if (selected) Icon(Icons.Rounded.GraphicEq, "当前曲目", tint=Ember)
                    else Text((i+1).toString().padStart(2,'0'), color=Dusk, fontFamily=Mono, fontSize=13.sp)
                }
            }
            Column(Modifier.weight(1f)) {
                Text(t.title, color = if (selected) Ember else Paper, fontSize=16.sp,
                    maxLines=1, overflow=TextOverflow.Ellipsis)
                if (album) Muted(t.album)
            }
            if (t.playable) {
                if (remove != null && !t.fromDevice) Tool(Icons.Rounded.RemoveCircleOutline,"移除关联",Dusk,19) { remove(t) }
                else Text(formatTime(t.length),color=Dusk,fontFamily=Mono,fontSize=11.sp)
            } else Tool(Icons.Rounded.PlayCircleOutline,"查找并播放",Dusk,21) { play(t,tracks) }
            Heart(t)
        }
    }
}

@Composable
private fun Heart(t: Track) {
    val lib = LocalLibrary.current
    val fav by lib.favorites.collectAsState()
    val selected = t.key in fav
    Tool(if (selected) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
        if (selected) "取消收藏" else "收藏歌曲",if (selected) Ember else Dusk,22) { lib.toggleFavorite(t) }
}

@Composable
fun DiscoverBar(progress: String?, access: Boolean, add: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal=14.dp,vertical=9.dp).background(Panel,Shape)
        .clip(Shape).clickable(enabled=progress==null,onClick=add).padding(horizontal=15.dp,vertical=13.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Icon(Icons.Rounded.LibraryMusic,null,Modifier.size(26.dp),tint=Ember)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Title(progress ?: if (access) "刷新手机音乐" else "自动识别手机音乐",size=15)
            Muted("匹配曲库中的李志歌曲")
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint=Paper)
    }
}

@Composable
fun MiniPlayer(t: Track, open: () -> Unit, queue: () -> Unit) {
    val lib = LocalLibrary.current
    val position by lib.position.collectAsState()
    val duration by lib.duration.collectAsState()
    Column(Modifier.padding(horizontal=10.dp, vertical=7.dp).clip(Shape).background(Panel).clickable(onClick = open)) {
        Row(Modifier.fillMaxWidth().padding(7.dp), verticalAlignment=Alignment.CenterVertically) {
            Cover(t.album,Modifier.size(48.dp).clip(Shape))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) { Title(t.title,size=15); Muted(t.album) }
            Play(false)
            Tool(Icons.AutoMirrored.Rounded.QueueMusic,"播放队列",click=queue)
        }
        LinearProgressIndicator({ (position.toFloat() / duration.coerceAtLeast(1L)).coerceIn(0f,1f) },
            Modifier.fillMaxWidth().height(2.dp),color=Ember,trackColor=Color(0xff484543))
    }
}

@Composable
private fun Play(big: Boolean) {
    val lib = LocalLibrary.current
    val playing by lib.playing.collectAsState()
    val buffering by lib.buffering.collectAsState()
    IconButton({ lib.command("toggle") }, Modifier.size(if (big) 68.dp else 48.dp)
        .background(if (big) Ember else Color.Transparent,CircleShape)) {
        if (buffering) CircularProgressIndicator(Modifier.size(27.dp),color=if (big) Night else Ember)
        else Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            if (playing) "暂停" else "播放", Modifier.size(if (big) 42.dp else 32.dp), tint=if (big) Night else Paper)
    }
}

@Composable
fun NowPlaying(t: Track, close: () -> Unit, queue: () -> Unit, settings: () -> Unit) {
    val lib = LocalLibrary.current
    val mode by lib.mode.collectAsState()
    BoxWithConstraints(Modifier.fillMaxSize().background(Brush.verticalGradient(
        listOf(lerp(Night,tintFor(t.album),.38f),Night)))) {
        val art = minOf(maxWidth-56.dp, (maxHeight-332.dp).coerceIn(132.dp,480.dp))
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical=12.dp),
            horizontalAlignment=Alignment.CenterHorizontally, verticalArrangement=Arrangement.SpaceBetween) {
            Row(Modifier.fillMaxWidth().padding(horizontal=8.dp),verticalAlignment=Alignment.CenterVertically) {
                Tool(Icons.Rounded.KeyboardArrowDown,"收起播放器",click=close)
                Spacer(Modifier.weight(1f))
                Text("正在播放",color=Paper,fontWeight=FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Tool(Icons.Rounded.Settings, "设置与检查更新", size=21, click=settings)
            }
            Cover(t.album, Modifier.padding(vertical=12.dp).size(art.coerceAtLeast(60.dp)).clip(Shape))
            Column(Modifier.padding(horizontal=23.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Title(t.title,size=24)
                        Spacer(Modifier.height(4.dp))
                        Muted("${t.artist}  ·  ${t.album}")
                    }
                    Heart(t)
                }
                Spacer(Modifier.height(10.dp))
                Seek(t)
                Spacer(Modifier.height(16.dp))
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
                    Tool(when(mode) {
                        Mode.LOOP -> Icons.Rounded.Repeat
                        Mode.ONE -> Icons.Rounded.RepeatOne
                        Mode.SHUFFLE -> Icons.Rounded.Shuffle
                    },mode.label,Dusk,22,lib::cycle)
                    Tool(Icons.Rounded.SkipPrevious,"上一首",size=36) { lib.command("prev") }
                    Play(true)
                    Tool(Icons.Rounded.SkipNext,"下一首",size=36) { lib.command("next") }
                    Tool(Icons.AutoMirrored.Rounded.QueueMusic,"播放列表",Dusk,22,queue)
                }
                Spacer(Modifier.height(23.dp))
            }
        }
    }
}

@Composable
private fun Seek(t: Track) {
    val lib = LocalLibrary.current
    val position by lib.position.collectAsState()
    val duration by lib.duration.collectAsState()
    var drag by remember(t) { mutableStateOf<Float?>(null) }
    val value = drag ?: position.toFloat().coerceIn(0f,duration.toFloat().coerceAtLeast(1f))
    Slider(value, { drag = it }, colors=SliderDefaults.colors(inactiveTrackColor=Color(0xff4a4744)), enabled = duration > 0L, valueRange = 0f..duration.toFloat().coerceAtLeast(1f),
        onValueChangeFinished = {
            drag?.let { lib.command("seek",it.toLong()) }
            drag = null
        })
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
        Text(formatTime(value.toLong()),color=Dusk,fontFamily=Mono,fontSize=12.sp)
        Text(formatTime(duration),color=Dusk,fontFamily=Mono,fontSize=12.sp)
    }
}

@Composable
fun QueueDialog(close: () -> Unit) {
    val lib = LocalLibrary.current
    val tracks by lib.queue.collectAsState()
    AlertDialog(onDismissRequest=close, title={ Text("播放队列 · ${tracks.size}") },
        text={ LazyColumn(Modifier.heightIn(max=420.dp)) {
            list(tracks, { t, list -> lib.play(t,list); close() }, true)
        } },confirmButton={ TextButton(close) { Text("关闭") } })
}
