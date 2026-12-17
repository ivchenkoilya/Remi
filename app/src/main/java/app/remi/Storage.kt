package app.remi

import android.app.Application
import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import androidx.lifecycle.*
import androidx.room.*
import androidx.work.*
import com.google.gson.Gson
import dagger.hilt.android.HiltAndroidApp
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.*
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.*
import java.util.concurrent.TimeUnit
import javax.inject.*

@Entity
data class Entry(
    @PrimaryKey val id:String=UUID.randomUUID().toString(),
    val title:String="", val body:String="", val type:String="note",
    val category:Int=8, val priority:Int=1, val pinned:Boolean=false,
    val created:Long=System.currentTimeMillis(), val updated:Long=created,
    val status:String="open", val due:Long=0, val repeatDays:Int=0,
    val anchor:Long=due, val mode:Int=1, val fired:Boolean=false,
    val audio:String="", val photo:String="", val transcript:String=""
) {
    val live get()=status=="open"
    val active get()=live && due>0
    val isTask get()=type!="note" || due>0
    fun matches(q:String)=q.isBlank() || listOf(title,body,transcript).any { it.contains(q.trim(),true) }
}
@Entity
data class Folder(@PrimaryKey val id:Int, val name:String="", val icon:Int=id%9, val color:Int=id%6) {
    fun label(en:Boolean):String=name.ifBlank { (if(en) enFolders else ruFolders).getOrElse(id){"—"} }
}
val ruFolders=listOf("Важное","Работа","Личное","Покупки","Идеи","Учёба","Финансы","Встречи","Разное")
val enFolders=listOf("Important","Work","Personal","Shopping","Ideas","Study","Finance","Meetings","Other")
val presets=List(9){Folder(it)}
@Entity
data class Revision(@PrimaryKey(autoGenerate=true) val key:Long=0, val parent:String, val time:Long,val json:String)

@Dao
interface Notes {
    @Query("SELECT * FROM Entry ORDER BY updated DESC") fun observe():Flow<List<Entry>>
    @Query("SELECT * FROM Folder ORDER BY id") fun folders():Flow<List<Folder>>
    @Query("SELECT * FROM Entry WHERE id=:id") suspend fun get(id:String):Entry?
    @Query("SELECT * FROM Entry ORDER BY updated DESC") suspend fun all():List<Entry>
    @Query("SELECT * FROM Revision WHERE parent=:id ORDER BY `key` DESC") suspend fun history(id:String):List<Revision>
    @Upsert suspend fun put(note:Entry)
    @Upsert suspend fun put(folder:Folder)
    @Insert suspend fun add(item:Revision)
    @Query("DELETE FROM Entry WHERE id=:id") suspend fun remove(id:String)
    @Query("DELETE FROM Revision WHERE parent=:id") suspend fun forget(id:String)
}
@Database(entities=[Entry::class,Folder::class,Revision::class],version=1,exportSchema=true)
abstract class Memory:RoomDatabase(){abstract fun notes():Notes}

data class Options(
    val english:Boolean=Locale.getDefault().language=="en", val recognitionEnglish:Boolean=english,
    val name:String="", val calm:Boolean=false, val stars:Boolean=true, val strength:Int=2,
    val pattern:Int=0, val mode:Int=1, val hide:Boolean=true, val lock:Boolean=false,
    val speak:Boolean=true, val voice:String="", val muted:List<Int> = emptyList(),
    val pro:Boolean=false
) {
    fun t(ru:String,en:String)=if(english) en else ru
    fun date(at:Long, pattern:String="d MMM · HH:mm"):String =
        at.local().format(DateTimeFormatter.ofPattern(pattern,if(english) Locale.US else Locale.forLanguageTag("ru")))
    fun modeNames()=if(english) listOf("Notification","Chime","Voice","Vibration","Until dismissed")
        else listOf("Уведомление","Мелодия","Голос","Вибрация","До подтверждения")
    fun priorities()=if(english) listOf("Low","Normal","High","Urgent") else listOf("Низкий","Обычный","Высокий","Срочный")
}
enum class Feature { CORE, EXTRA_THEMES, ADVANCED_AUTOMATION, EXTRA_VOICES, CLOUD_SYNC }
fun Options.includes(feature:Feature)=feature==Feature.CORE || pro
private val Context.settings by preferencesDataStore("remi")
val gson=Gson()
fun Context.store()=(applicationContext as RemiApp).store

