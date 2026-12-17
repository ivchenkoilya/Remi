package app.remi

import android.net.Uri
import androidx.room.withTransaction
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import java.io.*
import java.util.UUID
import java.util.zip.*

private data class Snapshot(val version:Int,val folders:List<Folder>,val notes:List<Entry>,val revisions:List<Revision>)
private val mediaName=Regex("[0-9a-f-]{36}\\.(jpg|wav)")
suspend fun Store.exportTo(uri:Uri)=mutex.withLock {
    val notes=dao.all()
    val revisions=notes.flatMap { dao.history(it.id) }
    val snapshot=Snapshot(1,folders.first(),notes,revisions)
    ZipOutputStream(BufferedOutputStream(requireNotNull(ctx.contentResolver.openOutputStream(uri,"wt")))).use { zip ->
        zip.putNextEntry(ZipEntry("remi.json"))
        zip.write(gson.toJson(snapshot).toByteArray())
        zip.closeEntry()
        (notes+revisions.map { gson.fromJson(it.json,Entry::class.java) })
            .flatMap { listOf(it.audio,it.photo) }.distinct().filter { it.matches(mediaName) }.forEach { name ->
                zip.putNextEntry(ZipEntry(name))
                ctx.openFileInput(name).use { it.copyTo(zip) }
                zip.closeEntry()
            }
    }
}
private fun InputStream.copyLimited(target:OutputStream,limit:Long):Long{
    val buf=ByteArray(32768)
    var total=0L
    while(true) {
        val n=read(buf)
        if(n<0) return total
        total+=n
        require(total<=limit)
        target.write(buf,0,n)
    }
}
suspend fun Store.importFrom(uri:Uri) {
    val files=mutableMapOf<String,String>()
    var committed=false
    try {
        var data:Snapshot?=null
        var left=512L*1024*1024
        ZipInputStream(BufferedInputStream(requireNotNull(ctx.contentResolver.openInputStream(uri)))).use { zip ->
            while(true) {
                val name=zip.nextEntry?.name ?: break
                if(name=="remi.json"){
                    require(data==null)
                    val json=ByteArrayOutputStream()
                    zip.copyLimited(json,16L*1024*1024)
                    data=gson.fromJson(json.toString("UTF-8"),Snapshot::class.java)
                } else {
                    require(name.matches(mediaName) && !files.containsKey(name) && files.size<5000)
                    val file=UUID.randomUUID().toString()+"."+name.substringAfterLast('.')
                    files[name]=file
                    ctx.openFileOutput(file,0).use { left-=zip.copyLimited(it,minOf(left,20L*1024*1024)) }
                }
            }
        }
        val snap=requireNotNull(data)
        require(snap.version==1 && snap.notes.size<=20000 && snap.folders.size<=1000)
        mutex.withLock {
            val current=folders.first()
            val ids=mutableMapOf<Int,Int>()
            val names=snap.notes.associate { it.id to UUID.randomUUID().toString() }
            require(names.size==snap.notes.size)
            var counter=current.maxOf{it.id}
            db.withTransaction {
                snap.folders.forEach { f ->
                    require(f.color in colors.indices && f.icon in symbols.indices && f.name.length<=100)
                    val existing=current.find { it==f }
                    val id=existing?.id ?: ++counter
                    if(existing==null) dao.put(f.copy(id=id,name=f.label(options.value.english)))
                    ids[f.id]=id
                }
                fun checked(n:Entry):Entry{
                    require(n.type in listOf("note","list","task") && n.status in listOf("open","trash","done","archive"))
                    require(n.priority in 0..3 && n.mode in 0..4 && n.repeatDays in listOf(0,1,7))
                    require(n.due in 0..32503680000000L && n.anchor in 0..32503680000000L)
                    require(n.created>=0 && n.updated>=0 && n.title.isNotBlank())
                    require(n.audio.isEmpty() || n.audio.endsWith(".wav"))
                    require(n.photo.isEmpty() || n.photo.endsWith(".jpg"))
                    return n.copy(id=names.getValue(n.id),category=ids.getValue(n.category),fired=false,
                        audio=if(n.audio=="") "" else files.getValue(n.audio),
                        photo=if(n.photo=="") "" else files.getValue(n.photo))
                }
                snap.notes.forEach { n->
                    val imported=checked(n)
                    dao.put(if(!imported.active || imported.due>System.currentTimeMillis()) imported
                        else imported.copy(status="archive"))
                }
                snap.revisions.forEach { r->
                    val entry=checked(gson.fromJson(r.json,Entry::class.java))
                    require(entry.id==names.getValue(r.parent))
                    dao.add(r.copy(key=0,parent=entry.id,json=gson.toJson(entry)))
                }
            }
            committed=true
        }
        reconcile()
    } finally { if(!committed) files.values.forEach { ctx.deleteFile(it) } }
}
