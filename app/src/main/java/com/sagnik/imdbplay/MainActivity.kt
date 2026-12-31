package com.sagnik.imdbplay

import android.annotation.SuppressLint
import android.app.PictureInPictureParams
import android.content.pm.ActivityInfo
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.View
import android.view.WindowManager
import android.webkit.*
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

private const val FIREBASE_KEY = "AIzaSyB-FB-fpeDkV6FEuSlYXyrS-AgTQ3QjwOM"
private const val TMDB_KEY = "f4edc50dffd14d155420d0435a4cdd08" // same public key used by the supplied website
private const val TMDB = "https://api.themoviedb.org/3"
private const val IMG = "https://image.tmdb.org/t/p/"
private val Ink = Color(0xFF090B10)
private val Panel = Color(0xFF141821)
private val Brand = Color(0xFFE7B84B)
private val Muted = Color(0xFF9BA3B2)

private data class TitleItem(val id:Int,val type:String,val title:String,val overview:String,val poster:String,val backdrop:String,val date:String,val rating:Double,val raw:JSONObject=JSONObject())
private fun JSONObject.item(type:String): TitleItem = TitleItem(
    optInt("id"), type, optString("title").ifBlank { optString("name").ifBlank { "Untitled" } },
    optString("overview"), optString("poster_path").takeIf{it!="null"}?.let{IMG+"w342"+it} ?: optString("profile_path").takeIf{it!="null"}?.let{IMG+"w342"+it}.orEmpty(),
    optString("backdrop_path").takeIf{it!="null"}?.let{IMG+"w1280"+it}.orEmpty(),
    (optString("release_date").ifBlank{optString("first_air_date")}).take(4), optDouble("vote_average"), this
)
private object Tmdb {
    private val client= OkHttpClient.Builder().callTimeout(18,TimeUnit.SECONDS).build()
    suspend fun get(path:String, params:Map<String,String> = emptyMap()):JSONObject = withContext(Dispatchers.IO) {
        val q=(mapOf("api_key" to TMDB_KEY)+params).entries.joinToString("&"){ URLEncoder.encode(it.key,"UTF-8")+"="+URLEncoder.encode(it.value,"UTF-8") }
        val req=Request.Builder().url("$TMDB$path?$q").build()
        client.newCall(req).execute().use { if(!it.isSuccessful) error("TMDB ${it.code}"); JSONObject(it.body!!.string()) }
    }
    suspend fun list(path:String,params:Map<String,String> = emptyMap(),type:String="movie"):List<TitleItem> = get(path,params).optJSONArray("results").toItems(type)
    suspend fun detail(type:String,id:Int)=get("/$type/$id",mapOf("append_to_response" to if(type=="person") "external_ids,combined_credits" else "external_ids,videos,credits"))
}
private object Firestore {
    private val client=OkHttpClient.Builder().callTimeout(15,TimeUnit.SECONDS).build()
    private const val BASE="https://firestore.googleapis.com/v1/projects/imdbplay/databases/(default)/documents/"
    suspend fun create(collection:String, fields:JSONObject, documentId:String?=null) = withContext(Dispatchers.IO) {
        val encoded=JSONObject(); val keys=fields.keys(); while(keys.hasNext()){val k=keys.next(); val v=fields.get(k); val wrapped=when { k=="createdAt" && v is String -> JSONObject().put("timestampValue",v); v is String -> JSONObject().put("stringValue",v);v is Boolean->JSONObject().put("booleanValue",v);v is Int->JSONObject().put("integerValue",v.toString());v is Long->JSONObject().put("integerValue",v.toString());else->JSONObject().put("stringValue",v.toString())};encoded.put(k,wrapped)}
        val body=JSONObject().put("fields",encoded).toString().toRequestBodyCompat()
        val endpoint=BASE+collection+(documentId?.let{"/$it"}?:"")+"?key="+FIREBASE_KEY
        val builder=Request.Builder().url(endpoint)
        val req=if(documentId==null) builder.post(body).build() else builder.patch(body).build()
        client.newCall(req).execute().use { if(!it.isSuccessful) error("Submission failed (${it.code})") }
    }
}
private fun String.toRequestBodyCompat()=toRequestBody("application/json; charset=utf-8".toMediaType())
private fun JSONArray?.toItems(type:String):List<TitleItem> = buildList { if(this@toItems!=null) for(i in 0 until this@toItems.length()){ val o=this@toItems.optJSONObject(i)?:continue; val t=o.optString("media_type").takeIf{it=="movie"||it=="tv"||it=="person"}?:type; add(o.item(t)) } }

