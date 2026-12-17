package app.remi

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File

@RunWith(AndroidJUnit4::class)
class PhoneTest {
    private val context:Context get()=InstrumentationRegistry.getInstrumentation().targetContext
    private val s get()=context.store()
    @Test fun persistenceAndAlerts()=runBlocking {
        s.ready.await()
        val a=s.save(Entry(title="Проверка",body="Тест"))
        assertEquals("Тест",s.dao.get(a.id)!!.body)
        s.change(a.id){it.copy(status="trash")}
        assertEquals("trash",s.dao.get(a.id)!!.status)
        s.change(a.id){it.copy(status="open")}
        assertEquals(2,s.dao.history(a.id).size)
        val command=Commands.parse("Напомни мне через 15 минут позвонить маме")
        assertTrue(command.at-System.currentTimeMillis() in 895000..900000)
        val n=s.save(Entry(title=command.text,due=command.at,type="task",mode=0))
        s.fire(n.id,n.due-1)
        assertFalse(s.dao.get(n.id)!!.fired)
        s.fire(n.id,n.due)
        assertTrue(s.dao.get(n.id)!!.fired)
        s.perform(Commands.parse("Отложи на пять минут"),"")
        val snoozed=s.dao.get(n.id)!!
        assertFalse(snoozed.fired)
        assertTrue(snoozed.due-System.currentTimeMillis() in 280000..300000)
        s.fire(n.id,snoozed.due)
        s.perform(Commands.parse("Я уже сделал"),"")
        assertEquals("done",s.dao.get(n.id)!!.status)
        for(e in listOf(n,a)){s.change(e.id){it.copy(status="trash")};s.purge(e.id)}
    }
    // Run only on a disposable emulator with a synthetic PCM fixture.
    @Test fun russianAudio(){
        val file=File(context.filesDir,"probe.raw")
        Assume.assumeTrue(file.exists())
        val raw=file.readBytes()+ByteArray(32000)
        Model(modelDir(context,false).path).use { model->
            fun decode(r:Recognizer):String=r.use {
                val words=mutableListOf<String>()
                val bytes=ByteArray(3200)
                for(i in raw.indices step bytes.size){
                    val n=minOf(raw.size-i,bytes.size)
                    raw.copyInto(bytes,0,i,i+n)
                    if(r.acceptWaveForm(bytes,n)) words.add(JSONObject(r.result).getString("text"))
                }
                words.add(JSONObject(r.finalResult).getString("text"))
                words.joinToString(" ").trim()
            }
            val key=decode(Recognizer(model,16000f,"""["эй реми","[unk]"]"""))
            val sentence=decode(Recognizer(model,16000f))
            android.util.Log.i("RemiTest","wake=$key command=$sentence")
            assertTrue(key.contains("эй реми"))
            assertTrue(sentence.contains("пятнадцать минут"))
            assertTrue(sentence.contains("позвонить маме"))
        }
    }
    @Test fun seedScreenshots(){
        Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("demo")=="yes")
        runBlocking {
            s.ready.await()
            s.configure(Options(english=false,recognitionEnglish=false,name="Илья",calm=true))
            s.save(Entry(title="Идеи для поездки",body="Встретить рассвет на берегу",category=4))
            s.perform(Commands.parse("Купить хлеб, молоко и сыр"),"Купить хлеб, молоко и сыр")
            s.save(Entry(title="Документы на завтра",body="Паспорт и справка",priority=2,category=1,pinned=true))
            s.perform(Commands.parse("Напомни через 15 минут позвонить маме"),"Напомни через 15 минут позвонить маме")
            delay(1000)
        }
    }
    @Test fun scheduleLocked(){
        Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("demo")=="yes")
        runBlocking {
            s.ready.await()
            val n=s.save(Entry(title="Тест блокировки",type="task",due=System.currentTimeMillis()+45000))
            android.util.Log.i("RemiTest","Scheduled alert id="+n.id+" at "+n.due)
        }
    }
    @Test fun audioAndBackup(){
        Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("emptyEmulator")=="yes")
        runBlocking {
            s.ready.await()
            require(s.dao.all().isEmpty())
            val pcm=ByteArray(32000){index -> (index%13).toByte()}
            val name=saveWav(context,pcm)
            val note=s.save(Entry(title="Проверка аудио",audio=name,transcript="тест микрофона"))
            s.change(note.id){it.copy(title="Голосовая заметка")}
            val file=File(context.cacheDir,"qa.zip")
            s.exportTo(android.net.Uri.fromFile(file))
            s.importFrom(android.net.Uri.fromFile(file))
            val restored=s.dao.all().single{it.id!=note.id}
            assertEquals("Голосовая заметка",restored.title)
            assertEquals(1,s.dao.history(restored.id).size)
            assertTrue(restored.matches("микрофона"))
            assertNotEquals(name,restored.audio)
            val bytes=context.openFileInput(restored.audio).use{it.readBytes()}
            assertEquals("RIFF",String(bytes.copyOfRange(0,4)))
            assertArrayEquals(pcm,bytes.copyOfRange(44,bytes.size))
            for(n in listOf(note,restored)){s.change(n.id){it.copy(status="trash")};s.purge(n.id)}
            file.delete()
        }
    }
}
