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

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.graphics.ImageDecoder
import android.media.MediaPlayer
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import java.util.UUID

fun chooseDay(c:Context,initial:LocalDate=LocalDate.now(),pick:(LocalDate)->Unit){
    DatePickerDialog(c,{ _,y,m,d -> pick(LocalDate.of(y,m+1,d)) },initial.year,initial.monthValue-1,initial.dayOfMonth).show()
}
fun chooseTime(a:MainActivity,initial:Long,pick:(Long)->Unit){
    val at=(if(initial>0) initial else System.currentTimeMillis()+900000).local()
    chooseDay(a,at.toLocalDate()){ day ->
        TimePickerDialog(a,{_,h,m ->
            val t=day.atTime(h,m).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            if(t>System.currentTimeMillis()) pick(t)
            else a.toast(a.vm.store.options.value.t("Это время уже прошло","Choose a future time"))
        },at.hour,at.minute,true).show()
    }
}
@Composable fun Chips(content:@Composable RowScope.()->Unit){
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically,content=content)
}
@Composable fun PageTitle(title:String,nav:Router,action:@Composable RowScope.()->Unit={}){
    Row(Modifier.fillMaxWidth().padding(top=8.dp,bottom=8.dp),horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically){
        if(nav.page!=nav.tab) Tap("back",O.t("Назад","Back")){nav.back()}
        Text(title,Modifier.weight(1f),fontSize=24.sp,fontWeight=FontWeight.SemiBold)
        action()
    }
}
@Composable fun LibraryTab(a:MainActivity,nav:Router,all:List<Entry>,folders:List<Folder>,agenda:Boolean){
    val o=O
    val items=all.filter { n ->
        val date=if(agenda && n.due>0) n.due else n.created
        n.status==nav.status && (!agenda || n.isTask) &&
            (nav.folder<0 || n.category==nav.folder) && (nav.priority<0 || n.priority==nav.priority) &&
            (nav.day.isEmpty() || date.local().toLocalDate().toString()==nav.day || (agenda && n.due==0L)) &&
            (!nav.evening || date.local().hour>=18) && (n.matches(nav.query) ||
            folders.find{it.id==n.category}?.label(o.english)?.contains(nav.query,true)==true)
    }.let { list -> when(nav.sort){
        1 -> list.sortedByDescending { it.priority }
        2 -> list.sortedBy { it.title.lowercase() }
        else -> if(agenda) list.sortedBy { if(it.due>0) it.due else Long.MAX_VALUE } else list.sortedByDescending { it.pinned }
    } }
    var filters by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(18.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
        item {
            PageTitle((if(agenda) o.t("Дела","Tasks") else o.t("Записи","Notes"))+" · "+items.size,nav){
                Tap("settings",o.t("Фильтры","Filters"),if(filters) Cyan else White){ filters=!filters }
                Tap("plus",o.t("Добавить","Add"),fill=Electric){nav.edit(Entry(type=if(agenda)"task" else "note",mode=o.mode,category=nav.folder.takeIf{it>=0}?:8))}
            }
            Field(nav.query,o.t("Поиск по записям","Search memories")){nav.query=it}
        }
        item { Chips {
            listOf("open","done","archive","trash").forEachIndexed { i,s ->
                Tag((if(o.english) listOf("Active","Done","Archive","Trash") else listOf("Активные","Готово","Архив","Корзина"))[i],nav.status==s) {nav.status=s}
            }
        } }
        if(agenda || filters || nav.day!="") item { Chips {
            Tag(o.t("Все даты","All dates"),nav.day==""){nav.day="";nav.evening=false}
            Tag(o.t("Сегодня","Today"),nav.day==LocalDate.now().toString()){nav.day=LocalDate.now().toString();nav.evening=false}
            Tag(nav.day.ifBlank { o.t("Дата","Date") },nav.day!="","calendar"){chooseDay(a){nav.day=it.toString();nav.evening=false}}
            if(nav.evening) Tag(o.t("Вечер ×","Evening ×"),true){nav.evening=false}
        } }
        if(!agenda || filters || nav.folder>=0) item { Chips {
            Tag(o.t("Все","All"),nav.folder<0){nav.folder=-1}
            folders.forEach { f->Tag(f.label(o.english),nav.folder==f.id,symbols[f.icon],colors[f.color]) {nav.folder=f.id} }
        } }
        if(filters || nav.priority>=0) item {Chips {
            Tag(o.t("Приоритет","Any priority"),nav.priority<0){nav.priority=-1}
            o.priorities().forEachIndexed { i,p->Tag(p,nav.priority==i){nav.priority=i} }
        }}
        if(filters) item {Chips {
            listOf(o.t("По дате","Date"),o.t("По важности","Priority"),o.t("По названию","Title")).forEachIndexed {i,s->Tag(s,nav.sort==i){nav.sort=i}}
        }}
        if(items.isEmpty()) item { Box(Modifier.fillMaxWidth().padding(vertical=50.dp),contentAlignment=Alignment.Center){Text(o.t("Здесь пока пусто","Nothing here yet"),color=Muted)} }
        items(items,key={it.id}) { n-> EntryCard(a,nav,n,folders) }
    }
}