class MainActivity:ComponentActivity(){
    var playerVisible=false
    override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState); window.statusBarColor=android.graphics.Color.rgb(9,11,16);window.navigationBarColor=android.graphics.Color.rgb(9,11,16);window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        setContent { IMDbPlayApp(onPlayer={playerVisible=it}, onPip={enterPip()}) }
    }
    private fun enterPip(){ if(Build.VERSION.SDK_INT>=26 && playerVisible) runCatching { enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational(16,9)).build()) } }
    override fun onUserLeaveHint(){super.onUserLeaveHint();enterPip()}
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun IMDbPlayApp(onPlayer:(Boolean)->Unit,onPip:()->Unit){
    var tab by remember { mutableStateOf("Home") }; var selected by remember { mutableStateOf<TitleItem?>(null) }; var detail by remember { mutableStateOf<JSONObject?>(null) }; var player by remember { mutableStateOf(false) }; var season by remember { mutableIntStateOf(1) }; var episode by remember { mutableIntStateOf(1) }; var query by remember { mutableStateOf("") }; var menu by remember { mutableStateOf(false) }; var searchResults by remember { mutableStateOf(emptyList<TitleItem>()) }; var busy by remember { mutableStateOf(false) }; var watch by remember { mutableStateOf(listOf<TitleItem>()) }
    val scope= rememberCoroutineScope(); val appContext= LocalContext.current
    LaunchedEffect(Unit){runCatching{val raw=appContext.getSharedPreferences("imdbplay",0).getString("watchlist","[]")?:"[]";JSONArray(raw).toItems("movie")}.onSuccess{watch=it}}
    LaunchedEffect(watch){runCatching{val a=JSONArray();watch.forEach{a.put(it.raw)};appContext.getSharedPreferences("imdbplay",0).edit().putString("watchlist",a.toString()).apply()}}
    fun loadSearch(){ if(query.isBlank())return; busy=true; scope.launch { runCatching{Tmdb.list("/search/multi",mapOf("query" to query,"include_adult" to "true"),"movie").filter{it.type=="movie"||it.type=="tv"||it.type=="person"}}.onSuccess{searchResults=it}.onFailure{searchResults=emptyList()};busy=false } }
    fun openItem(item:TitleItem){ selected=item; detail=null; scope.launch{runCatching{Tmdb.detail(item.type,item.id)}.onSuccess{detail=it}} }
    MaterialTheme(colorScheme=darkColorScheme(primary=Brand,background=Ink,surface=Panel,onBackground=Color.White,onSurface=Color.White,secondary=Muted)) {
        BackHandler(enabled=player||selected!=null||tab!="Home"){ if(player){player=false;onPlayer(false)} else if(selected!=null){selected=null;detail=null}else tab="Home" }
        Scaffold(containerColor=Ink, bottomBar={ if(selected==null && !player) NavigationBar(containerColor=Panel) { listOf("Home" to Icons.Default.Home,"Movies" to Icons.Default.Movie,"TV" to Icons.Default.Tv,"Bollywood" to Icons.Default.LocalMovies,"My List" to Icons.Default.Bookmark).forEach{(name,icon)->NavigationBarItem(selected=tab==name,onClick={tab=name;selected=null},icon={Icon(icon,null)},label={Text(name,fontSize=10.sp)},colors=NavigationBarItemDefaults.colors(selectedIconColor=Brand,indicatorColor=Brand.copy(.15f),selectedTextColor=Brand,unselectedTextColor=Muted))} } }) { pad ->
            when {
                selected!=null -> DetailScreen(selected!!,detail,watch.contains(selected),playing=player,onBack={selected=null;detail=null;player=false;onPlayer(false)},onWatch={watch=if(watch.contains(selected))watch-selected!! else watch+selected!!},onPlay={player=!player;onPlayer(!player)},onPip=onPip,onSeason={season=it},onEpisode={episode=it},season=season,episode=episode)
                else -> Column(Modifier.fillMaxSize().padding(pad)) {
                    TopAppBar(title={Column { Text("IMDbPlay",fontWeight=FontWeight.Black,color=Brand,fontSize=19.sp); Text("YOUR CINEMA, CURATED",fontSize=8.sp,color=Muted,letterSpacing=1.4.sp,fontWeight=FontWeight.Bold) }},actions={IconButton(onClick={tab="Search"}){Icon(Icons.Default.Search,"Search")};Box { IconButton(onClick={menu=true}){Icon(Icons.Default.MoreVert,"More")} ; DropdownMenu(expanded=menu,onDismissRequest={menu=false}) { listOf("Platforms","Genres","Search","My List","Request","DMCA","Support","About","Privacy","Terms").forEach { entry -> DropdownMenuItem(text={Text(entry)},onClick={menu=false;tab=entry}) } } }},colors=TopAppBarDefaults.topAppBarColors(containerColor=Ink))
                    when(tab){
                        "Search" -> SearchScreen(query,{query=it;loadSearch()},searchResults,busy,::openItem)
                        "My List" -> LibraryScreen(watch,::openItem)
                        "Movies" -> CatalogueScreen("Movies",listOf("Popular" to "/movie/popular","Top Rated" to "/movie/top_rated","Now Playing" to "/movie/now_playing","Upcoming" to "/movie/upcoming"),"movie",::openItem)
                        "TV" -> CatalogueScreen("TV Shows",listOf("Popular" to "/tv/popular","Top Rated" to "/tv/top_rated","Airing Today" to "/tv/airing_today"),"tv",::openItem)
                        "Bollywood" -> BollywoodScreen(::openItem)
                        "Platforms" -> PlatformsScreen(::openItem)
                        "Genres" -> GenresScreen(::openItem)
                        "About" -> AboutScreen()
                        "Support" -> SupportScreen()
                        "Privacy" -> LegalScreen(false)
                        "Terms" -> LegalScreen(true)
                        "Request" -> RequestScreen()
                        "DMCA" -> DmcaScreen(::openItem)
                        
                        else -> HomeScreen(::openItem)
                    }
                }
            }
        }
    }
}

