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

import android.net.Uri
import android.os.*
import android.provider.Settings
import android.speech.tts.TextToSpeech
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts

@Composable fun Toggle(label:String,on:Boolean,change:(Boolean)->Unit){
    val c=LocalContext.current
    Row(Modifier.fillMaxWidth().heightIn(min=48.dp).clickable{c.pulse();change(!on)},verticalAlignment=Alignment.CenterVertically){
        Text(label,Modifier.weight(1f).padding(end=10.dp),fontSize=16.sp)
        Switch(checked=on,onCheckedChange={c.pulse();change(it)},colors=SwitchDefaults.colors(checkedTrackColor=Electric,checkedThumbColor=White))
    }
}
@Composable fun SettingLink(label:String,status:String="",problem:Boolean=false,click:()->Unit){
    val c=LocalContext.current
    Row(Modifier.fillMaxWidth().heightIn(min=46.dp).clickable { c.pulse();click() },horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.CenterVertically){
        Text(label,Modifier.weight(1f),fontSize=16.sp)
        Text(status,color=if(problem) Pink else Sky,fontSize=14.sp,maxLines=2)
        Glyph("right",Sky,17)
    }
}
@Composable fun SettingsTab(a:MainActivity,nav:Router,folders:List<Folder>){
    val vm=a.vm
    val store=vm.store
    val o=O
    fun t(ru:String,en:String)=o.t(ru,en)
    fun set(n:Options)=store.configure(n)
    val bg by VoiceBus.background.collectAsState()
    val uri=Uri.parse("package:"+a.packageName)
    fun appInfo() { a.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,uri)) }
    val version=a.resumed
    val mic=remember(version){a.microphone()}
    val notify=remember(version){canNotify(a)}
    val alarms=remember(version){exact(a)}
    val battery=remember(version){a.getSystemService(PowerManager::class.java)!!.isIgnoringBatteryOptimizations(a.packageName)}
    val blocked=remember(version){a.notices().notificationChannels.any { it.id.startsWith("remi_") && it.importance==0 }}
    val export=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { target->
        if(target!=null) vm.run { exportTo(target);message.emit(t("Копия сохранена","Backup saved")) }
    }
    val import=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){ target->
        if(target!=null) vm.run { importFrom(target);message.emit(t("Импорт завершён","Import complete")) }
    }
    var voicePanel by remember { mutableStateOf(false) }
    var soundPanel by remember { mutableStateOf(false) }
    var askImport by remember { mutableStateOf(false) }
    val ok=t("Есть","Allowed")
    val missing=t("Нет","Off")
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(18.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
        item { PageTitle(t("Настройки","Settings"),nav) }
        item { Glass(accent=true){
            Header(t("Голосовой помощник","Voice assistant"))
            Toggle(if(o.recognitionEnglish) "Hey, Remi" else "Эй, Реми",bg){
                if(it) a.permission("background") else a.activate("off")
            }
            Text(if(bg) t("Микрофон активен. Отключить его можно в уведомлении.","Microphone active. Stop it from the notification.")
                else t("Фоновый режим расходует заряд. До вызова звук не сохраняется.","Wake mode uses battery. No ambient audio is saved."),fontSize=14.sp,color=Sky)
            Text(t("Язык распознавания","Recognition language"),color=Muted)
            Chips {listOf("Русский","English").forEachIndexed{i,v->
                Tag(v,o.recognitionEnglish==(i==1)){ if(bg) a.activate("off");set(o.copy(recognitionEnglish=i==1)) }
            }}
            Toggle(t("Голосовые ответы","Speak confirmations"),o.speak){set(o.copy(speak=it))}
            SettingLink(t("Голос озвучивания","Speech voice")){voicePanel=true}
        } }
        item { Glass {
            Header(t("Диагностика","Diagnostics"))
            SettingLink(t("Уведомления","Notifications"),if(!notify) missing else if(blocked) t("Частично","Partial") else ok,!notify||blocked){
                if(!notify && Build.VERSION.SDK_INT>=33 && a.shouldShowRequestPermissionRationale(android.Manifest.permission.POST_NOTIFICATIONS)) a.permission()
                else runCatching {a.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,a.packageName))}.onFailure{appInfo()}
            }
            SettingLink(t("Точные сигналы","Exact alarms"),if(alarms) ok else missing,!alarms){
                if(Build.VERSION.SDK_INT>=31) runCatching { a.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,uri)) }.onFailure {appInfo()}
                else appInfo()
            }
            SettingLink(t("Микрофон","Microphone"),if(mic) ok else missing,!mic){appInfo()}
            SettingLink(t("Экономия заряда","Battery restrictions"),if(battery) t("Без ограничений","Unrestricted") else t("Проверить","Review")){appInfo()}
            Text(t("В One UI проверь раздел «Батарея» и список спящих приложений. После перезагрузки включи «Эй, Реми» вручную.",
                "Check battery settings and sleeping apps in One UI. Start wake mode manually after a restart."),fontSize=14.sp,color=Muted)
            if(!alarms || !notify) Text(t("Без разрешений сигнал может опоздать или не появиться.","Missing permissions may delay or block alerts."),color=Pink)
        } }
        item {Glass {
            Header(t("Внешний вид","Appearance"))
            Field(o.name,t("Как тебя называть?","Your name")){set(o.copy(name=it.take(32)))}
            Chips { listOf("Русский","English").forEachIndexed { i,v ->Tag(v,o.english==(i==1)){set(o.copy(english=i==1,voice=""))} } }
            Toggle(t("Звёзды","Stars"),o.stars){set(o.copy(stars=it))}
            Toggle(t("Уменьшить движение","Reduce motion"),o.calm){set(o.copy(calm=it))}
            Header(t("Категории","Categories"),t("Добавить","Add")){nav.categoryEdit=Folder(folders.maxOf{it.id}+1)}
            Chips { folders.forEach { f->Tag(f.label(o.english),icon=symbols[f.icon],tint=colors[f.color]) {nav.categoryEdit=f} } }
        }}
        item {Glass {
            Header(t("Напоминания","Reminders"))
            Text(t("Сигнал по умолчанию","Default alert"),color=Muted)
            Chips {o.modeNames().forEachIndexed{i,v->Tag(v,o.mode==i){set(o.copy(mode=i))}}}
            SettingLink(t("Звуки REMI","REMI sounds")){soundPanel=true}
            Text(t("Сила отклика","Haptic strength"),color=Muted)
            Chips { (if(o.english) listOf("Off","Light","Medium","Strong") else listOf("Выкл.","Слабо","Средне","Сильно")).forEachIndexed{i,v->
                Tag(v,o.strength==i){set(o.copy(strength=i));a.pulse(Cue.DONE)}
            } }
            Text(t("Вибрация напоминания","Alarm vibration"),color=Muted)
            Chips { (if(o.english) listOf("Double","Short","Long") else listOf("Двойная","Короткая","Длинная")).forEachIndexed{i,v->
                Tag(v,o.pattern==i){set(o.copy(pattern=i))}
            } }
        }}
        item {Glass {
            Header(t("Конфиденциальность","Privacy"))
            Toggle(t("Биометрия или код устройства","Biometrics or device PIN"),o.lock){ enabled->
                a.unlock{ if(enabled) a.activate("off");set(o.copy(lock=enabled)) }
            }
            Toggle(t("Скрывать на экране блокировки","Hide when locked"),o.hide){set(o.copy(hide=it))}
            Header(t("Резервная копия","Backup"))
            Text(t("ZIP включает записи, историю, категории и вложения. Архив не зашифрован. Храни его в защищённом месте.",
                "ZIP includes notes, revisions, categories and media. Keep the unencrypted archive in a safe place."),fontSize=14.sp,color=Muted)
            Chips {
                Tag(t("Экспорт ZIP","Export ZIP")){export.launch("REMI-"+LocalDate.now()+".zip")}
                Tag(t("Импорт","Import")){askImport=true}
            }
        }}
        item {Glass {
            Header("REMI · 1.0.0")
            Text("BLUE NEBULA EDITION",color=Sky,letterSpacing=2.sp,fontSize=13.sp)
            Text(t("Распознавание на устройстве · Vosk\nСинтез речи · Android TTS","On-device recognition · Vosk\nSpeech synthesis · Android TTS"),color=Muted)
            SettingLink(t("Лицензии моделей","Model licenses"),"Apache 2.0"){runCatching{a.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://alphacephei.com/vosk/models")))}}
        }}
    }
    if(askImport) DialogPanel(t("Импорт копии","Import backup"),{askImport=false}){
        Text(t("Записи добавятся как новые. Возможны дубликаты. Просроченные напоминания попадут в архив.","Notes will be added as copies. Duplicates are possible. Past reminders will be archived."))
        Primary(t("Выбрать ZIP","Choose ZIP")){askImport=false;import.launch(arrayOf("application/zip","application/octet-stream"))}
    }
    nav.categoryEdit?.let { f->
        DialogPanel(t("Категория","Category"),{nav.categoryEdit=null}){
            Field(f.name,f.label(o.english)){nav.categoryEdit=f.copy(name=it.take(42))}
            Chips {symbols.forEachIndexed{i,v->Tap(v,v,if(i==f.icon) White else Sky,if(i==f.icon) Electric else Space){nav.categoryEdit=f.copy(icon=i)}}}
            Chips {colors.forEachIndexed{i,color->Tap(if(i==f.color) "check" else "spark","$i",Space,color){nav.categoryEdit=f.copy(color=i)}}}
            Primary(t("Сохранить","Save"),enabled=f.id<9 || f.name.isNotBlank()){vm.run { dao.put(f) };nav.categoryEdit=null}
        }
    }
    if(soundPanel) DialogPanel(t("Звуки","Sounds"),{soundPanel=false}){
        (if(o.english) listOf("Wake","Record","Stop","Save","Error","Alarm","Completed")
        else listOf("Активация","Начало записи","Конец записи","Сохранение","Ошибка","Сигнал","Выполнение")).forEachIndexed { i,v->
            Toggle(v,i !in o.muted){enabled->set(o.copy(muted=if(enabled) o.muted-i else o.muted+i));if(enabled) a.pulse(Cue.entries[i])}
        }
    }
    if(voicePanel) DialogPanel(t("Офлайн-голоса","Offline voices"),{voicePanel=false}){
        var voices by remember { mutableStateOf<List<String>?>(null) }
        val scope=rememberCoroutineScope()
        DisposableEffect(Unit){
            var tts:TextToSpeech?=null
            tts=TextToSpeech(a){status->
                voices=if(status==TextToSpeech.SUCCESS) tts?.voices.orEmpty().filter {
                    it.locale.language==if(o.english) "en" else "ru"
                }.filter { !it.isNetworkConnectionRequired }.map { it.name }.sorted() else emptyList()
            }
            onDispose { tts.shutdown() }
        }
        if(voices?.isEmpty()==true) Text(t("Установи голос в настройках синтеза речи Android.","Install a voice in Android speech settings."))
        voices?.forEach { v ->
            SettingLink(v,if(o.voice==v) "✓" else ""){val cfg=o.copy(voice=v);set(cfg);scope.launch {speak(a,t("Слушаю","I'm listening"),cfg.copy(speak=true))}}
        }
    }
}
