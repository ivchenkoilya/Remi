package app.remi

import android.Manifest
import android.annotation.SuppressLint
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.media.*
import android.os.*
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject
import org.vosk.*
import java.io.*
import java.nio.*
import java.util.UUID
import java.util.zip.ZipInputStream
import kotlin.math.*

enum class Phase { IDLE, WAKING, LISTENING, PROCESSING, SAVED, ERROR }
data class Feedback(val phase:Phase=Phase.IDLE,val text:String="",val level:Float=0f)
object VoiceBus {
    val ui=MutableStateFlow(Feedback())
    val background=MutableStateFlow(false)
    val results=MutableStateFlow<Command?>(null)
    val running=MutableStateFlow(false)
    @Volatile var finish=false
    @Volatile var manual=false
}
fun Context.microphone()=checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED
fun Context.activate(action:String){
    if(action=="off") {
        stopService(Intent(this,Voice::class.java))
        VoiceBus.ui.value=Feedback()
    } else if(VoiceBus.running.value) {
        if(VoiceBus.ui.value.phase==Phase.LISTENING) VoiceBus.finish=true
        else if(VoiceBus.background.value && action=="listen") VoiceBus.manual=true
    } else runCatching {
        startForegroundService(Intent(this,Voice::class.java).setAction(action))
    }.onFailure { VoiceBus.ui.value=Feedback(Phase.ERROR,it.localizedMessage.orEmpty()) }
}
internal fun modelDir(c:Context,en:Boolean):File {
    val lang=if(en) "en" else "ru"
    val dir=File(c.noBackupFilesDir,"speech-v1-"+lang)
    if(File(dir,"ready").isFile) return dir
    dir.mkdirs()
    ZipInputStream(c.assets.open(lang+".zip")).use { zip ->
        while(true){
            val entry=zip.nextEntry ?: break
            if(entry.isDirectory) continue
            val file=File(dir,entry.name.substringAfter('/'))
            require(file.canonicalPath.startsWith(dir.canonicalPath+"/"))
            file.parentFile?.mkdirs()
            file.outputStream().use { zip.copyTo(it) }
        }
    }
    File(dir,"ready").createNewFile()
    return dir
}
internal fun saveWav(c:Context,pcm:ByteArray):String{
    val file=UUID.randomUUID().toString()+".wav"
    val buf=ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
    buf.put("RIFF".toByteArray()).putInt(36+pcm.size).put("WAVEfmt ".toByteArray())
        .putInt(16).putShort(1).putShort(1).putInt(16000).putInt(32000).putShort(2)
        .putShort(16).put("data".toByteArray()).putInt(pcm.size)
    c.openFileOutput(file,Context.MODE_PRIVATE).use { it.write(buf.array());it.write(pcm) }
    return file
}
class Voice:Service(){
    private val job=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    private var worker:Job?=null
    private var wake:PowerManager.WakeLock?=null
    override fun onBind(intent:Intent?)=null
    private fun report(phase:Phase,text:String="",level:Float=0f){ VoiceBus.ui.value=Feedback(phase,text,level) }
    private fun notice(text:String):Notification {
        val o=store().options.value
        notices().createNotificationChannel(NotificationChannel(MIC_CHANNEL,"REMI Voice",NotificationManager.IMPORTANCE_LOW))
        return NotificationCompat.Builder(this,MIC_CHANNEL).setContentTitle("REMI Voice").setContentText(text)
            .setOngoing(true).setOnlyAlertOnce(true).setSmallIcon(R.drawable.wave).setContentIntent(openPage(this,"listen"))
            .addAction(0,o.t("Отключить","Stop"),PendingIntent.getService(this,12,
                Intent(this,Voice::class.java).setAction("off"),FLAGS)).build()
    }
    @SuppressLint("WakelockTimeout")
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        val mode=intent?.action
        if(mode=="off" || !microphone()) { stopSelf();return START_NOT_STICKY }
        if(worker?.isActive==true) return START_NOT_STICKY
        val bg=mode=="background"
        val o=store().options.value
        val label=if(bg) o.t("Жду «Эй, Реми»","Waiting for “Hey, Remi”") else o.t("Слушаю","Listening")
        try {
            startForeground(620,notice(label))
        } catch(e:Exception) {
            report(Phase.ERROR,o.t("Микрофон недоступен","Microphone unavailable"));stopSelf();return START_NOT_STICKY
        }
        VoiceBus.background.value=bg
        VoiceBus.running.value=true
        VoiceBus.manual=false
        VoiceBus.finish=false
        report(Phase.WAKING,o.t("Готовлю микрофон…","Getting ready…"))
        wake=getSystemService(PowerManager::class.java)!!.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"REMI:voice").apply {
            if(bg) acquire() else acquire(180000L)
        }
        worker=job.launch {
            try {
                Model(modelDir(this@Voice,o.recognitionEnglish).path).use { model ->
                    val grammar=if(o.recognitionEnglish) """["hey remi","hey remy","[unk]"]""" else """["эй реми","[unk]"]"""
                    Recognizer(model,16000f,grammar).use { detector ->
                        Recognizer(model,16000f).use { recognizer ->
                            record { mic ->
                                do {
                                    if(bg){
                                        report(Phase.IDLE,label)
                                        notices().notify(620,notice(label))
                                        waitWake(mic,detector,o.recognitionEnglish)
                                        notices().notify(620,notice(o.t("Слушаю","Listening")))
                                    }
                                    val current=store().options.value
                                    pulse(if(bg) Cue.WAKE else Cue.START)
                                    listen(mic,recognizer,current,mode=="audio",bg)
                                    if(bg) { delay(650); mic.startRecording() }
                                } while(bg && isActive)
                            }
                        }
                    }
                }
            } catch(e:CancellationException){ throw e }
            catch(e:Throwable) {
                android.util.Log.e("Voice","Audio failed",e)
                pulse(Cue.ERROR)
                report(Phase.ERROR,o.t("Проверь доступ к микрофону и свободное место","Check microphone access and storage"))
            } finally { stopSelf() }
        }
        return START_NOT_STICKY
    }
    @SuppressLint("MissingPermission")
    private suspend fun record(block:suspend (AudioRecord)->Unit){
        val channel=AudioFormat.CHANNEL_IN_MONO
        val format=AudioFormat.ENCODING_PCM_16BIT
        val mic=AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,16000,channel,format,
            maxOf(AudioRecord.getMinBufferSize(16000,channel,format)*4,64000))
        try {
            check(mic.state==AudioRecord.STATE_INITIALIZED)
            mic.startRecording()
            check(mic.recordingState==AudioRecord.RECORDSTATE_RECORDING)
            block(mic)
        } finally { mic.release() }
    }
    private suspend fun waitWake(mic:AudioRecord,detector:Recognizer,en:Boolean){
        detector.reset()
        val chunk=ByteArray(3200)
        while(!VoiceBus.manual) {
            currentCoroutineContext().ensureActive()
            val n=mic.read(chunk,0,chunk.size)
            check(n>0)
            val end=detector.acceptWaveForm(chunk,n)
            val words=if(end) JSONObject(detector.result).optString("text")
                else JSONObject(detector.partialResult).optString("partial")
            if(if(en) words.endsWith("hey remi")||words.endsWith("hey remy") else words.endsWith("эй реми")) break
        }
        VoiceBus.manual=false
    }
    private suspend fun listen(mic:AudioRecord,rec:Recognizer,o:Options,keep:Boolean,bg:Boolean,previous:String?=null) {
        var prompted=false
        val pcm=ByteArrayOutputStream()
        val chunk=ByteArray(3200)
        rec.reset()
        VoiceBus.finish=false
        var partial=""
        var count=0
        var total=0
        val text=StringBuilder()
        while(!VoiceBus.finish && total<(if(keep) 32000*120 else 32000*25)){
            currentCoroutineContext().ensureActive()
            val n=mic.read(chunk,0,chunk.size)
            check(n>0)
            if(keep) pcm.write(chunk,0,n)
            total+=n
            count+=n
            val end=rec.acceptWaveForm(chunk,n)
            if(end) {
                val segment=JSONObject(rec.result).optString("text")
                if(segment.isNotEmpty()) text.append(segment).append(' ')
                partial=""
                if(!keep && text.isNotBlank()) break
            } else partial=JSONObject(rec.partialResult).optString("partial")
            val level=(1 until n step 16).maxOfOrNull { abs(chunk[it].toInt()) } ?: 0
            report(Phase.LISTENING,(text.toString()+partial).ifBlank {
                if(keep) o.t("Запись · нажми, чтобы закончить","Recording · tap to finish") else o.t("Слушаю…","Listening…")
            },min(1f,level/28f))
            if(bg && previous==null && !prompted && count>=38400 && partial.isBlank() && text.isEmpty()){
                prompted=true
                mic.stop()
                speak(this,o.t("Слушаю","I'm listening"),o)
                rec.reset();mic.startRecording(); count=0
            }
            if(!keep && count>32000*8 && partial.isBlank() && text.isEmpty()) break
        }
        mic.stop()
        report(Phase.PROCESSING,o.t("Распознаю…","Processing…"))
        pulse(Cue.STOP)
        text.append(JSONObject(rec.finalResult).optString("text"))
        val response=text.toString().trim()
        val raw=if(previous==null) response else Commands.clarify(previous,response)
        if(previous!=null && response.lowercase() in listOf("отмена","отмени","cancel","stop")){
            report(Phase.IDLE)
            return
        }
        val cmd=if(keep) Command(IntentType.NOTE,raw.ifBlank { o.t("Голосовая запись","Voice note") },category=Commands.classify(raw))
            else Commands.parse(raw,en=o.english)
        val restricted=(bg || hidden(this,o)) && (o.lock || hidden(this,o)) && cmd.type in listOf(IntentType.TODAY,IntentType.FIND,IntentType.DONE,IntentType.SNOOZE)
        val reply=if(restricted) o.t("Сначала разблокируй телефон","Please unlock your phone first")
            else store().perform(cmd,raw,if(keep) saveWav(this,pcm.toByteArray()) else "")
        val error=cmd.type==IntentType.CLARIFY || restricted
        if(cmd.type==IntentType.CLARIFY && raw.isNotBlank()) {
            if(previous==null && o.speak && !VoiceBus.finish){
                report(Phase.PROCESSING,cmd.question)
                speak(this,cmd.question,o)
                currentCoroutineContext().ensureActive()
                mic.startRecording()
                listen(mic,rec,o,false,bg,raw)
                return
            }
            VoiceBus.results.value=cmd
        }
        pulse(if(error) Cue.ERROR else Cue.SAVE)
        report(if(error) Phase.ERROR else Phase.SAVED,reply)
        speak(this,reply,o)
    }
    override fun onDestroy(){
        job.cancel()
        if(wake?.isHeld==true) wake?.release()
        VoiceBus.running.value=false
        VoiceBus.background.value=false
        if(VoiceBus.ui.value.phase !in listOf(Phase.SAVED,Phase.ERROR)) report(Phase.IDLE)
        super.onDestroy()
    }
}