@Composable private fun HomeScreen(open:(TitleItem)->Unit){
    var trending by remember{mutableStateOf(emptyList<TitleItem>())};var movies by remember{mutableStateOf(emptyList<TitleItem>())};var shows by remember{mutableStateOf(emptyList<TitleItem>())};var now by remember{mutableStateOf(emptyList<TitleItem>())};var topMovies by remember{mutableStateOf(emptyList<TitleItem>())};var topShows by remember{mutableStateOf(emptyList<TitleItem>())};var upcoming by remember{mutableStateOf(emptyList<TitleItem>())};var bollywood by remember{mutableStateOf(emptyList<TitleItem>())};var south by remember{mutableStateOf(emptyList<TitleItem>())};var error by remember{mutableStateOf("")}
    LaunchedEffect(Unit){runCatching{Tmdb.list("/trending/all/week",type="movie")}.onSuccess{trending=it}.onFailure{error=it.message?:"Unable to load"};runCatching{Tmdb.list("/movie/popular")}.onSuccess{movies=it};runCatching{Tmdb.list("/tv/popular",type="tv")}.onSuccess{shows=it};runCatching{Tmdb.list("/movie/now_playing")}.onSuccess{now=it};runCatching{Tmdb.list("/movie/top_rated")}.onSuccess{topMovies=it};runCatching{Tmdb.list("/tv/top_rated",type="tv")}.onSuccess{topShows=it};runCatching{Tmdb.list("/movie/upcoming")}.onSuccess{upcoming=it};runCatching{Tmdb.list("/discover/movie",mapOf("with_origin_country" to "IN","with_original_language" to "hi","sort_by" to "popularity.desc"))}.onSuccess{bollywood=it};runCatching{Tmdb.list("/discover/movie",mapOf("with_original_language" to "ta|te|ml|kn","sort_by" to "popularity.desc"))}.onSuccess{south=it}}
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())){
        if(trending.isNotEmpty()){val hero=trending.first();Box(Modifier.fillMaxWidth().height(360.dp)){AsyncImage(hero.backdrop, null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop);Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent,Ink.copy(.3f),Ink))));Column(Modifier.align(Alignment.BottomStart).padding(20.dp)){Text("IMDbPLAY ORIGINAL DISCOVERY",color=Brand,fontSize=10.sp,fontWeight=FontWeight.ExtraBold,letterSpacing=1.5.sp);Text(hero.title,fontSize=30.sp,fontWeight=FontWeight.ExtraBold,maxLines=2);Text(hero.overview,maxLines=3,overflow=TextOverflow.Ellipsis,color=Color.LightGray);Button(onClick={open(hero)},colors=ButtonDefaults.buttonColors(containerColor=Brand,contentColor=Ink)){Icon(Icons.Default.PlayArrow,null);Text("  View details")}}} }
        if(error.isNotBlank()) Text(error,color=Color.Red,modifier=Modifier.padding(16.dp))
        MediaRow("Trending This Week",trending,open);MediaRow("Continue Watching",emptyList(),open);MediaRow("Popular Movies",movies,open);MediaRow("Bollywood Hits",bollywood,open);MediaRow("Indian TV Serials",shows,open);MediaRow("Popular TV Shows",shows,open);MediaRow("South Indian Cinema",south,open);MediaRow("Now Playing in Theatres",now,open);MediaRow("Top Rated Movies",topMovies,open);MediaRow("Top Rated TV Shows",topShows,open);MediaRow("Upcoming Movies",upcoming,open)
        Spacer(Modifier.height(24.dp))
    }
}
@Composable private fun CatalogueScreen(title:String,sections:List<Pair<String,String>>,type:String,open:(TitleItem)->Unit){var chosen by remember{mutableIntStateOf(0)};var items by remember{mutableStateOf(emptyList<TitleItem>())};var page by remember{mutableIntStateOf(1)};var loading by remember{mutableStateOf(false)}
    LaunchedEffect(chosen,page){loading=true;runCatching{Tmdb.list(sections[chosen].second,mapOf("page" to page.toString()),type)}.onSuccess{items=if(page==1)it else items+it};loading=false}
    Column(Modifier.fillMaxSize()){Text(title,Modifier.padding(horizontal=18.dp,vertical=8.dp),fontSize=25.sp,fontWeight=FontWeight.Bold);ScrollChips(sections.map{it.first},chosen){chosen=it;page=1};if(loading&&items.isEmpty())LinearProgressIndicator(Modifier.fillMaxWidth(),color=Brand);LazyVerticalGrid(GridCells.Fixed(3),Modifier.fillMaxSize().padding(horizontal=8.dp),contentPadding=PaddingValues(bottom=20.dp)){items(items){item->Poster(item,Modifier.padding(5.dp)){open(item)}};item{TextButton(onClick={page++}){Text("Load more",color=Brand)}}} }
}
@Composable private fun BollywoodScreen(open:(TitleItem)->Unit){
    val categories=listOf("Popular","Top Rated","Now Playing","Upcoming")
    val sortOrders=listOf("popularity.desc","vote_average.desc","primary_release_date.desc","primary_release_date.asc")
    var chosen by remember{mutableIntStateOf(0)}
    var items by remember{mutableStateOf(emptyList<TitleItem>())}
    var page by remember{mutableIntStateOf(1)}
    var loading by remember{mutableStateOf(false)}
    LaunchedEffect(chosen,page){
        loading=true
        runCatching{Tmdb.list("/discover/movie",mapOf("with_origin_country" to "IN","with_original_language" to "hi","sort_by" to sortOrders[chosen],"page" to page.toString()))}
            .onSuccess{items=if(page==1)it else items+it}
        loading=false
    }
    Column(Modifier.fillMaxSize()){
        Text("Bollywood",Modifier.padding(horizontal=18.dp,vertical=8.dp),fontSize=25.sp,fontWeight=FontWeight.Bold)
        ScrollChips(categories,chosen){chosen=it;page=1}
        if(loading&&items.isEmpty())LinearProgressIndicator(Modifier.fillMaxWidth(),color=Brand)
        LazyVerticalGrid(GridCells.Fixed(3),Modifier.fillMaxSize().padding(horizontal=8.dp),contentPadding=PaddingValues(bottom=20.dp)){
            items(items){item->Poster(item,Modifier.padding(5.dp)){open(item)}}
            item{TextButton(onClick={page++}){Text("Load more",color=Brand)}}
        }
    }
}
@Composable private fun PlatformsScreen(open:(TitleItem)->Unit){val platforms=listOf(Triple("Netflix",8,"New releases, originals and the most watched shows on Netflix."),Triple("Amazon Prime Video",119,"Prime Video originals, Hindi films and worldwide series."),Triple("JioHotstar",2336,"Hotstar specials, Disney and Marvel titles, JioCinema shows and Indian serials."),Triple("ZEE5",232,"ZEE5 originals, Hindi cinema and regional favourites."),Triple("SonyLIV",237,"SonyLIV originals, dramas and classic Indian television."),Triple("Apple TV Plus",350,"Apple TV Plus originals and award winning drama."),Triple("Aha",532,"Telugu and Tamil films and originals on Aha."),Triple("Sun NXT",309,"South Indian cinema across Tamil, Telugu, Malayalam and Kannada."),Triple("Lionsgate Play",561,"Hollywood films and series on Lionsgate Play."));var selected by remember{mutableIntStateOf(-1)};var items by remember{mutableStateOf(emptyList<TitleItem>())};var kind by remember{mutableStateOf("movie")};var page by remember{mutableIntStateOf(1)};LaunchedEffect(selected,kind,page){if(selected>=0)runCatching{Tmdb.get("/discover/$kind",mapOf("with_watch_providers" to platforms[selected].second.toString(),"watch_region" to "IN","sort_by" to "popularity.desc","page" to page.toString())).optJSONArray("results").toItems(kind)}.onSuccess{items=if(page==1)it else items+it}}
Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)){Text(if(selected<0)"Watch by platform" else platforms[selected].first,fontSize=25.sp,fontWeight=FontWeight.Bold);Text(if(selected<0)"Pick a platform to see what is new on it, the most watched titles, and Hindi plus South Indian picks. Everything plays free in HD on IMDB Play." else platforms[selected].third,color=Muted);Spacer(Modifier.height(14.dp));if(selected<0)platforms.forEachIndexed{i,p->Card(Modifier.fillMaxWidth().padding(vertical=5.dp).clickable{selected=i;items=emptyList();page=1},colors=CardDefaults.cardColors(containerColor=Panel)){Column(Modifier.padding(16.dp)){Text(p.first,fontWeight=FontWeight.Bold,color=Brand);Text(p.third,fontSize=12.sp,color=Muted)}}}else{TextButton(onClick={selected=-1;items=emptyList()}){Text("← All platforms",color=Brand)};ScrollChips(listOf("Movies","TV Shows"),if(kind=="movie")0 else 1){kind=if(it==0)"movie" else "tv";page=1};LazyVerticalGrid(GridCells.Fixed(3),Modifier.heightIn(min=180.dp,max=1200.dp),contentPadding=PaddingValues(4.dp)){items(items){Poster(it,Modifier.padding(5.dp)){open(it)}};item{TextButton(onClick={page++}){Text("Load more",color=Brand)}}}}}}
@Composable private fun SearchScreen(q:String,onQ:(String)->Unit,items:List<TitleItem>,busy:Boolean,open:(TitleItem)->Unit){Column(Modifier.fillMaxSize().padding(16.dp)){Text("Search",fontSize=25.sp,fontWeight=FontWeight.Bold);Spacer(Modifier.height(12.dp));OutlinedTextField(q,onQ,Modifier.fillMaxWidth(),placeholder={Text("Search films, shows, actors")},singleLine=true,trailingIcon={IconButton(onClick={onQ(q)}){Icon(Icons.Default.Search,null)}});if(busy)LinearProgressIndicator(Modifier.fillMaxWidth(),color=Brand);LazyVerticalGrid(GridCells.Fixed(3),contentPadding=PaddingValues(top=12.dp)){items(items){Poster(it,Modifier.padding(5.dp)){open(it)}}}}}
@Composable private fun LibraryScreen(items:List<TitleItem>,open:(TitleItem)->Unit){Column(Modifier.fillMaxSize().padding(16.dp)){Text("My List",fontSize=26.sp,fontWeight=FontWeight.Bold);Text("Everything you saved, plus what you were watching last.",color=Muted);if(items.isEmpty())EmptyState("Your list is empty","Save movies and shows to find them here.") else LazyVerticalGrid(GridCells.Fixed(3),contentPadding=PaddingValues(top=16.dp)){items(items){Poster(it,Modifier.padding(5.dp)){open(it)}}}}}
@Composable private fun DetailScreen(item:TitleItem,data:JSONObject?,saved:Boolean,playing:Boolean,onBack:()->Unit,onWatch:()->Unit,onPlay:()->Unit,onPip:()->Unit,onSeason:(Int)->Unit,onEpisode:(Int)->Unit,season:Int,episode:Int){val ctx= LocalContext.current;Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())){Box(Modifier.fillMaxWidth().height(260.dp)){AsyncImage(item.backdrop.ifBlank{item.poster},null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop);Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent,Ink))));IconButton(onBack,Modifier.align(Alignment.TopStart)){Icon(Icons.Default.ArrowBack,null)};Text(item.title,Modifier.align(Alignment.BottomStart).padding(20.dp),fontSize=30.sp,fontWeight=FontWeight.ExtraBold,color=Color.White)};Column(Modifier.padding(18.dp)){Text(listOf(item.date,item.type.uppercase(),"★ ${String.format("%.1f",item.rating)}").filter{it.isNotBlank()}.joinToString("  •  "),color=Brand);Spacer(Modifier.height(12.dp));Row(horizontalArrangement=Arrangement.spacedBy(10.dp)){Button(onPlay,colors=ButtonDefaults.buttonColors(containerColor=Brand,contentColor=Ink)){Icon(Icons.Default.PlayArrow,null);Text(if(playing)"  Playing" else "  Play")};OutlinedButton(onWatch){Icon(if(saved)Icons.Default.Bookmark else Icons.Default.BookmarkBorder,null);Text(if(saved)" Saved" else " Add to My List")}};Spacer(Modifier.height(16.dp));Text(item.overview.ifBlank{"No description available."},color=Color.LightGray,lineHeight=23.sp)
            Spacer(Modifier.height(18.dp))
            AnimatedVisibility(visible=playing, enter=fadeIn()+expandVertically(), exit=fadeOut()+shrinkVertically()) {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Panel).padding(10.dp)) {
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Text("NOW PLAYING",color=Brand,fontSize=10.sp,fontWeight=FontWeight.Bold); Text(if(item.type=="tv") "S$season · Episode $episode" else "Feature presentation",fontWeight=FontWeight.SemiBold) }
                        IconButton(onClick=onPip) { Icon(Icons.Default.PictureInPictureAlt,"Picture in picture",tint=Brand) }
                        IconButton(onClick=onPlay) { Icon(Icons.Default.Close,"Close player",tint=Muted) }
                    }
                    key(if(item.type=="tv") "$season-$episode" else item.id) {
                        VidboltFrame(if(item.type=="tv") "https://vidbolt.xyz/tv/${item.id}/$season/$episode?theme=e7b84b&autoPlay=true&landscape=false" else "https://vidbolt.xyz/movie/${item.id}?theme=e7b84b&autoPlay=true&landscape=false",Modifier.fillMaxWidth().height(228.dp).clip(RoundedCornerShape(16.dp)))
                    }
                    Text("Playback provided by VidBolt",Modifier.align(Alignment.End).padding(top=8.dp,end=4.dp),fontSize=10.sp,color=Muted)
                }
            }
            data?.let{d-> val genres=d.optJSONArray("genres");if(genres!=null){Spacer(Modifier.height(16.dp));Text("Genres",fontWeight=FontWeight.Bold);Text((0 until genres.length()).mapNotNull{genres.optJSONObject(it)?.optString("name")}.joinToString(" • "),color=Muted)};if(item.type=="person"){val bio=d.optString("biography");if(bio.isNotBlank())Text(bio,color=Color.LightGray,lineHeight=22.sp);val known=d.optJSONObject("combined_credits")?.optJSONArray("cast");if(known!=null){Spacer(Modifier.height(18.dp));Text("All work, newest first",fontWeight=FontWeight.Bold);val works=(0 until known.length()).mapNotNull{known.optJSONObject(it)}.sortedByDescending{it.optString("release_date").ifBlank{it.optString("first_air_date")}};LazyVerticalGrid(GridCells.Fixed(3),Modifier.heightIn(max=900.dp)){items(works){w->Poster(w.item(w.optString("media_type").ifBlank{"movie"}),Modifier.padding(5.dp))}}}};val cast=d.optJSONObject("credits")?.optJSONArray("cast");if(cast!=null){Spacer(Modifier.height(20.dp));Text("Cast",fontWeight=FontWeight.Bold);LazyRow{items((0 until minOf(cast.length(),12)).mapNotNull{cast.optJSONObject(it)}){p->Column(Modifier.width(90.dp).padding(end=8.dp)){AsyncImage(p.optString("profile_path").takeIf{it!="null"}?.let{IMG+"w185"+it},null,Modifier.size(76.dp).clip(CircleShape),contentScale=ContentScale.Crop);Text(p.optString("name"),fontSize=12.sp,maxLines=2);Text(p.optString("character"),fontSize=10.sp,color=Muted,maxLines=2)}}}};if(item.type=="tv"){Spacer(Modifier.height(18.dp));Text("Season and episode",fontWeight=FontWeight.Bold);Row(verticalAlignment=Alignment.CenterVertically){Text("Season");IconButton(onClick={onSeason((season-1).coerceAtLeast(1))}){Icon(Icons.Default.Remove,null)};Text("$season");IconButton(onClick={onSeason(season+1)}){Icon(Icons.Default.Add,null)};Spacer(Modifier.width(14.dp));Text("Episode");IconButton(onClick={onEpisode((episode-1).coerceAtLeast(1))}){Icon(Icons.Default.Remove,null)};Text("$episode");IconButton(onClick={onEpisode(episode+1)}){Icon(Icons.Default.Add,null)}}}}}}
}
@Composable private fun PlayerScreen(item:TitleItem,season:Int,episode:Int,onExit:()->Unit,onPip:()->Unit){val url=if(item.type=="tv")"https://vidbolt.xyz/tv/${item.id}/$season/$episode?theme=e7b84b&autoPlay=true&landscape=true" else "https://vidbolt.xyz/movie/${item.id}?theme=e7b84b&autoPlay=true&landscape=true";Column(Modifier.fillMaxSize().background(Color.Black)){Row(Modifier.fillMaxWidth().background(Ink),verticalAlignment=Alignment.CenterVertically){IconButton(onExit){Icon(Icons.Default.Close,null)};Text(item.title,Modifier.weight(1f),maxLines=1,overflow=TextOverflow.Ellipsis);IconButton(onPip){Icon(Icons.Default.PictureInPictureAlt,null)}};VidboltFrame(url,Modifier.fillMaxWidth().weight(1f));Text("Powered by VidBolt",Modifier.align(Alignment.End).padding(8.dp),fontSize=10.sp,color=Muted)}}
@SuppressLint("SetJavaScriptEnabled") @Composable private fun VidboltFrame(url:String,modifier:Modifier=Modifier){AndroidView(modifier=modifier,factory={ctx->WebView(ctx).apply{settings.javaScriptEnabled=true;settings.domStorageEnabled=true;settings.mediaPlaybackRequiresUserGesture=false;settings.allowContentAccess=false;settings.mixedContentMode=WebSettings.MIXED_CONTENT_NEVER_ALLOW;webChromeClient=object:WebChromeClient(){private var custom:View?=null;private var customCallback:CustomViewCallback?=null;override fun onShowCustomView(view:View?,callback:CustomViewCallback?){if(view==null)return;val activity=ctx as? ComponentActivity?:return;if(custom!=null){callback?.onCustomViewHidden();return};custom=view;customCallback=callback;activity.requestedOrientation=ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE;(activity.window.decorView as android.view.ViewGroup).addView(view,android.view.ViewGroup.LayoutParams(-1,-1));activity.window.decorView.systemUiVisibility=(View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN)};override fun onHideCustomView(){val activity=ctx as? ComponentActivity;custom?.let{(activity?.window?.decorView as? android.view.ViewGroup)?.removeView(it)};custom=null;customCallback?.onCustomViewHidden();customCallback=null;activity?.requestedOrientation=ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED;activity?.window?.decorView?.systemUiVisibility=View.SYSTEM_UI_FLAG_VISIBLE}};webViewClient=object:WebViewClient(){override fun shouldOverrideUrlLoading(v:WebView,r:WebResourceRequest):Boolean=r.url.host!="vidbolt.xyz"};loadDataWithBaseURL("https://vidbolt.xyz/", "<html><meta name='viewport' content='width=device-width,initial-scale=1,maximum-scale=1'><body style='margin:0;background:#000'><iframe src='$url' style='position:fixed;inset:0;width:100%;height:100%;border:0' allow='autoplay; encrypted-media; picture-in-picture; fullscreen' allowfullscreen></iframe></body></html>","text/html","UTF-8",null)}})}
@Composable private fun RequestScreen(){var kind by remember{mutableStateOf("request")};var title by remember{mutableStateOf("")};var note by remember{mutableStateOf("")};var name by remember{mutableStateOf("")};var status by remember{mutableStateOf("")};var sending by remember{mutableStateOf(false)};val scope= rememberCoroutineScope();Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp)){Text("Request & feedback",fontSize=26.sp,fontWeight=FontWeight.Bold);Text("Help improve IMDbPlay",color=Muted);Spacer(Modifier.height(18.dp));ScrollChips(listOf("Request a title","Report broken link","Feedback"),listOf("request","broken","feedback").indexOf(kind)){kind=listOf("request","broken","feedback")[it]};OutlinedTextField(title,{title=it},Modifier.fillMaxWidth(),label={Text(if(kind=="request")"Request a movie or show" else "Title")});OutlinedTextField(note,{note=it},Modifier.fillMaxWidth(),label={Text("Additional details")});OutlinedTextField(name,{name=it},Modifier.fillMaxWidth(),label={Text("Your name (optional)")});Button(onClick={sending=true;status="";scope.launch{runCatching{Firestore.create("requests",JSONObject().put("kind",kind).put("title",title.trim().take(120)).put("note",note.trim().take(500)).put("name",name.trim().take(40)).put("votes",0).put("resolved",false).put("createdAt",java.time.Instant.now().toString()))}.onSuccess{status="Sent. Thanks for helping out.";title="";note="";name=""}.onFailure{status="Could not send that. Please try again."};sending=false}},enabled=title.trim().length>=2&&!sending,colors=ButtonDefaults.buttonColors(containerColor=Brand,contentColor=Ink)){Text(if(sending)"Sending…" else "Send")};if(status.isNotBlank())Text(status,color=Muted)} }
@Composable private fun DmcaScreen(open:(TitleItem)->Unit){var q by remember{mutableStateOf("")};var results by remember{mutableStateOf(emptyList<TitleItem>())};var chosen by remember{mutableStateOf<TitleItem?>(null)};var name by remember{mutableStateOf("")};var company by remember{mutableStateOf("")};var email by remember{mutableStateOf("")};var original by remember{mutableStateOf("")};var note by remember{mutableStateOf("")};var goodFaith by remember{mutableStateOf(false)};var status by remember{mutableStateOf("")};var loading by remember{mutableStateOf(false)};val scope= rememberCoroutineScope();Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp)){Text("DMCA and copyright",fontSize=26.sp,fontWeight=FontWeight.Bold);Text("IMDbPlay does not host any video files. If you own the rights to a title and want its page disabled, search it below and send us a notice. We review every report and usually disable valid ones within 24 to 48 hours.",color=Muted,lineHeight=22.sp);Text("support@imdbplay.tech",Modifier.padding(top=10.dp),color=Brand);Spacer(Modifier.height(16.dp));OutlinedTextField(q,{q=it},Modifier.fillMaxWidth(),label={Text("Search a movie or show")});Button(onClick={loading=true;scope.launch{runCatching{Tmdb.list("/search/multi",mapOf("query" to q,"include_adult" to "true"),"movie")}.onSuccess{results=it.filter{x->x.type=="movie"||x.type=="tv"}.take(8)};loading=false}},enabled=q.trim().length>=2,colors=ButtonDefaults.buttonColors(containerColor=Brand,contentColor=Ink)){Text("Search")};if(loading)LinearProgressIndicator(color=Brand);results.forEach{TextButton(onClick={chosen=it}){Text(it.title,color=if(chosen?.id==it.id)Brand else Color.White)}};chosen?.let{Text("Selected: ${it.title}",color=Brand)};Spacer(Modifier.height(12.dp));Text("Copyright owner details",fontWeight=FontWeight.Bold);OutlinedTextField(name,{name=it},Modifier.fillMaxWidth(),label={Text("Full name")});OutlinedTextField(company,{company=it},Modifier.fillMaxWidth(),label={Text("Company (optional)")});OutlinedTextField(email,{email=it},Modifier.fillMaxWidth(),label={Text("Official email")});OutlinedTextField(original,{original=it},Modifier.fillMaxWidth(),label={Text("Link to original work (IMDb, OTT page)")});OutlinedTextField(note,{note=it},Modifier.fillMaxWidth(),label={Text("Notes or report ID (optional)")});Row(verticalAlignment=Alignment.CenterVertically){Checkbox(goodFaith,{goodFaith=it},colors=CheckboxDefaults.colors(checkedColor=Brand));Text("I confirm in good faith that I own or am authorised to act for the owner of this work, and the information above is accurate.",fontSize=12.sp,color=Muted)};Button(onClick={val item=chosen?:return@Button;loading=true;scope.launch{runCatching{Firestore.create("dmca_reports",JSONObject().put("docId","${item.type}_${item.id}").put("type",item.type).put("tmdbId",item.id).put("title",item.title).put("url","https://imdbplay.pages.dev/${item.type}/${item.id}").put("name",name).put("company",company).put("email",email).put("original",original).put("note",note).put("status","pending").put("createdAt",java.time.Instant.now().toString()),"${item.type}_${item.id}")}.onSuccess{status="Notice received. We will review it and reply on $email"}.onFailure{status="Could not submit the notice. Please try again."};loading=false}},enabled=chosen!=null&&name.isNotBlank()&&email.isNotBlank()&&original.isNotBlank()&&goodFaith&&!loading,colors=ButtonDefaults.buttonColors(containerColor=Brand,contentColor=Ink)){Text("Submit notice")};if(status.isNotBlank())Text(status,color=Muted)} }
@Composable private fun GenresScreen(open:(TitleItem)->Unit){
    var type by remember{mutableStateOf("movie")}; var genres by remember{mutableStateOf(emptyList<Pair<Int,String>>())}; var selected by remember{mutableStateOf<Pair<Int,String>?>(null)}; var results by remember{mutableStateOf(emptyList<TitleItem>())}; var loading by remember{mutableStateOf(false)}
    LaunchedEffect(type){runCatching{Tmdb.get("/genre/$type/list").optJSONArray("genres")}.onSuccess{a->genres=buildList{if(a!=null)for(i in 0 until a.length()){val o=a.optJSONObject(i)?:continue;add(o.optInt("id") to o.optString("name"))}}}}
    LaunchedEffect(selected,type){val g=selected?:return@LaunchedEffect;loading=true;runCatching{Tmdb.list("/discover/$type",mapOf("with_genres" to g.first.toString(),"sort_by" to "popularity.desc"),type)}.onSuccess{results=it};loading=false}
    Column(Modifier.fillMaxSize().padding(16.dp)){Text("Browse by genre",fontSize=26.sp,fontWeight=FontWeight.Bold);ScrollChips(listOf("Movies","TV Shows"),if(type=="movie")0 else 1){type=if(it==0)"movie" else "tv";selected=null;results=emptyList()};if(selected==null){LazyVerticalGrid(GridCells.Fixed(2),contentPadding=PaddingValues(top=12.dp),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){items(genres){g->Card(Modifier.fillMaxWidth().clickable{selected=g},colors=CardDefaults.cardColors(containerColor=Panel)){Text(g.second,Modifier.padding(18.dp),fontWeight=FontWeight.SemiBold,color=Brand)}}}}else{Row(verticalAlignment=Alignment.CenterVertically){TextButton(onClick={selected=null}){Text("← Genres",color=Brand)};Text(selected!!.second,fontWeight=FontWeight.Bold)};if(loading)LinearProgressIndicator(color=Brand);LazyVerticalGrid(GridCells.Fixed(3),contentPadding=PaddingValues(4.dp)){items(results){Poster(it,Modifier.padding(5.dp)){open(it)}}}}}
}