suspend fun copyPhoto(c:Context,uri:Uri):String=withContext(Dispatchers.IO){
    require(uri.scheme=="content")
    val bmp=ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.contentResolver,uri)){ decoder,info,_->
        val max=maxOf(info.size.width,info.size.height)
        if(max>2048) decoder.setTargetSampleSize((max+2047)/2048)
        decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
    }
    val name=UUID.randomUUID().toString()+".jpg"
    c.openFileOutput(name,0).use { check(bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG,90,it)) }
    bmp.recycle()
    name
}
@Composable fun Editor(a:MainActivity,nav:Router,folders:List<Folder>){
    val o=O
    var n by nav::draft
    var history by remember { mutableStateOf<List<Revision>?>(null) }
    var remove by remember { mutableStateOf(false) }
    val all by a.vm.entries.collectAsState()
    val existing=all.any{it.id==n.id}
    val scope=rememberCoroutineScope()
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.GetContent()){uri ->
        if(uri!=null) scope.launch {
            runCatching { copyPhoto(a,uri) }.onSuccess { n=n.copy(photo=it) }.onFailure { a.toast(o.t("Не удалось открыть фото","Cannot read image")) }
        }
    }
    val list=n.type=="list"
    fun updateDue(time:Long){ n=n.copy(due=time,anchor=time,repeatDays=if(time==0L) 0 else n.repeatDays,fired=false) }
    fun store(status:String=n.status){
        val title=n.title.trim().ifBlank { n.body.trim().removePrefix("[ ] ").take(80).ifBlank { if(n.photo!="") o.t("Фото","Photo") else "" } }
        if(title.isEmpty()){ a.toast(o.t("Добавь текст","Enter text"));return }
        if(status=="open" && n.due>0 && n.due<=System.currentTimeMillis() && !n.fired){
            a.toast(o.t("Выбери будущее время","Choose a future time"));return
        }
        val record=n.copy(title=title,status=status,fired=n.fired && status=="open",body=if(list) n.body.lines()
            .filter { it.removePrefix("[ ] ").removePrefix("[x] ").isNotBlank() }
            .joinToString("\n"){ if(it.startsWith("[x] ")||it.startsWith("[ ] ")) it else "[ ] "+it } else n.body)
        if(record.active && !canNotify(a)) a.permission()
        a.vm.run {
            save(record)
            withContext(Dispatchers.Main) {
                a.pulse(if(status=="trash") Cue.REMOVE else Cue.SAVE)
                if(nav.page=="edit" && nav.draft.id==record.id) nav.back()
                if(record.active && !exact(a)) a.toast(o.t("Для точного времени открой настройки REMI","Allow exact alarms in REMI settings"))
            }
        }
    }
    Column(Modifier.fillMaxSize().padding(horizontal=18.dp)) {
        PageTitle(if(existing) o.t("Запись","Details") else o.t("Новая запись","New memory"),nav) {
            Tap("pin",o.t("Закрепить","Pin"),if(n.pinned) White else Sky,if(n.pinned) Electric else SurfaceBlue){n=n.copy(pinned=!n.pinned)}
            if(existing) Tap("trash",o.t("Удалить","Delete"),Pink){ if(n.status=="trash") remove=true else store("trash") }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(13.dp)){
            Chips {
                listOf("note","task","list").forEachIndexed { i,type ->
                    Tag((if(o.english) listOf("Note","Task","Checklist") else listOf("Заметка","Задача","Чек-лист"))[i],n.type==type){n=n.copy(type=type)}
                }
            }
            Field(n.title,o.t("Название","Title")){ v->
                n=n.copy(title=v,category=if(n.category==8) Commands.classify(v) else n.category)
            }
            Field(n.body,if(list) o.t("По одному пункту на строку","One item per line") else o.t("Текст заметки","Note text"),3){n=n.copy(body=it)}
            if(list && n.body.isNotBlank()) {
                n.body.lines().forEachIndexed { index,item ->
                    if(item.isNotBlank()) {
                        val checked=item.startsWith("[x] ")
                        val text=item.removePrefix("[ ] ").removePrefix("[x] ")
                        Row(Modifier.fillMaxWidth().clickable {
                            val lines=n.body.lines().toMutableList()
                            lines[index]=(if(checked) "[ ] " else "[x] ")+text
                            n=n.copy(body=lines.joinToString("\n"))
                            a.pulse(if(checked) Cue.TAP else Cue.DONE)
                        },verticalAlignment=Alignment.CenterVertically) {
                            Checkbox(checked,null,Modifier.padding(10.dp));Text(text,color=if(checked) Muted else White)
                        }
                    }
                }
            }
            if(n.audio!="") AudioPlayer(a,n.audio)
            if(n.photo!=""){
                val image by produceState<ImageBitmap?>(null,n.photo) {
                    value=withContext(Dispatchers.IO){android.graphics.BitmapFactory.decodeFile(a.getFileStreamPath(n.photo).path)?.asImageBitmap()}
                }
                image?.let { Image(it,null,Modifier.fillMaxWidth().heightIn(max=300.dp).clip(RoundedCornerShape(18.dp))) }
            }
            Chips {
                Tag(o.t("Фото","Photo"),n.photo!="","photo"){picker.launch("image/*")}
                if(n.photo!="") Tag(o.t("Убрать фото","Remove photo")){n=n.copy(photo="")}
                Tag(o.t("Напомнить","Reminder"),n.due>0,"alarm"){ chooseTime(a,n.due,::updateDue) }
                Tag("+15 "+o.t("мин","min")){ updateDue(System.currentTimeMillis()+900000L) }
            }
            if(n.due>0) Glass(accent=true){
                Row(verticalAlignment=Alignment.CenterVertically){
                    Text(o.date(n.due,"d MMMM yyyy · HH:mm"),Modifier.weight(1f).clickable{chooseTime(a,n.due,::updateDue)},fontWeight=FontWeight.SemiBold,fontSize=18.sp)
                    Tap("close",o.t("Убрать время","Clear time")){updateDue(0)}
                }
                Chips {
                    listOf(0,1,7).forEachIndexed{i,d->
                        Tag((if(o.english) listOf("Once","Daily","Weekly") else listOf("Разово","Каждый день","Еженедельно"))[i],n.repeatDays==d){n=n.copy(repeatDays=d)}
                    }
                }
                Chips { o.modeNames().forEachIndexed { i,m-> Tag(m,n.mode==i){ n=n.copy(mode=i) } } }
                if(!exact(a) || !canNotify(a)) Text(o.t("Проверь разрешения в настройках REMI","Review reminder permissions in settings"),color=Pink)
            }
            Header(o.t("Категория","Category"))
            Chips { folders.forEach {f-> Tag(f.label(o.english),n.category==f.id,symbols[f.icon],colors[f.color]){ n=n.copy(category=f.id) } } }
            Header(o.t("Приоритет","Priority"))
            Chips { o.priorities().forEachIndexed { i,p->Tag(p,n.priority==i){n=n.copy(priority=i)} } }
            if(existing) Chips {
                if(n.status!="open") Tag(o.t("Восстановить","Restore")){if(n.due>0 && n.due<=System.currentTimeMillis()) updateDue(0);store("open")}
                else Tag(o.t("В архив","Archive")){store("archive")}
                Tag(o.t("История","History")){ scope.launch { history=a.vm.store.dao.history(n.id) } }
                if(n.live && n.isTask) Tag(o.t("Выполнено","Done")){n=n.complete();store()}
            }
            if(n.transcript!="") Text(o.t("Распознано","Transcript")+" · "+n.transcript,color=Muted)
            Spacer(Modifier.height(20.dp))
        }
        Primary(o.t("Сохранить","Save"),Modifier.fillMaxWidth().padding(vertical=10.dp)){store()}
    }
    if(remove) DialogPanel(o.t("Удалить навсегда?","Delete permanently?"),{remove=false}){
        Primary(o.t("Удалить","Delete")){ val id=n.id;a.vm.run { purge(id) };remove=false;nav.back() }
    }
    history?.let { versions->
        DialogPanel(o.t("История изменений","Edit history"),{history=null}){
            if(versions.isEmpty()) Text(o.t("Первая версия","First revision"))
            versions.forEach { old->
                val before=gson.fromJson(old.json,Entry::class.java)
                Glass(click={n=before.copy(status="open",fired=false);history=null}){
                    Text(o.date(old.time),color=Sky);Text(before.title);Text(before.body,maxLines=2)
                }
            }
        }
    }
}
@Composable fun AudioPlayer(c:Context,name:String){
    var playing by remember { mutableStateOf(false) }
    val player=remember(name){MediaPlayer()}
    DisposableEffect(player){onDispose{player.release()}}
    Tag(if(playing) O.t("Остановить","Stop") else O.t("Прослушать","Play audio"),playing,"voice"){
        if(playing){player.stop();playing=false}
        else runCatching {
            player.reset();player.setDataSource(c.getFileStreamPath(name).path)
            player.setOnCompletionListener {playing=false}
            player.prepare();player.start();playing=true
        }
    }
}
@Composable fun AlertPage(a:MainActivity,nav:Router,n:Entry){
    val o=O
    val now=rememberClock()
    fun update(fn:(Entry)->Entry){
        a.vm.run { change(n.id,fn) }
        nav.back()
    }
    Column(Modifier.fillMaxSize().padding(20.dp).verticalScroll(rememberScrollState()),horizontalAlignment=Alignment.CenterHorizontally,
        verticalArrangement=Arrangement.spacedBy(18.dp)){
        PageTitle(o.t("Напоминание","Reminder"),nav){Tap("edit",o.t("Изменить","Edit")){nav.edit(n)}}
        Orb(Feedback(if(n.fired) Phase.WAKING else Phase.IDLE)){if(n.fired) a.stopService(Intent(a,Ring::class.java)) else nav.edit(n)}
        Text(countdown(n.due-now,o),fontSize=36.sp,fontWeight=FontWeight.Light,color=Sky)
        Text(n.title,fontSize=24.sp,textAlign=TextAlign.Center,fontWeight=FontWeight.SemiBold)
        Text(o.date(n.due,"EEEE, d MMMM · HH:mm"),color=Muted)
        Primary(o.t("Выполнено","Done"),Modifier.fillMaxWidth()){ a.pulse(Cue.DONE);update{it.complete()} }
        Text(o.t("Отложить","Snooze"),color=Sky)
        Chips { listOf(5,15,30).forEach{m->Tag("+$m "+o.t("мин","min")){update{it.snooze(System.currentTimeMillis()+m*60000L)}}} }
        Tag(o.t("Другое время","Choose time"),icon="calendar"){chooseTime(a,n.due){at->update{it.snooze(at)}}}
        TextButton(onClick={update{it.copy(due=0,repeatDays=0,anchor=0,fired=false)}}){ Text(o.t("Отменить напоминание","Cancel reminder"),color=Pink) }
    }
}
