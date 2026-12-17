package app.remi

import android.content.*
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import java.time.*
import kotlin.math.*

import android.Manifest
import android.app.*
import android.content.pm.PackageManager
import android.hardware.biometrics.*
import android.net.Uri
import android.os.*
import android.widget.Toast
import androidx.activity.*
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.*
import androidx.lifecycle.compose.*
import dagger.hilt.android.AndroidEntryPoint

const val AUTH=BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
@AndroidEntryPoint
class MainActivity:ComponentActivity(){
    val vm:HubModel by viewModels()
    var unlocked by mutableStateOf(false)
    var request by mutableStateOf<Intent?>(null)
    var resumed by mutableIntStateOf(0)
    private var auth:CancellationSignal?=null
    private var wanted=""
    private val grant=registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()){
        resumed++
        if(wanted.isNotEmpty()){
            val o=vm.store.options.value
            if(microphone() && (wanted!="background" || canNotify(this))) activate(wanted)
            else toast(o.t("Проверь разрешения в настройках","Check permissions in Settings"))
            wanted=""
        }
    }
    fun toast(s:String)=Toast.makeText(this,s,Toast.LENGTH_LONG).show()
    fun permission(voice:String=""){
        wanted=voice
        val list=buildList {
            if(voice.isNotBlank() && !microphone()) add(Manifest.permission.RECORD_AUDIO)
            if(Build.VERSION.SDK_INT>=33 && !canNotify(this@MainActivity)) add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if(list.isNotEmpty()) grant.launch(list.toTypedArray())
        else if(voice.isNotBlank()){
            wanted=""
            if(voice=="background" && !canNotify(this)) toast(vm.store.options.value.t("Включи уведомления","Enable notifications"))
            else activate(voice)
        }
    }
    override fun onNewIntent(intent:Intent){super.onNewIntent(intent);request=intent}
    override fun onResume(){
        super.onResume()
        resumed++
        if(resumed>1) vm.run { ready.await(); reconcile() }
    }
    override fun onStop(){super.onStop();if(vm.store.options.value.lock) unlocked=false}
    fun unlock(onSuccess:()->Unit){
        val o=vm.store.options.value
        if(getSystemService(BiometricManager::class.java)!!.canAuthenticate(AUTH)!=BiometricManager.BIOMETRIC_SUCCESS){
            toast(o.t("Настрой блокировку телефона","Set up device security"));return
        }
        auth?.cancel()
        auth=CancellationSignal()
        BiometricPrompt.Builder(this).setTitle("REMI").setAllowedAuthenticators(AUTH).build()
            .authenticate(auth!!,mainExecutor,object:BiometricPrompt.AuthenticationCallback(){
                override fun onAuthenticationSucceeded(r:BiometricPrompt.AuthenticationResult){unlocked=true;onSuccess()}
            })
    }
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        val bars=SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle=bars,navigationBarStyle=bars)
        val icon=android.widget.ImageView(this).apply {
            setBackgroundColor(0xff050b18.toInt())
            setImageResource(R.drawable.remi)
            scaleType=android.widget.ImageView.ScaleType.CENTER
        }
        setContentView(icon)
        val store=vm.store
        if(savedInstanceState==null) request=intent
        lifecycleScope.launch {
            store.ready.await()
            // Allow the native window to receive focus before composing the full dashboard.
            val frame=CompletableDeferred<Unit>()
            icon.postOnAnimation { frame.complete(Unit) }
            frame.await()
            setContent {
                val o by store.options.collectAsStateWithLifecycle()
                LaunchedEffect(o.lock) {
                    if(o.lock) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                    else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                }
                MaterialTheme(colorScheme=darkColorScheme(primary=Sky,secondary=Cyan,background=Space,
                    onBackground=White,onSurface=White,surface=SurfaceBlue,surfaceContainerHigh=SurfaceBlue,
                    onSurfaceVariant=Muted,outline=line,error=Pink)) {
                    CompositionLocalProvider(LocalOptions provides o, LocalContentColor provides White) {
                        Box(Modifier.fillMaxSize().background(Space)) {
                            Cosmos()
                            if(!o.lock || unlocked) Hub(this@MainActivity)
                            else Primary(o.t("Открыть REMI","Unlock REMI"),Modifier.align(Alignment.Center)){unlock{}}
                        }
                    }
                }
            }
        }
        lifecycleScope.launch { store.message.collect { toast(it) } }
    }
}

