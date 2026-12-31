package com.kinohub.app

import android.os.Bundle
import android.content.Context
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

private val Bg = Color(0xFF090909)
private val Panel = Color(0xFF191919)
private val Red = Color(0xFFE50914)
private const val IMG = "https://image.tmdb.org/t/p/w500"

data class Movie(val id: Int, val title: String, val overview: String, val poster: String?, val backdrop: String?, val year: String, val mediaType: String = "movie")

class TmdbRepository {
    private val client = OkHttpClient()
    suspend fun get(path: String, key: String): JSONObject = withContext(Dispatchers.IO) {
        val url = "https://api.themoviedb.org/3$path" + if (path.contains("?")) "&api_key=$key" else "?api_key=$key"
        val req = Request.Builder().url(url).header("accept", "application/json").build()
        client.newCall(req).execute().use { response ->
            if (!response.isSuccessful) throw IllegalStateException("TMDB HTTP ${response.code}: проверь API key и доступ к API")
            JSONObject(response.body?.string() ?: "{}")
        }
    }
    suspend fun list(path: String, key: String, type: String): List<Movie> = parse(get(path, key).optJSONArray("results"), type)
    suspend fun search(q: String, key: String): List<Movie> = parse(get("/search/multi?query=${Uri.encode(q)}&include_adult=false&language=ru-RU&page=1", key).optJSONArray("results"), "multi")
    suspend fun actor(q: String, key: String): List<Movie> {
        val people = get("/search/person?query=${Uri.encode(q)}&language=ru-RU&page=1", key).optJSONArray("results") ?: return emptyList()
        if (people.length() == 0) return emptyList()
        val id = people.getJSONObject(0).optInt("id")
        val credits = get("/person/$id/combined_credits?language=ru-RU", key)
        return parse(credits.optJSONArray("cast"), "multi").distinctBy { it.id }.take(30)
    }
    suspend fun seasons(movie: Movie, key: String): List<String> {
        if (movie.mediaType != "tv") return emptyList()
        val arr = get("/tv/${movie.id}?language=ru-RU", key).optJSONArray("seasons") ?: return emptyList()
        return (0 until arr.length()).map { arr.getJSONObject(it).optString("name") + " · " + arr.getJSONObject(it).optInt("episode_count") + " сер." }
    }
    private fun parse(arr: JSONArray?, type: String): List<Movie> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val media = o.optString("media_type", if (type == "multi") "movie" else type)
            if (media !in listOf("movie", "tv")) return@mapNotNull null
            val name = o.optString(if (media == "tv") "name" else "title", "Без названия")
            Movie(o.optInt("id"), name, o.optString("overview"), o.optString("poster_path").takeIf { it.isNotBlank() && it != "null" }?.let { IMG + it }, o.optString("backdrop_path").takeIf { it.isNotBlank() && it != "null" }?.let { "https://image.tmdb.org/t/p/w780$it" }, o.optString(if (media == "tv") "first_air_date" else "release_date").take(4), media)
        }
    }
}

class KinoViewModel : ViewModel() {
    private val repo = TmdbRepository()
    var key by mutableStateOf(""); private set
    var movies by mutableStateOf<List<Movie>>(emptyList()); private set
    var query by mutableStateOf(""); var error by mutableStateOf(""); var loading by mutableStateOf(false)
    var selected by mutableStateOf<Movie?>(null)
    var seasons by mutableStateOf<List<String>>(emptyList())
    var tab by mutableStateOf("Главная")
    var favorites by mutableStateOf<Set<Int>>(emptySet())
    var history by mutableStateOf<List<Int>>(emptyList())
    var progress by mutableStateOf<Map<Int, Long>>(emptyMap())
    private var context: Context? = null
    fun init(ctx: Context) {
        if (context != null) return
        context = ctx
        val p = ctx.getSharedPreferences("kinohub", Context.MODE_PRIVATE)
        key = p.getString("tmdb_key", "") ?: ""
        favorites = p.getStringSet("favorites", emptySet())?.mapNotNull { it.toIntOrNull() }?.toSet() ?: emptySet()
        history = p.getString("history", "")!!.split(",").mapNotNull { it.toIntOrNull() }
        progress = p.getString("progress", "")!!.split(";").mapNotNull { row -> val a=row.split(":"); if(a.size==2) a[0].toIntOrNull()?.let { it to (a[1].toLongOrNull() ?: 0L) } else null }.toMap()
        if (key.isNotBlank()) loadHome()
    }
    fun saveKey(value: String) { key=value.trim(); context?.getSharedPreferences("kinohub",0)?.edit()?.putString("tmdb_key",key)?.apply(); if(key.isNotBlank()) loadHome() }
    fun loadHome() = run("Не удалось загрузить каталог") { movies = repo.list("/trending/all/week?language=ru-RU", key, "multi") }
    fun search(actor: Boolean = false) = run("Поиск не выполнен") { movies = if(actor) repo.actor(query,key) else repo.search(query,key) }
    fun details(m: Movie) = run("Не удалось загрузить карточку") { selected=m; seasons=repo.seasons(m,key) }
    fun toggle(m: Movie) { favorites = if(m.id in favorites) favorites-m.id else favorites+m.id; context?.getSharedPreferences("kinohub",0)?.edit()?.putStringSet("favorites",favorites.map{it.toString()}.toSet())?.apply() }
    fun watched(m: Movie) { history = (listOf(m.id)+history.filter{it!=m.id}).take(100); context?.getSharedPreferences("kinohub",0)?.edit()?.putString("history",history.joinToString(","))?.apply() }
    private fun run(fail: String, block: suspend () -> Unit) { if(key.isBlank()){error="Добавь TMDB API key в настройках"; return}; viewModelScope.launch { loading=true; error=""; try { block() } catch(e:Exception) { error=e.message ?: fail } finally { loading=false } } }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); setContent { KinoHubApp() } }
}