@Composable private fun AboutScreen(){Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)){Text("About IMDbPlay",fontSize=30.sp,fontWeight=FontWeight.Bold);Text("A free place to watch movies, TV shows and web series in HD, with no sign up and no subscription.",Modifier.padding(top=12.dp),color=Muted,lineHeight=23.sp);Spacer(Modifier.height(24.dp));Text("Our story",fontSize=20.sp,fontWeight=FontWeight.Bold);Text("Love you guys for all the support. Keep enjoying, and do not forget to request or suggest any feature you feel should be here. You can also write to us at support@imdbplay.tech.",Modifier.padding(top=8.dp),color=Color.LightGray,lineHeight=23.sp);Spacer(Modifier.height(20.dp));Text("What you can do",fontSize=20.sp,fontWeight=FontWeight.Bold);listOf("Search any movie or web series","Search by actor and see all their work","Watch series and shuffle episodes","Browse by genre, newest first","Explore Netflix, Prime Video and more","Save to your list and resume anytime").forEach{Text("•  $it",Modifier.padding(top=9.dp),color=Color.LightGray)};Spacer(Modifier.height(24.dp));Text("Credits & ownership",fontSize=20.sp,fontWeight=FontWeight.Bold);Text("Original website and project credits: @cu-sanjay. IMDbPlay uses TMDB for movie and television metadata and imagery. IMDbPlay does not host video files.",Modifier.padding(top=8.dp),color=Muted,lineHeight=22.sp);Text("support@imdbplay.tech",Modifier.padding(top=12.dp),color=Brand)}}

