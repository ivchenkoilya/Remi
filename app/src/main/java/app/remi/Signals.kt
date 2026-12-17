package app.remi

import android.annotation.SuppressLint
import android.app.*
import android.content.*
import android.media.*
import android.net.Uri
import android.os.*
import android.speech.tts.*
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.*
import java.util.*
import kotlin.coroutines.resume

const val FLAGS=PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
const val MIC_CHANNEL="voice"
fun Context.notices():NotificationManager=getSystemService(NotificationManager::class.java)!!
fun exact(c:Context)=Build.VERSION.SDK_INT<31 || c.getSystemService(AlarmManager::class.java)!!.canScheduleExactAlarms()
fun canNotify(c:Context)=c.notices().areNotificationsEnabled()
fun posted(c:Context,n:Entry)=c.notices().activeNotifications.any { it.tag==n.id }

enum class Cue(val sound:Int,val ticks:LongArray){
    WAKE(R.raw.wake,longArrayOf(0,30)), START(R.raw.start,longArrayOf(0,12)),
    STOP(R.raw.stop,longArrayOf(0,14)), SAVE(R.raw.saved,longArrayOf(0,22)),
    ERROR(R.raw.error,longArrayOf(0,42,45,20)), ALERT(R.raw.alert,longArrayOf(0,300,150,300)),
    DONE(R.raw.finish,longArrayOf(0,14,55,18)), TAP(0,longArrayOf(0,9)),
    REMOVE(0,longArrayOf(0,32,28,12)), TAB(0,longArrayOf(0,7))
}
fun Context.pulse(cue:Cue=Cue.TAP){
    val o=store().options.value
    if(o.strength>0) runCatching {
        val vibrator=getSystemService(Vibrator::class.java)!!
        val values=IntArray(cue.ticks.size) { if(it%2==0) 0 else if(vibrator.hasAmplitudeControl()) o.strength*78 else -1 }
        vibrator.vibrate(VibrationEffect.createWaveform(cue.ticks,values,-1))
    }
    if(cue.sound!=0 && cue.ordinal !in o.muted) runCatching {
        MediaPlayer.create(applicationContext,cue.sound)?.apply {
            setOnCompletionListener { it.release() }
            setOnErrorListener { mp,_,_->mp.release();true }
            start()
        }
    }
}
fun launchIntent(c:Context, page:String, id:String="")=Intent(c,MainActivity::class.java)
    .setAction("app.remi."+page).putExtra("entry",id)
    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
fun openPage(c:Context,page:String,id:String=""):PendingIntent=PendingIntent.getActivity(c,id.hashCode(),launchIntent(c,page,id),FLAGS)
private fun event(c:Context,n:Entry,action:String)=PendingIntent.getBroadcast(c,0,
    Intent(c,AlarmEvents::class.java).setAction(action).setData(Uri.parse("remi://event/"+n.id))
        .putExtra("due",n.due),FLAGS)