@Composable fun KinoHubApp(vm: KinoViewModel = viewModel()) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { vm.init(ctx) }
    MaterialTheme(colorScheme = darkColorScheme(background=Bg, surface=Panel, primary=Red)) {
        Surface(Modifier.fillMaxSize(), color=Bg) {
            Column {
                Row(Modifier.fillMaxWidth().padding(horizontal=18.dp, vertical=14.dp), verticalAlignment=Alignment.CenterVertically) {
                    Text("KINO", color=Color.White, fontSize=25.sp, fontWeight=FontWeight.Black)
                    Text("HUB", color=Red, fontSize=25.sp, fontWeight=FontWeight.Black)
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick={vm.tab="Поиск"}) { Icon(Icons.Default.Search, null, tint=Color.White) }
                    IconButton(onClick={vm.tab="Настройки"}) { Icon(Icons.Default.Settings, null, tint=Color.White) }
                }
                when(vm.tab) {
                    "Настройки" -> SettingsScreen(vm)
                    "Поиск" -> SearchScreen(vm)
                    "Избранное" -> MovieGrid(vm.movies.filter { it.id in vm.favorites }, vm)
                    "История" -> MovieGrid(vm.movies.filter { it.id in vm.history }, vm)
                    else -> HomeScreen(vm)
                }
                Spacer(Modifier.weight(1f, fill=false))
                NavigationBar(containerColor=Panel) {
                    listOf("Главная" to Icons.Default.Home, "Поиск" to Icons.Default.Search, "Избранное" to Icons.Default.Favorite, "Настройки" to Icons.Default.Settings).forEach { (name,icon) ->
                        NavigationBarItem(selected=vm.tab==name, onClick={vm.tab=name; if(name=="Главная")vm.loadHome()}, icon={Icon(icon,null)}, label={Text(name)})
                    }
                }
            }
            vm.selected?.let { MovieDetails(it, vm) { vm.selected=null } }
        }
    }
}

