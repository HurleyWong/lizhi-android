package io.github.hurleywong.lizhi

import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.window.layout.*
import kotlinx.coroutines.flow.map

class MainActivity : ComponentActivity() {
    override fun onStart() {
        super.onStart()
        val lib = (application as LizhiApp).library
        if (canReadMusic() || lib.files.value.any { it.fromDevice }) lib.refreshMusic()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        val features = WindowInfoTracker.getOrCreate(this).windowLayoutInfo(this).map { info ->
            info.displayFeatures.filterIsInstance<FoldingFeature>().firstOrNull()
        }
        setContent {
            val fold by features.collectAsState(null)
            val app = application as LizhiApp
            MaterialTheme(colorScheme = darkColorScheme(primary = Ember, onPrimary = Night,
                surface = Panel, background = Night, onBackground = Paper, onSurface = Paper,
                surfaceContainerHigh = Color(0xff2a2927), secondaryContainer = Color(0xff45362f),
                onSecondaryContainer = Paper, surfaceVariant = Color(0xff46433f))) {
                CompositionLocalProvider(LocalLibrary provides app.library) {
                    Home(fold, app.updater)
                }
            }
        }
    }
}

val LocalLibrary = staticCompositionLocalOf<Library> { error("Library missing") }
val Shape = RoundedCornerShape(12.dp)

@Composable
fun Tool(icon: ImageVector, label: String, color: Color = Paper, size: Int = 24, click: () -> Unit) {
    IconButton(click) { Icon(icon, label, Modifier.size(size.dp), tint = color) }
}