@HiltAndroidApp
class RemiApp:Application() {
    @Inject lateinit var store:Store
    override fun onCreate(){
        super.onCreate()
        store.scope.launch {
            store.ready.await()
            store.reconcile()
            WorkManager.getInstance(this@RemiApp).enqueueUniquePeriodicWork("repair",ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<Repair>(6,TimeUnit.HOURS).build())
        }
    }
}
class Repair(c:Context,p:WorkerParameters):CoroutineWorker(c,p){
    override suspend fun doWork():Result {
        val s=applicationContext.store()
        s.ready.await()
        s.reconcile()
        return Result.success()
    }
}
@Singleton
class Store @Inject constructor(@param:ApplicationContext val ctx:Context){
    val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    val db by lazy { Room.databaseBuilder(ctx,Memory::class.java,"memory.db").build() }
    val dao by lazy { db.notes() }
    val options=MutableStateFlow(Options())
    val ready=CompletableDeferred<Unit>()
    private val key=stringPreferencesKey("settings")
    val mutex=Mutex()
    private val configLock=Mutex()
    val message=MutableSharedFlow<String>(extraBufferCapacity=8)
    val folders by lazy { dao.folders().map { overrides -> (presets+overrides).associateBy { it.id }.values.toList() } }
    init {
        scope.launch {
            options.value=runCatching { ctx.settings.data.first()[key]?.let { gson.fromJson(it,Options::class.java) } }.getOrNull() ?: Options()
            ready.complete(Unit)
        }
    }
    fun configure(value:Options){
        options.value=value
        scope.launch { configLock.withLock {
            ctx.settings.edit { it[key]=gson.toJson(options.value) }
            refreshWidgets(ctx,dao.all(),options.value)
        }}
    }
    suspend fun reconcile()=mutex.withLock {
        val all=dao.all()
        all.filter { it.active }.forEach {
            if(it.fired) {
                if(canNotify(ctx) && !posted(ctx,it)) notifyEntry(ctx,it,false)
            } else schedule(ctx,it)
        }
        refreshWidgets(ctx,all,options.value)
    }
    suspend fun change(id:String, transform:(Entry)->Entry):Entry? = mutex.withLock {
        val old=dao.get(id) ?: return@withLock null
        val updated=transform(old)
        if(old==updated) old else commit(old,updated)
    }
    suspend fun save(e:Entry)=mutex.withLock { commit(dao.get(e.id),e) }
    private suspend fun commit(old:Entry?, entry:Entry):Entry {
        val n=entry.copy(updated=System.currentTimeMillis())
        db.withTransaction {
            if(old!=null) dao.add(Revision(parent=old.id,time=old.updated,json=gson.toJson(old)))
            dao.put(n)
        }
        if(old?.active==true) unschedule(ctx,old)
        if(n.active) {
            if(n.fired) notifyEntry(ctx,n,false) else schedule(ctx,n)
        }
        refreshWidgets(ctx,dao.all(),options.value)
        return n
    }
    suspend fun fire(id:String, due:Long)=mutex.withLock {
        val n=dao.get(id) ?: return@withLock
        if(!n.active || n.due!=due || n.fired) return@withLock
        dao.put(n.copy(fired=true))
        notifyEntry(ctx,n,true)
        refreshWidgets(ctx,dao.all(),options.value)
    }
    suspend fun purge(id:String)=mutex.withLock {
        val old=dao.get(id) ?: return@withLock
        if(old.status!="trash") return@withLock
        val media=(dao.history(id).map { gson.fromJson(it.json,Entry::class.java) }+old).flatMap { listOf(it.audio,it.photo) }
        db.withTransaction { dao.remove(id);dao.forget(id) }
        media.distinct().filter { it.isNotBlank() }.forEach { ctx.getFileStreamPath(it).delete() }
    }
    suspend fun perform(cmd:Command,raw:String, audio:String=""):String {
        val o=options.value
        val all=dao.all().filter { it.live }
        fun t(r:String,e:String)=o.t(r,e)
        when(cmd.type){
            IntentType.CLARIFY -> return cmd.question
            IntentType.FIND,IntentType.TODAY -> {
                val list=all.filter {
                    if(cmd.type==IntentType.TODAY) it.isTask && (it.due==0L || it.due.local().toLocalDate()==LocalDate.now())
                    else it.matches(cmd.text) && (cmd.day=="" || it.created.local().toLocalDate().toString()==cmd.day) &&
                        (!cmd.evening || it.created.local().hour>=18)
                }
                VoiceBus.results.value=cmd
                return list.take(4).joinToString(". ") { it.title.take(100) }.ifBlank { t("Ничего не найдено","No matches") }
            }
            IntentType.SNOOZE,IntentType.DONE -> {
                val task=all.singleOrNull { it.fired } ?: return t("Выбери одно активное напоминание на экране","Select a ringing reminder first")
                change(task.id) { if(!it.fired) it else if(cmd.type==IntentType.DONE) it.complete() else it.snooze(cmd.at) }
                return if(cmd.type==IntentType.DONE) t("Готово","Done") else t("Перенесла на ","Snoozed to ")+o.date(cmd.at)
            }
            else -> Unit
        }
        val list=cmd.type==IntentType.LIST
        val content=cmd.text
        val n=Entry(title=if(list) t("Покупки","Shopping") else content.lineSequence().first().take(100).replaceFirstChar { it.uppercase() },
            body=when { list -> content.lines().joinToString("\n") { "[ ] "+it }
                content.length>100 || '\n' in content -> content
                else -> "" },
            type=when(cmd.type){IntentType.LIST->"list";IntentType.TASK->"task";else->"note"},
            priority=cmd.priority, category=cmd.category,due=cmd.at,repeatDays=cmd.repeatDays,
            mode=o.mode,transcript=raw,audio=audio)
        save(n)
        return if(n.due>0) when {
            !canNotify(ctx) -> t("Сохранено. Включи уведомления","Saved. Enable notifications")
            !exact(ctx) -> t("Сохранено. Разреши точные сигналы","Saved. Allow exact alarms")
            else -> {
                val minutes=(n.due-System.currentTimeMillis()+30000)/60000
                if(minutes==15L && Regex("через|in ",RegexOption.IGNORE_CASE).containsMatchIn(raw))
                    t("Хорошо, напомню через 15 минут","I'll remind you in fifteen minutes")
                else t("Хорошо, напомню ","I'll remind you ")+o.date(n.due,"d MMMM, HH:mm")
            }
        } else t("Запомнила","Saved")
    }
}
fun Entry.complete():Entry {
    if(repeatDays>0 && due>0) {
        val next=nextOccurrence(if(anchor>0) anchor else due,repeatDays,System.currentTimeMillis())
        return copy(due=next,anchor=next,fired=false)
    }
    return copy(status="done",fired=false)
}
fun Entry.snooze(at:Long)=copy(due=at,fired=false)
@HiltViewModel
class HubModel @Inject constructor(val store:Store):ViewModel(){
    val router=Router()
    val entries=flow { emitAll(store.dao.observe()) }.flowOn(Dispatchers.IO).stateIn(viewModelScope,SharingStarted.WhileSubscribed(5000),emptyList())
    val folders=flow { emitAll(store.folders) }.flowOn(Dispatchers.IO).stateIn(viewModelScope,SharingStarted.WhileSubscribed(5000),presets)
    fun run(block:suspend Store.()->Unit) {
        store.scope.launch {
            try { store.block() }
            catch(e:Exception) {
                android.util.Log.e("REMI","Operation failed",e)
                store.message.emit(store.options.value.t("Не удалось выполнить действие","Action failed"))
            }
        }
    }
}