@Composable private fun HomeScreen(vm: KinoViewModel) {
    Column(Modifier.fillMaxSize()) {
        Text("СЕЙЧАС ПОПУЛЯРНО", Modifier.padding(start=18.dp, top=8.dp, bottom=10.dp), color=Color.LightGray, fontSize=12.sp, fontWeight=FontWeight.Bold)
        if(vm.loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color=Red)
        if(vm.error.isNotBlank()) Text(vm.error, Modifier.padding(16.dp), color=Color(0xFFFF7777))
        MovieGrid(vm.movies,vm)
    }
}
@Composable private fun SearchScreen(vm: KinoViewModel) {
    Column(Modifier.fillMaxSize().padding(horizontal=14.dp)) {
        OutlinedTextField(value=vm.query,onValueChange={vm.query=it},modifier=Modifier.fillMaxWidth(),label={Text("Название фильма или актёр")},singleLine=true)
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp), modifier=Modifier.padding(vertical=8.dp)) {
            Button(onClick={vm.search(false)}, colors=ButtonDefaults.buttonColors(containerColor=Red)) { Text("Фильмы") }
            OutlinedButton(onClick={vm.search(true)}) { Text("По актёрам") }
        }
        if(vm.loading) LinearProgressIndicator(Modifier.fillMaxWidth(),color=Red)
        if(vm.error.isNotBlank()) Text(vm.error,color=Color(0xFFFF7777))
        MovieGrid(vm.movies,vm)
    }
}
@Composable private fun MovieGrid(list: List<Movie>, vm: KinoViewModel) {
    if(list.isEmpty() && !vm.loading) { Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){Text("Здесь пока ничего нет",color=Color.Gray)}; return }
    LazyVerticalGrid(columns=GridCells.Fixed(3),contentPadding=PaddingValues(10.dp),horizontalArrangement=Arrangement.spacedBy(9.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
        items(list, key={"${it.mediaType}-${it.id}"}) { m ->
            Column(Modifier.clickable { vm.details(m) }) {
                AsyncImage(model=m.poster,contentDescription=m.title,modifier=Modifier.fillMaxWidth().aspectRatio(0.68f).background(Panel, RoundedCornerShape(7.dp)))
                Text(m.title,Modifier.padding(top=5.dp),color=Color.White,fontSize=12.sp,maxLines=2,fontWeight=FontWeight.Medium)
                Text(m.year,color=Color.Gray,fontSize=10.sp)
            }
        }
    }
}
@Composable private fun MovieDetails(m: Movie, vm: KinoViewModel, close: () -> Unit) {
    var stream by remember(m.id) { mutableStateOf("") }
    var showPlayer by remember(m.id) { mutableStateOf(false) }
    AlertDialog(onDismissRequest=close,containerColor=Panel,title={Text(m.title,color=Color.White)},text={
        Column(Modifier.fillMaxWidth().heightIn(max=560.dp)) {
            AsyncImage(model=m.backdrop ?: m.poster,contentDescription=null,modifier=Modifier.fillMaxWidth().height(150.dp))
            Text("${m.year} · ${if(m.mediaType=="tv") "Сериал" else "Фильм"}",color=Color.LightGray,modifier=Modifier.padding(top=8.dp))
            Text(m.overview.ifBlank { "Описание пока недоступно." },color=Color.White,modifier=Modifier.padding(vertical=8.dp),fontSize=13.sp)
            if(m.mediaType=="tv") { Text("Сезоны и серии",color=Color.White,fontWeight=FontWeight.Bold); vm.seasons.forEach { Text("• $it",color=Color.LightGray,fontSize=12.sp) } }
            OutlinedTextField(value=stream,onValueChange={stream=it},modifier=Modifier.fillMaxWidth(),label={Text("Прямая ссылка на легальный MP4 / HLS")},placeholder={Text("https://…")})
            Text("TMDB предоставляет каталог и метаданные, но не видеопотоки. Для просмотра укажи разрешённую ссылку на видео.",color=Color.Gray,fontSize=10.sp)
            if(showPlayer && stream.isNotBlank()) PlayerView(stream)
        }
    },confirmButton={ Button(onClick={if(stream.startsWith("https://") || stream.startsWith("http://")){vm.watched(m);showPlayer=true}},colors=ButtonDefaults.buttonColors(containerColor=Red)){Text("Смотреть") } },dismissButton={
        Row { TextButton(onClick={vm.toggle(m)}) { Text(if(m.id in vm.favorites) "Убрать из избранного" else "В избранное",color=Color.White) }; TextButton(onClick=close){Text("Закрыть")} }
    })
}

@Composable private fun PlayerView(url: String) {
    val context= LocalContext.current
    val player= remember(url) { androidx.media3.exoplayer.ExoPlayer.Builder(context).build().apply { setMediaItem(androidx.media3.common.MediaItem.fromUri(url)); prepare(); playWhenReady=true } }
    DisposableEffect(player) { onDispose { player.release() } }
    androidx.compose.ui.viewinterop.AndroidView(factory={ ctx -> androidx.media3.ui.PlayerView(ctx).apply { this.player=player } },modifier=Modifier.fillMaxWidth().height(210.dp))
}
@Composable private fun SettingsScreen(vm: KinoViewModel) {
    var key by remember(vm.key) { mutableStateOf(vm.key) }
    Column(Modifier.fillMaxWidth().padding(18.dp)) {
        Text("Настройки каталога",fontSize=20.sp,fontWeight=FontWeight.Bold,color=Color.White)
        Text("Для загрузки полной базы нужен бесплатный API-ключ TMDB. Создай аккаунт на themoviedb.org, запроси API Read Access Token / API key и вставь ключ ниже.",color=Color.LightGray,modifier=Modifier.padding(vertical=12.dp))
        OutlinedTextField(value=key,onValueChange={key=it},modifier=Modifier.fillMaxWidth(),label={Text("TMDB API key")},singleLine=true)
        Button(onClick={vm.saveKey(key)},modifier=Modifier.padding(top=12.dp),colors=ButtonDefaults.buttonColors(containerColor=Red)){Text("Сохранить и загрузить каталог")}
        Text("Версия 0.1.0 · Каталог TMDB",color=Color.Gray,modifier=Modifier.padding(top=24.dp),fontSize=12.sp)
    }
}