@Composable
fun Title(text: String, modifier: Modifier = Modifier, size: Int = 21) {
    Text(text, modifier, color = Paper, fontSize = size.sp, lineHeight = (size + 7).sp,
        fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
fun Muted(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, color = Dusk, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun Home(fold: FoldingFeature?, updater: Updater) {
    val lib = LocalLibrary.current
    val files by lib.files.collectAsState()
    val fav by lib.favorites.collectAsState()
    val importing by lib.progress.collectAsState()
    val scanning by lib.scanning.collectAsState()
    val progress = importing ?: if (scanning) "正在查找手机音乐…" else null
    val albums = remember(files) {
        val linked = files.reversed().associateBy { it.key }
        lib.catalog.map { a -> a.copy(tracks = a.tracks.map { linked[it.key] ?: it }) }
    }
    val all = remember(albums,files) {
        val tracks = albums.flatMap { it.tracks }
        val keys = tracks.map { it.uri }.toSet()
        tracks + files.filterNot { it.uri in keys }
    }
    val current by lib.current.collectAsState()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var detail by rememberSaveable { mutableStateOf<String?>(null) }
    var search by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var player by rememberSaveable { mutableStateOf(false) }
    var queue by rememberSaveable { mutableStateOf(false) }
    var settings by rememberSaveable { mutableStateOf(false) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var link by rememberSaveable { mutableStateOf<String?>(null) }
    var remove by remember { mutableStateOf<Track?>(null) }
    val one = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        val requested = all.find { it.key == link }
        if (uri != null && requested != null) lib.addFiles(listOf(uri), bind = requested)
        link = null
    }
    val multi = rememberLauncherForActivityResult(OpenMultipleDocuments()) {
        lib.addFiles(it)
    }
    val directory = rememberLauncherForActivityResult(OpenDocumentTree()) {
        if (it != null) lib.addFiles(listOf(it), true)
    }
    val grid = rememberLazyGridState()
    val live = rememberLazyGridState()
    val album = albums.firstOrNull { it.title == detail } ?: albums[if (tab == 1) 9 else 0]
    val showPlayer = player && current != null
    val trackScroll = key(album.title) { rememberLazyListState() }
    val context = LocalContext.current
    var scanTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var permissionDenied by rememberSaveable { mutableStateOf(false) }
    var missingAlbum by rememberSaveable { mutableStateOf<String?>(null) }
    var access by remember { mutableStateOf(context.canReadMusic()) }
    val openAdd = { link = null; missingAlbum = null; adding = true }

    fun discover(target: String?) {
        lib.refreshMusic { tracks ->
            if (target == null) {
                val count = tracks.count { it.fromDevice }
                lib.message(if (count > 0) "已识别 $count 首歌曲" else "未在手机音乐中找到匹配曲目")
            } else {
                val group = lib.catalog.find { it.title == target || it.tracks.any { t -> t.key == target } }
                val byKey = tracks.associateBy { it.key }
                val list = group?.tracks.orEmpty().mapNotNull { byKey[it.key] }
                val picked = if (target == group?.title) list.firstOrNull() else byKey[target]
                if (picked != null) lib.play(picked,list)
                else {
                    missingAlbum = group?.title?.takeIf { it == target }
                    link = if (target == group?.title) null else target
                    adding = true
                }
            }
        }
    }

    val permission = rememberLauncherForActivityResult(RequestPermission()) { granted ->
        access = granted
        if (granted) discover(scanTarget)
        else {
            permissionDenied = true
            link = scanTarget?.takeIf { key -> all.any { it.key == key } }
            adding = true
        }
        scanTarget = null
    }
    fun scan(target: String? = null) {
        access = context.canReadMusic()
        if (access) discover(target)
        else {
            scanTarget = target
            permission.launch(audioPermission)
        }
    }
    val play: (Track, List<Track>) -> Unit = { t, list ->
        if (t.playable) lib.play(t,list) else scan(t.key)
    }
    val openAlbum: (Album) -> Unit = { detail = it.title; player = false }
    val closeSearch = { query = ""; search = false }

    BoxWithConstraints(Modifier.fillMaxSize().background(Night).windowInsetsPadding(WindowInsets.safeDrawing)) {
        val density = LocalDensity.current
        val horizontal = fold?.orientation == FoldingFeature.Orientation.HORIZONTAL &&
            fold.state == FoldingFeature.State.HALF_OPENED
        val vertical = fold?.orientation == FoldingFeature.Orientation.VERTICAL
        val wide = maxWidth >= 640.dp || (vertical && maxWidth >= 560.dp)
        val table = horizontal && maxHeight >= 510.dp
        val split = wide || table
        BackHandler(showPlayer || detail != null || search) {
            when {
                showPlayer -> player = false
                detail != null -> detail = null
                search -> closeSearch()
            }
        }
        val browse: @Composable () -> Unit = {
            Column(Modifier.fillMaxSize()) {
                if (!search) {
                    Row(Modifier.fillMaxWidth().padding(start = 19.dp, end = 7.dp, top = 7.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Album, null, Modifier.size(32.dp), tint = Ember)
                        Spacer(Modifier.width(8.dp))
                        Title("李志", Modifier.weight(1f), 27)
                        Tool(Icons.Rounded.Search, "搜索") { search = true; detail = null }
                        Tool(Icons.Rounded.LibraryMusic, "我的音乐", size = 23, click = openAdd)
                        Tool(Icons.Rounded.Settings, "设置与检查更新", size = 22) { settings = true }
                    }
                    Row(Modifier.padding(start = 10.dp, end = 8.dp, bottom = 6.dp)
                        .horizontalScroll(rememberScrollState())) {
                        listOf("专辑", "现场", "收藏", "本地").forEachIndexed { i, label ->
                            Column(Modifier.clip(Shape).clickable {
                                tab = i; detail = null
                            }.padding(horizontal = 12.dp, vertical = 9.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(label, color = if (i == tab) Paper else Dusk, fontSize = 17.sp,
                                    fontWeight = if (i == tab) FontWeight.Bold else FontWeight.Normal)
                                Spacer(Modifier.height(6.dp))
                                Box(Modifier.size(18.dp,3.dp).background(if (i == tab) Ember else Color.Transparent, CircleShape))
                            }
                        }
                    }
                }
                if (search) {
                    SearchField(query, { query = it }, closeSearch)
                    val results = remember(all,query) {
                        all.filter { it.title.contains(query.trim(),true) || it.album.contains(query.trim(), true)
                            || it.artist.contains(query.trim(), true) }
                    }
                    Songs("搜索结果", results, play, empty = "没有匹配的曲目")
                } else when (tab) {
                    0,1 -> AlbumGrid(albums.filter { if (tab == 1) it.kind == "live" else it.kind != "live" },
                        if (tab == 0) grid else live, if (split && !showPlayer) album.title else null, openAlbum)
                    2 -> Songs("我的收藏", all.filter { it.key in fav }, play, empty = "点击歌曲旁的心形图标即可收藏")
                    3 -> Songs("本地音乐", files, play, { scan() }, { remove = it }, "自动识别手机中已有的李志歌曲")
                }
            }
        }
        val right: @Composable () -> Unit = {
            Column(Modifier.fillMaxSize().background(if (split) Color(0xff191917) else Night)) {
                Box(Modifier.weight(1f)) {
                    if (showPlayer) NowPlaying(current!!, { player = false }, { queue = true }, { settings = true })
                    else if (split || detail != null) key(album.title) {
                        AlbumDetail(album, split, trackScroll, { detail = null }, play, openAdd) { scan(album.title) }
                    } else browse()
                }
                if (!showPlayer) {
                    if (current != null) MiniPlayer(current!!, { player = true }, { queue = true })
                    else if (!split && detail == null && tab != 3 && !search && files.isEmpty()) {
                        DiscoverBar(progress, access) { scan() }
                    }
                }
            }
        }
        when {
            table -> {
                val gap = with(density) { fold!!.bounds.height().toDp() } + 36.dp
                Column {
                    Box(Modifier.weight(1f)) { browse() }
                    Spacer(Modifier.height(gap))
                    Box(Modifier.weight(1f)) { right() }
                }
            }
            wide -> {
                val gap = if (vertical) with(density) { fold!!.bounds.width().toDp() } + 14.dp else 1.dp
                val left = if (vertical) with(density) { fold!!.bounds.centerX().toDp() }
                    .coerceIn(maxWidth*.38f,maxWidth*.62f) - gap/2 else maxWidth/2
                Row {
                    Box(Modifier.width(left)) { browse() }
                    Spacer(Modifier.width(gap).fillMaxHeight().background(Panel))
                    Box(Modifier.weight(1f)) { right() }
                }
            }
            else -> right()
        }
        if (progress != null && (current != null || split || detail != null || tab == 3 || search || files.isNotEmpty())) {
            Text(progress, Modifier.align(Alignment.TopCenter).padding(8.dp)
                .background(Panel, CircleShape).padding(12.dp), color = Ember)
        }
    }
    if (queue) QueueDialog { queue = false }
    if (settings) SettingsDialog(updater) { settings = false }
    if (adding) {
        val requested = all.firstOrNull { it.key == link }
        fun cancel() { adding = false; link = null; permissionDenied = false; missingAlbum = null }
        AlertDialog(onDismissRequest = ::cancel, title = { Text(requested?.title ?: "我的音乐") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(when {
                        permissionDenied -> "未获得音乐访问权限。你可以只选择指定文件，也可以在系统设置中允许访问音乐和音频。"
                        missingAlbum != null -> "手机音乐中没有找到《$missingAlbum》的录音。可以选择已授权的音乐文件夹。"
                        requested != null -> "手机音乐中没有找到这首歌。可选择自己的音频文件播放。"
                        else -> "允许读取音乐后，应用会自动识别手机里已有的李志歌曲。文件与匹配结果只留在设备上。"
                    })
                    if (requested == null) {
                        if (!permissionDenied) Button({ cancel(); scan() },Modifier.fillMaxWidth()) {
                            Text(if (access) "刷新手机音乐" else "自动查找手机音乐")
                        }
                        FilledTonalButton({ cancel(); directory.launch(null) }, Modifier.fillMaxWidth()) {
                            Text("选择文件夹")
                        }
                    }
                    OutlinedButton({
                        adding = false
                        permissionDenied = false
                        missingAlbum = null
                        if (requested == null) multi.launch(arrayOf("audio/*")) else one.launch(arrayOf("audio/*"))
                    }, Modifier.fillMaxWidth()) { Text(if (requested == null) "选择文件" else "选择文件并播放") }
                }
            }, confirmButton = { TextButton(::cancel) { Text("关闭") } })
    }
    remove?.let { t ->
        AlertDialog(onDismissRequest = { remove = null }, title = { Text("从本地曲库移除？") },
            text = { Text("将移除《${t.title}》的关联，原文件会保留。") },
            confirmButton = { TextButton({ lib.remove(t); remove = null }) { Text("移除") } },
            dismissButton = { TextButton({ remove = null }) { Text("取消") } })
    }
}

@Composable
private fun SearchField(query: String, edit: (String) -> Unit, close: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Tool(Icons.AutoMirrored.Rounded.ArrowBack,"返回",click = close)
        BasicTextField(query,edit, Modifier.weight(1f).background(Panel, CircleShape)
            .padding(horizontal = 18.dp, vertical = 13.dp), textStyle = TextStyle(Paper,16.sp),
            singleLine = true, cursorBrush = SolidColor(Ember),
            decorationBox = { inner -> if (query.isEmpty()) Muted("搜索歌曲或专辑"); inner() })
        if (query.isNotEmpty()) Tool(Icons.Rounded.Close,"清空") { edit("") }
    }
}

@Composable
private fun AlbumGrid(items: List<Album>, state: LazyGridState, selected: String?, open: (Album) -> Unit) {
    LazyVerticalGrid(GridCells.Adaptive(145.dp), state = state,
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(15.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        items(items, key = { it.title }) { a ->
            Column(Modifier.clip(Shape).clickable { open(a) }) {
                val border = if (selected == a.title) Modifier.border(2.dp, Ember, Shape) else Modifier
                Cover(a.title,Modifier.fillMaxWidth().aspectRatio(1f).then(border).clip(Shape))
                Spacer(Modifier.height(9.dp))
                Title(a.title, size = 16)
                Muted(listOf(a.year, "${a.tracks.size} 首", if (a.available > 0) "可播 ${a.available}" else "")
                    .filter { it.isNotBlank() }.joinToString("  ·  "))
            }
        }
    }
}