@Composable private fun SupportScreen(){val addresses=listOf("BNB Smart Chain (BEP20)" to "0x97c513d8e79abf52b9d5011366fc0f0e4a9ea694","Solana" to "2Xxqp1V5BPCBZWGSfeFUDHmWxMW4eGEnAUt81Z65fc6p");val ctx=LocalContext.current;Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)){Text("Keep it free",color=Brand,fontSize=12.sp,fontWeight=FontWeight.Bold);Text("Support IMDbPlay",fontSize=30.sp,fontWeight=FontWeight.Bold);Text("If you enjoy using IMDbPlay, you can support its ongoing development. One time or monthly.",Modifier.padding(top=10.dp),color=Muted,lineHeight=22.sp);Spacer(Modifier.height(20.dp));Card(colors=CardDefaults.cardColors(containerColor=Panel)){Column(Modifier.padding(16.dp)){Text("Binance Pay",fontWeight=FontWeight.Bold,color=Brand);Text("Scan with the Binance app. Instant and zero fees between Binance users.",Modifier.padding(top=6.dp),color=Muted);Image(painterResource(com.sagnik.imdbplay.R.drawable.binance_pay),contentDescription="Binance Pay QR code",modifier=Modifier.fillMaxWidth().heightIn(max=220.dp).padding(top=12.dp),contentScale=ContentScale.Fit)}};addresses.forEach{(name,address)->Card(Modifier.fillMaxWidth().padding(top=12.dp),colors=CardDefaults.cardColors(containerColor=Panel)){Column(Modifier.padding(16.dp)){Text(name,fontWeight=FontWeight.Bold,color=Brand);Text(address,Modifier.padding(vertical=8.dp),fontSize=12.sp);Image(painterResource(if(name.startsWith("BNB")) com.sagnik.imdbplay.R.drawable.usdt_bep20 else com.sagnik.imdbplay.R.drawable.solana),contentDescription="$name QR code",modifier=Modifier.fillMaxWidth().heightIn(max=200.dp).padding(vertical=8.dp),contentScale=ContentScale.Fit);TextButton(onClick={android.content.ClipData.newPlainText(name,address).also{(ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(it)}}){Text("Copy address")};Text(if(name.startsWith("BNB"))"Send only USDT or BNB on BEP20. Other networks will be lost." else "Send SOL on the Solana network only.",fontSize=12.sp,color=Muted)}}};Text("GitHub Sponsors",Modifier.padding(top=20.dp),fontWeight=FontWeight.Bold);Text("One time or monthly. GitHub takes no cut.",color=Muted);TextButton(onClick={runCatching{ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,android.net.Uri.parse("https://github.com/sponsors/cu-sanjay")))}}){Text("Sponsor on GitHub",color=Brand)};Text("Contact: support@imdbplay.tech",color=Muted)}}