@SuppressLint("ScheduleExactAlarm")
fun schedule(c:Context,n:Entry){
    val am=c.getSystemService(AlarmManager::class.java)!!
    val operation=event(c,n,"fire")
    val whenAt=maxOf(n.due,System.currentTimeMillis()+300)
    if(exact(c)) try {
        am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,whenAt,operation)
        return
    } catch(_:SecurityException) { }
    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,whenAt,operation)
}
fun unschedule(c:Context,n:Entry){
    c.getSystemService(AlarmManager::class.java)!!.cancel(event(c,n,"fire"))
    c.notices().cancel(n.id,800)
    if(Ring.id==n.id) c.stopService(Intent(c,Ring::class.java))
}
val alarmAttributes:AudioAttributes get()=AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
fun pattern(o:Options)=when(o.pattern) {
    1 -> longArrayOf(0,60,65,60,65,100)
    2 -> longArrayOf(0,700,400,700)
    else -> Cue.ALERT.ticks
}
fun hidden(c:Context,o:Options)=(o.hide || o.lock) && c.getSystemService(KeyguardManager::class.java)!!.isDeviceLocked
fun notifyEntry(c:Context,n:Entry,play:Boolean) {
    if(!canNotify(c)) return
    val o=c.store().options.value
    val sound=play && n.mode!=0 && n.mode!=3 && Cue.ALERT.ordinal !in o.muted
    val vibrate=play && o.strength>0 && n.mode!=0
    val loop=sound && n.mode==4 && exact(c)
    val channel="remi_${n.mode}_${loop}_${sound}_${vibrate}_${o.pattern}_${play}"
    val nm=c.notices()
    nm.createNotificationChannel(NotificationChannel(channel,o.modeNames()[n.mode],NotificationManager.IMPORTANCE_HIGH).apply {
        setSound(if(sound && !loop) Uri.parse("android.resource://"+c.packageName+"/raw/alert") else null,alarmAttributes)
        if(vibrate) vibrationPattern=pattern(o)
        enableVibration(vibrate)
    })
    val label=o.t("Напоминание","Reminder")
    val private=o.hide||o.lock
    val b=NotificationCompat.Builder(c,channel).setSmallIcon(R.drawable.wave)
        .setContentTitle(if(o.lock) label else n.title).setContentText(if(o.lock) "REMI" else n.body.ifBlank { o.date(n.due) })
        .setContentIntent(openPage(c,"alert",n.id)).setCategory(NotificationCompat.CATEGORY_ALARM)
        .setOngoing(true).setOnlyAlertOnce(true)
        .setVisibility(if(private) NotificationCompat.VISIBILITY_PRIVATE else NotificationCompat.VISIBILITY_PUBLIC)
        .setPublicVersion(NotificationCompat.Builder(c,channel).setSmallIcon(R.drawable.wave).setContentTitle(label).build())
    if(!o.lock) {
        b.addAction(0,o.t("Готово","Done"),event(c,n,"done"))
        b.addAction(0,"+5 "+o.t("мин","min"),event(c,n,"5"))
        b.addAction(0,"+15 "+o.t("мин","min"),event(c,n,"15"))
    }
    val notification=b.build()
    if(sound && n.mode==4 && !loop) notification.flags=notification.flags or Notification.FLAG_INSISTENT
    nm.notify(n.id,800,notification)
    if(loop) runCatching {
        c.startForegroundService(Intent(c,Ring::class.java).putExtra("id",n.id).putExtra("channel",channel))
    }.onFailure {
        nm.cancel(n.id,800)
        notifyEntry(c,n.copy(mode=1),true)
    }
    if(n.mode==2 && play) {
        c.store().scope.launch {
            if(sound) delay(2700)
            if(c.store().dao.get(n.id)?.fired==true) {
                val text=if(hidden(c,o)||o.lock) label else o.name.takeIf{it.isNotBlank()}?.plus(", ").orEmpty()+label+". "+n.title
                speak(c,text,o,true)
            }
        }
    }
}
class Ring:Service(){
    companion object { @Volatile var id="" }
    private var player:MediaPlayer?=null
    override fun onBind(intent:Intent?)=null
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        id=intent?.getStringExtra("id").orEmpty()
        val channel=intent?.getStringExtra("channel") ?: return START_NOT_STICKY
        val nm=NotificationCompat.Builder(this,channel).setSmallIcon(R.drawable.wave)
            .setContentTitle(store().options.value.t("Остановить сигнал","Stop alarm"))
            .setContentIntent(openPage(this,"alert",id)).setOngoing(true)
            .addAction(0,store().options.value.t("Тише","Silence"),PendingIntent.getBroadcast(this,1,
                Intent(this,AlarmEvents::class.java).setAction("silence"),FLAGS)).build()
        startForeground(830,nm)
        player?.release()
        player=MediaPlayer.create(this,R.raw.alert,alarmAttributes,AudioManager.AUDIO_SESSION_ID_GENERATE)?.apply {
            isLooping=true
            start()
        }
        store().scope.launch { if(store().dao.get(id)?.fired!=true) stopSelf(startId) }
        return START_NOT_STICKY
    }
    override fun onDestroy(){player?.release();id="";super.onDestroy()}
}
class AlarmEvents:BroadcastReceiver(){
    override fun onReceive(c:Context,i:Intent){
        val result=goAsync()
        val s=c.store()
        s.scope.launch {
            try {
                s.ready.await()
                val id=i.data?.lastPathSegment.orEmpty()
                val due=i.getLongExtra("due",0)
                when(i.action) {
                    "fire" -> {
                        s.fire(id,due)
                        // Keep the receiver's process alive for the beginning of offline TTS.
                        if (s.dao.get(id)?.mode==2) delay(6500)
                    }
                    "silence" -> c.stopService(Intent(c,Ring::class.java))
                    "5","15","done" -> if(!s.options.value.lock) s.change(id) {
                        if(!it.fired || it.due!=due) it else if(i.action=="done") it.complete()
                        else it.snooze(System.currentTimeMillis()+i.action!!.toLong()*60000)
                    }
                    else -> s.reconcile()
                }
            } finally { result.finish() }
        }
    }
}
suspend fun speak(c:Context,text:String,o:Options,alarm:Boolean=false) {
    if(!alarm && !o.speak) return
    withContext(Dispatchers.Main) {
        val init=CompletableDeferred<Int>()
        val tts=TextToSpeech(c.applicationContext) { init.complete(it) }
        try {
            withTimeoutOrNull(14000) {
                if(init.await()!=TextToSpeech.SUCCESS) return@withTimeoutOrNull
                val lang=if(o.english) "en" else "ru"
                val voices=tts.voices.orEmpty().filter { it.locale.language==lang && !it.isNetworkConnectionRequired }
                val voice=voices.find { it.name==o.voice } ?: voices.firstOrNull() ?: return@withTimeoutOrNull
                tts.voice=voice
                if(alarm) tts.setAudioAttributes(alarmAttributes)
                val done=CompletableDeferred<Unit>()
                tts.setOnUtteranceProgressListener(object:UtteranceProgressListener(){
                    override fun onStart(id:String?)=Unit
                    override fun onDone(id:String?){done.complete(Unit)}
                    override fun onError(id:String?){done.complete(Unit)}
                })
                if(tts.speak(text,TextToSpeech.QUEUE_FLUSH,null,"remi")==TextToSpeech.SUCCESS) done.await()
            }
        } finally { tts.stop();tts.shutdown() }
    }
}