class Router {
    var page by mutableStateOf("home")
    var tab by mutableStateOf("home")
    var draft by mutableStateOf(Entry())
    var selected by mutableStateOf("")
    var query by mutableStateOf("")
    var folder by mutableIntStateOf(-1)
    var status by mutableStateOf("open")
    var day by mutableStateOf("")
    var evening by mutableStateOf(false)
    var priority by mutableIntStateOf(-1)
    var sort by mutableIntStateOf(0)
    var voiceQuery by mutableStateOf("")
    var showAdd by mutableStateOf(false)
    var categoryEdit by mutableStateOf<Folder?>(null)
    fun go(dest:String){
        page=dest;tab=dest
        query="";folder=-1;priority=-1;status="open";day="";evening=false;sort=0;voiceQuery=""
    }
    fun edit(n:Entry) { draft=n;page="edit";showAdd=false }
    fun alert(n:Entry) { selected=n.id;page="alert" }
    fun back(){ if(page==tab) go("home") else page=tab }
}
@Composable fun Hub(a:MainActivity){
    val vm=a.vm
    val store=vm.store
    val nav=remember { vm.router }
    val all by vm.entries.collectAsStateWithLifecycle()
    val folders by vm.folders.collectAsStateWithLifecycle()
    val voice by VoiceBus.ui.collectAsStateWithLifecycle()
    val results by VoiceBus.results.collectAsStateWithLifecycle()
    val bg by VoiceBus.background.collectAsStateWithLifecycle()
    val o=O
    LaunchedEffect(a.request) {
        val i=a.request ?: return@LaunchedEffect
        when(i.action) {
            "app.remi.add" -> nav.edit(Entry(mode=o.mode))
            "app.remi.listen" -> { nav.go("home");a.permission("listen") }
            "app.remi.agenda" -> nav.go("agenda")
            "app.remi.alert" -> store.dao.get(i.getStringExtra("entry") ?: "")?.let { if(it.active) nav.alert(it) }
            Intent.ACTION_SEND -> {
                val text=i.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty().take(50000)
                val uri=if(i.type?.startsWith("image/")==true) androidx.core.content.IntentCompat.getParcelableExtra(i,Intent.EXTRA_STREAM,Uri::class.java) else null
                val photo=if(uri!=null && uri.scheme=="content") runCatching { copyPhoto(a,uri) }.getOrDefault("") else ""
                nav.edit(Entry(title=text.take(80),body=if(text.length>80) text else "",photo=photo,mode=o.mode))
            }
        }
        if(a.request===i) a.request=null
    }
    LaunchedEffect(results){
        val cmd=results ?: return@LaunchedEffect
        VoiceBus.results.value=null
        when(cmd.type){
            IntentType.CLARIFY -> { nav.go("home");nav.voiceQuery=cmd.text }
            IntentType.TODAY -> { nav.go("agenda");nav.day=LocalDate.now().toString() }
            else -> { nav.go("notes");nav.query=cmd.text;nav.day=cmd.day;nav.evening=cmd.evening }
        }
    }
    LaunchedEffect(voice.phase){
        if(voice.phase in listOf(Phase.SAVED,Phase.ERROR)){
            if(nav.page!="home") a.toast(voice.text)
            delay(5500)
            if(!VoiceBus.background.value) VoiceBus.ui.value=Feedback()
        }
    }
    BackHandler(nav.page!="home"){ nav.back() }
    val selected=all.find { it.id==nav.selected }
    val tabs=listOf("home","notes","agenda","settings")
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()){
        AnimatedContent(nav.page,modifier=Modifier.weight(1f),transitionSpec={
            val d=if(o.calm) 0 else 210
            (fadeIn(tween(d))+slideInVertically(tween(d)){it/28}) togetherWith fadeOut(tween(d/2))
        },label="screen"){ page ->
            when(page) {
                "home" -> Home(a,nav,all,folders,voice,bg)
                "notes","agenda" -> LibraryTab(a,nav,all,folders,page=="agenda")
                "settings" -> SettingsTab(a,nav,folders)
                "edit" -> Editor(a,nav,folders)
                "alert" -> if(selected!=null) AlertPage(a,nav,selected) else Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){Primary(o.t("К делам","Back")){nav.go("agenda")}}
            }
        }
        if(nav.page in tabs) {
            Row(Modifier.fillMaxWidth().background(Space.copy(.92f)).padding(horizontal=8.dp,vertical=8.dp),
                horizontalArrangement=Arrangement.SpaceAround,verticalAlignment=Alignment.CenterVertically){
                tabs.forEachIndexed { index,id ->
                    if(index==2) Box(Modifier.size(54.dp).shadow(14.dp,CircleShape,spotColor=Electric).background(Brush.linearGradient(listOf(Color(0xFF488AFF),Electric)),CircleShape)
                        .clip(CircleShape).border(1.dp,Sky.copy(.6f),CircleShape).semantics {contentDescription=o.t("Создать","Create")}.clickable { a.pulse();nav.showAdd=true },contentAlignment=Alignment.Center){ Glyph("plus",White,28) }
                    val on=nav.page==id
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).clickable { a.pulse(Cue.TAB);nav.go(id) }.padding(vertical=5.dp),horizontalAlignment=Alignment.CenterHorizontally){
                        Glyph(listOf("home","note","calendar","settings")[index],if(on) Cyan else Muted,23)
                        Spacer(Modifier.height(5.dp))
                        Text((if(o.english) listOf("Home","Notes","Tasks","Settings") else listOf("Главная","Записи","Дела","Настройки"))[index],fontSize=11.sp,color=if(on) Cyan else Muted)
                    }
                }
            }
        }
    }
    if(nav.showAdd) DialogPanel(o.t("Создать","Create"),{nav.showAdd=false}){
        val options=listOf("note","task","list","alert","photo","audio","voice","command")
        val labels=if(o.english) listOf("Text note","Task","Checklist","Reminder","Photo note","Audio note","Voice command","Type a command")
            else listOf("Заметка","Задача","Чек-лист","Напоминание","Заметка с фото","Аудиозаметка","Голосовая команда","Команда текстом")
        options.forEachIndexed { i,type ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable {
                nav.showAdd=false
                a.pulse()
                if(type=="command") {
                    nav.go("home")
                    nav.voiceQuery=" "
                } else if(type=="audio"||type=="voice"){
                    nav.go("home")
                    if(bg && type=="audio") a.toast(o.t("Сначала отключи фоновый режим","Stop wake mode first"))
                    else a.permission(if(type=="audio") "audio" else "listen")
                } else {
                    val due=if(type=="alert") System.currentTimeMillis()+900000 else 0
                    nav.edit(Entry(type=when(type){"alert"->"task";"photo"->"note";else->type},due=due,mode=o.mode))
                }
            }.padding(12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)){
                Glyph(listOf("note","check","calendar","alarm","photo","voice","mic","edit")[i]);Text(labels[i],fontSize=17.sp)
            }
        }
    }
}
@Composable fun DialogPanel(title:String,close:()->Unit,content:@Composable ColumnScope.()->Unit){
    androidx.compose.ui.window.Dialog(onDismissRequest=close){
        Glass(Modifier.verticalScroll(rememberScrollState()).background(Space,RoundedCornerShape(24.dp))){
            Row(verticalAlignment=Alignment.CenterVertically){
                Text(title,Modifier.weight(1f),fontSize=20.sp,fontWeight=FontWeight.Bold)
                Tap("close",O.t("Закрыть","Close"),action=close)
            }
            content()
        }
    }
}
@Composable fun Home(a:MainActivity,nav:Router,all:List<Entry>,folders:List<Folder>,voice:Feedback,bg:Boolean){
    val o=O
    val live=all.filter { it.live }
    val tasks=live.filter { it.isTask }
    val next=live.filter { it.active }.minByOrNull { it.due }
    val pinned=live.filter { it.priority>=2 || it.pinned }
    val now=rememberClock()
    val date=o.date(now,"EEEE, d MMMM").replaceFirstChar { it.uppercase() }
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(start=20.dp,end=20.dp,top=18.dp,bottom=26.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
        item {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)){
                    Text(date,color=Sky,fontSize=14.sp)
                    Text(o.t("Привет","Hello")+if(o.name.isBlank()) "!" else ", "+o.name+"!",fontSize=29.sp,fontWeight=FontWeight.SemiBold,maxLines=2)
                }
                Tap("search",o.t("Поиск","Search")) {nav.go("notes")}
            }
        }
        item {
            Column(horizontalAlignment=Alignment.CenterHorizontally,modifier=Modifier.fillMaxWidth()){
                Orb(voice) { a.permission("listen") }
                Text(if(voice.phase==Phase.IDLE) "R E M I" else voice.text.ifBlank { "REMI" },
                    fontWeight=FontWeight.SemiBold,fontSize=18.sp,lineHeight=24.sp,textAlign=TextAlign.Center,maxLines=4,
                    color=if(voice.phase==Phase.ERROR) Pink else White)
                Spacer(Modifier.height(5.dp))
                Text(when(voice.phase) {
                    Phase.IDLE -> if(bg) voice.text else o.t("Просто скажи. Я запомню","Just say it. I’ll remember")
                    Phase.LISTENING -> o.t("Коснись сферы, чтобы закончить","Tap the orb to finish")
                    Phase.ERROR -> o.t("Попробуй ещё раз","Try again")
                    else -> "REMI"
                },
                    fontSize=14.sp,color=Sky,textAlign=TextAlign.Center)
                Spacer(Modifier.height(8.dp))
            }
        }
        if(nav.voiceQuery.isNotEmpty()) item {
            Glass {
                Field(nav.voiceQuery.trimStart(),o.t("Команда для Реми","Command for Remi"),2){nav.voiceQuery=it.ifEmpty{" "}}
                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    Tag(o.t("Отмена","Cancel")){nav.voiceQuery=""}
                    Tag(o.t("Выполнить","Run"),true){
                        val raw=nav.voiceQuery.trim()
                        if(!canNotify(a)) a.permission()
                        a.vm.run {
                            val cmd=Commands.parse(raw,en=o.english)
                            val reply=perform(cmd,raw)
                            if(cmd.type!=IntentType.CLARIFY) withContext(Dispatchers.Main){ nav.voiceQuery="" }
                            message.emit(reply)
                        }
                    }
                }
            }
        }
        item {
            Glass(accent=true,click={if(next==null) nav.edit(Entry(type="task",due=System.currentTimeMillis()+900000,mode=o.mode)) else nav.alert(next)}) {
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)){
                    Glyph("alarm",Sky,19)
                    Text(if(next?.fired==true) o.t("Пора выполнить","Due now") else o.t("Ближайшее напоминание","Next reminder"),fontSize=14.sp,color=Sky,modifier=Modifier.weight(1f))
                    Glyph(if(next==null)"plus" else "right",Sky,19)
                }
                Text(next?.title ?: o.t("Добавить напоминание","Add a reminder"),fontWeight=FontWeight.SemiBold,fontSize=20.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
                if(next!=null) Text(o.date(next.due)+"    ·    "+countdown(next.due-now,o),color=White,fontSize=15.sp)
                else Text(o.t("«Через 15 минут позвонить маме»","“In 15 minutes call Mom”"),fontSize=14.sp,color=Muted)
            }
        }
        if(next!=null && (!canNotify(a)||!exact(a))) item { Text(o.t("Проверь разрешения для напоминаний →","Review reminder permissions →"),Modifier.clickable{nav.go("settings")}.padding(6.dp),color=Pink) }
        item {
            Header(o.t("Категории","Categories"),o.t("Все дела","All tasks")+" · "+tasks.size){nav.go("agenda")}
            Spacer(Modifier.height(8.dp))
            LazyRow(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                items(folders){ f -> Tag(f.label(o.english),icon=symbols[f.icon],tint=colors[f.color]) { nav.go("notes");nav.folder=f.id } }
            }
        }
        if(pinned.isNotEmpty()){
            item {Header(o.t("Важное","Important"))}
            items(pinned.take(3)){EntryCard(a,nav,it,folders)}
        }
        item {Header(o.t("Последние записи","Recent notes"),o.t("Все","All")){nav.go("notes")}}
        if(live.isEmpty()) item {
            Glass(click={nav.edit(Entry(mode=o.mode))}){ Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                Glyph("edit");Text(o.t("Записать первую мысль","Write your first thought"),color=Sky)
            } }
        }
        items(live.take(8)){EntryCard(a,nav,it,folders)}
    }
}
@Composable fun rememberClock():Long{
    val now by produceState(System.currentTimeMillis()){while(true){ delay(1000);value=System.currentTimeMillis() }}
    return now
}
fun countdown(ms:Long,o:Options):String {
    val s=(ms+999)/1000
    return when { ms<=0 -> o.t("Сейчас","Now")
        s<86400 -> "%02d:%02d:%02d".format(s/3600,s/60%60,s%60)
        else -> (s/86400).toString()+o.t(" дн."," days") }
}
@Composable fun EntryCard(a:MainActivity,nav:Router,n:Entry,folders:List<Folder>){
    val o=O
    val f=folders.find { it.id==n.category } ?: presets.last()
    Glass(click={ if(n.fired && n.active) nav.alert(n) else nav.edit(n) }){
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
            if(n.live && n.isTask) Tap("check",o.t("Выполнить","Complete"),Sky) { a.pulse(Cue.DONE);a.vm.run {change(n.id){it.complete()}} }
            else Glyph(if(n.audio!="") "voice" else if(n.photo!="") "photo" else symbols[f.icon],colors[f.color],23)
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)){
                Text(n.title,fontSize=17.sp,fontWeight=FontWeight.Medium,maxLines=2,overflow=TextOverflow.Ellipsis)
                Text(f.label(o.english)+"  ·  "+o.date(if(n.due>0)n.due else n.created),color=if(n.fired) Pink else Muted,fontSize=13.sp)
                if(n.type=="list") Text(n.body.lines().count{it.startsWith("[x]")}.toString()+" / "+n.body.lines().size,color=Sky,fontSize=13.sp)
            }
            if(n.pinned||n.priority>=2) Glyph(if(n.pinned) "pin" else "star",if(n.priority==3) Pink else Sky,17)
        }
    }
}