@Composable private fun LegalScreen(terms:Boolean){val title=if(terms)"Terms of service" else "Privacy policy";Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)){Text(title,fontSize=28.sp,fontWeight=FontWeight.Bold);Text(if(terms)"By using IMDbPlay, you agree to use the service lawfully and responsibly. IMDbPlay is provided free of charge and without a subscription. Availability, metadata and playback may change without notice. IMDbPlay does not host video files; video playback is provided by the embedded VidBolt player. You are responsible for ensuring that your use complies with applicable laws." else "IMDbPlay is a free discovery interface for movies, TV shows and web series. Catalogue information and images are retrieved from TMDB. Search and browsing requests are sent to TMDB. Requests and copyright notices submitted through the app are sent to the IMDbPlay Firebase backend. The app does not require an account for basic browsing. Playback is embedded from VidBolt. This native app does not collect additional personal information beyond information you choose to submit in forms.",Modifier.padding(top=14.dp),color=Color.LightGray,lineHeight=24.sp);Text("For questions: support@imdbplay.tech",Modifier.padding(top=18.dp),color=Brand)}}

@Composable private fun StaticScreen(title:String,heading:String,body:String){Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)){Text(title.uppercase(),color=Brand,fontSize=11.sp,fontWeight=FontWeight.Bold);Text(heading,fontSize=28.sp,fontWeight=FontWeight.Bold);Spacer(Modifier.height(16.dp));Text(body,color=Color.LightGray,lineHeight=24.sp);Spacer(Modifier.height(24.dp));Text("IMDbPlay",fontWeight=FontWeight.Bold,color=Brand);Text("Discover movies and TV shows.",color=Muted)} }
@Composable private fun MediaRow(title:String,items:List<TitleItem>,open:(TitleItem)->Unit){if(items.isEmpty())return;Column(Modifier.padding(top=20.dp)){Text(title,Modifier.padding(horizontal=16.dp),fontSize=19.sp,fontWeight=FontWeight.Bold);LazyRow(contentPadding=PaddingValues(horizontal=12.dp, vertical=10.dp)){items(items){Poster(it,Modifier.width(116.dp)){open(it)}}}}}
@Composable private fun Poster(item:TitleItem,modifier:Modifier=Modifier,onClick:()->Unit={}){Column(modifier.animateContentSize().clickable{onClick()}){AsyncImage(item.poster.ifBlank{item.backdrop},item.title,Modifier.fillMaxWidth().aspectRatio(2f/3f).clip(RoundedCornerShape(12.dp)).background(Panel),contentScale=ContentScale.Crop);Text(item.title,Modifier.padding(top=5.dp),fontSize=12.sp,fontWeight=FontWeight.SemiBold,maxLines=2,overflow=TextOverflow.Ellipsis);Text(item.date.ifBlank{" "},fontSize=10.sp,color=Muted)}}
@Composable private fun ScrollChips(labels:List<String>,selected:Int,onSelect:(Int)->Unit){LazyRow(contentPadding=PaddingValues(horizontal=12.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)){items(labels.size){i->FilterChip(selected==i,{onSelect(i)},label={Text(labels[i])},colors=FilterChipDefaults.filterChipColors(selectedContainerColor=Brand.copy(.18f),selectedLabelColor=Brand))}}}
@Composable private fun EmptyState(title:String,body:String){Column(Modifier.fillMaxWidth().padding(40.dp),horizontalAlignment=Alignment.CenterHorizontally){Icon(Icons.Default.MovieFilter,null,tint=Brand,modifier=Modifier.size(42.dp));Text(title,fontWeight=FontWeight.Bold);Text(body,color=Muted)}}
