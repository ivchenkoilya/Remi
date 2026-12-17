package app.remi

import android.appwidget.*
import android.content.*
import androidx.core.service.quicksettings.*
import android.service.quicksettings.TileService
import android.widget.RemoteViews
import kotlinx.coroutines.launch

class VoiceTile:TileService(){
    override fun onClick(){
        super.onClick()
        TileServiceCompat.startActivityAndCollapse(this,PendingIntentActivityWrapper(
            this,0,launchIntent(this,"listen"),android.app.PendingIntent.FLAG_UPDATE_CURRENT,false))
    }
}
open class RemiWidget:AppWidgetProvider(){
    override fun onUpdate(c:Context,m:AppWidgetManager,ids:IntArray){
        val pending=goAsync()
        val s=c.store()
        s.scope.launch {
            try { s.ready.await(); refreshWidgets(c,s.dao.all(),s.options.value) }
            finally { pending.finish() }
        }
    }
}
class NextWidget:RemiWidget()
class QuickWidget:RemiWidget()
class ListWidget:RemiWidget()
class TalkWidget:RemiWidget()
fun refreshWidgets(c:Context,all:List<Entry>,o:Options){
    val m=AppWidgetManager.getInstance(c) ?: return
    val next=all.filter { it.active }.minByOrNull { it.due }
    val tasks=all.filter { it.live && it.isTask }
    val empty=o.t("Пока пусто","Nothing scheduled")
    listOf(NextWidget::class.java,QuickWidget::class.java,ListWidget::class.java,TalkWidget::class.java).forEachIndexed { index,cl ->
        val ids=m.getAppWidgetIds(ComponentName(c,cl))
        if(ids.isNotEmpty()){
            val v=RemoteViews(c.packageName,R.layout.widget)
            val title=listOf(o.t("Ближайшее","Next"),o.t("Записать","Create"),o.t("Дела","Tasks"),"Voice")[index]
            v.setTextViewText(R.id.heading,"✦  REMI    /    "+title)
            val display=when(index) {
                0 -> next?.let { o.date(it.due)+"\n"+it.title } ?: empty
                1 -> o.t("＋ Быстрая заметка","＋ Quick note")
                2 -> tasks.take(3).joinToString("\n") { "○  "+it.title }.ifBlank { empty }
                else -> o.t("Сказать Реми","Talk to Remi")
            }
            v.setTextViewText(R.id.sub,if(o.lock) o.t("Разблокировать","Unlock") else display)
            v.setOnClickPendingIntent(R.id.panel,openPage(c,listOf("agenda","add","agenda","listen")[index]))
            m.updateAppWidget(ids,v)
        }
    }
}
